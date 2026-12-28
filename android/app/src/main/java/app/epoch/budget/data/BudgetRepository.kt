package app.epoch.budget.data

import app.epoch.budget.core.Now
import app.epoch.budget.core.BackupFile
import app.epoch.budget.core.RestorePlan
import app.epoch.budget.core.DeviceLog
import app.epoch.budget.core.DeviceSummary
import app.epoch.budget.core.EventsRead
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.MonthLoader
import app.epoch.budget.core.MonthView
import app.epoch.budget.core.OutEvent
import app.epoch.budget.core.ParsedJsonl
import app.epoch.budget.core.Plan
import app.epoch.budget.core.PlanRead
import app.epoch.budget.core.RawEvent
import app.epoch.budget.core.YearView
import org.json.JSONObject
import java.time.LocalDate

/** A CSV file ready to save: its suggested name, contents and how many rows of data it has. */
data class CsvExport(val fileName: String, val text: String, val rows: Int)

/**
 * Reads/writes the shared file format in a [SyncFolder]. Call from a background dispatcher
 * (the ViewModel serialises access with a mutex).
 *
 * Every provider call is an IPC on a real device, so file contents are cached by
 * (document id, last-modified, size) and only files that changed are re-read. The same
 * (name, mtime, size) triple drives change detection, so the cache is never staler than polling.
 *
 * This is the only class that knows both the folder and the budget logic: it reads files through
 * [SyncFolder], hands their contents to [Ledger] and returns the results. It only ever appends to this
 * device's own logs ([append]); the one exception to "never touch another device's file" is
 * [absorbDevice], which deletes an old device's logs after copying them. Its browser twin is store.js.
 */
class BudgetRepository(val folder: SyncFolder, private val deviceId: String) {
    /** A file's text as last read, with the size and modified time it had then. */
    private class Cached(val lastModified: Long, val size: Long, val text: String) {
        // Parsed forms are cached too: rollover walks back up to 24 months on every reload.
        var jsonl: ParsedJsonl? = null
        var plan: PlanRead? = null
    }

    private val cache = HashMap<String, Cached>()
    private var known: Map<String, SyncFolder.Entry> = emptyMap()

    /** The file's contents, re-read only if its size or modified time changed since last time. */
    private fun cachedOf(e: SyncFolder.Entry): Cached? {
        val c = cache[e.docId]
        if (c != null && e.lastModified > 0 && c.lastModified == e.lastModified && c.size == e.size) return c
        val t = folder.readText(e) ?: return null
        return Cached(e.lastModified, e.size, t).also { cache[e.docId] = it }
    }

    /** Forgets the cached copy of a file this device is about to change. */
    private fun invalidate(name: String) { known[name]?.let { cache.remove(it.docId) } }

    /** One listing → month view + change signature. Unchanged files come from the cache. */
    fun reload(month: String, today: LocalDate = Now.date()): Pair<MonthView, String> {
        val entries = folder.list().filter { !it.isDir }
        known = entries.associateBy { it.name }
        val live = entries.mapTo(HashSet()) { it.docId }
        cache.keys.retainAll(live)
        return compute(month, entries, today) to folder.signature(entries)
    }

    /** Everything for one month, fresh from the folder. */
    fun loadMonthView(month: String, today: LocalDate = Now.date()): MonthView = reload(month, today).first

    /** Works a month out from a folder listing and adds the names of any Syncthing conflict copies. */
    private fun compute(month: String, entries: List<SyncFolder.Entry>, today: LocalDate): MonthView {
        val view = Ledger.computeMonthView(month, loaderOf(entries), today)
        val conflicts = entries.map { it.name }
            .filter { Ledger.isConflictFile(it) && (it.startsWith("plan-") || it.startsWith("tx-")) }
            .sorted()
        return view.copy(conflictFiles = conflicts)
    }

    /** Lists the folder's files and remembers them by name. */
    private fun listing(): List<SyncFolder.Entry> {
        val entries = folder.list().filter { !it.isDir }
        known = entries.associateBy { it.name }
        return entries
    }

    /** The year at a glance (see Ledger.computeYearView). Reads through the same file cache. */
    fun loadYearView(year: Int, today: LocalDate = Now.date()): YearView =
        Ledger.computeYearView(year, loaderOf(listing()), today)

    /**
     * A CSV export. kind: "month" (that month's transactions), "year" (the year's transactions),
     * "summary" (the year by category and month) or "all" (every transaction). Mirrors exportCsv in store.js.
     */
    fun exportCsv(kind: String, month: String, today: LocalDate = Now.date()): CsvExport {
        val entries = listing()
        val loader = loaderOf(entries)
        val year = month.substring(0, 4)
        if (kind == "summary") {
            val y = Ledger.computeYearView(year.toInt(), loader, today)
            return CsvExport("epoch-$year-summary.csv", Ledger.yearCsv(y), y.categories.size)
        }
        val months = when (kind) {
            "month" -> listOf(month)
            "year" -> monthsWithData(entries, today).filter { it.startsWith(year) }
            else -> monthsWithData(entries, today)
        }
        val txs = Ledger.transactionsForMonths(months, loader, today)
        val label = when (kind) { "month" -> month; "year" -> year; else -> "all" }
        return CsvExport("epoch-transactions-$label.csv", Ledger.transactionsCsv(txs), txs.size)
    }

    /** Every month from the first one with a budget file to now (or the last one, if later). */
    private fun monthsWithData(entries: List<SyncFolder.Entry>, today: LocalDate): List<String> {
        val ms = entries.mapNotNull { e ->
            if (Ledger.isConflictFile(e.name)) null else Ledger.parseTxFileName(e.name)?.second ?: Ledger.parsePlanFileName(e.name)
        }.sorted()
        if (ms.isEmpty()) return emptyList()
        val now = Ledger.localMonth(today)
        val last = if (ms.last() > now) ms.last() else now
        val out = ArrayList<String>()
        var m = ms.first()
        while (m <= last) { out += m; m = Ledger.nextMonth(m) }
        return out
    }

    /** A loader for the core (see MonthLoader) backed by the folder and the cache. */
    private fun loaderOf(entries: List<SyncFolder.Entry>): MonthLoader {
        val byName = entries.associateBy { it.name }
        return object : MonthLoader {
            override fun plan(month: String): PlanRead {
                val e = byName[Ledger.planFileName(month)] ?: return PlanRead(null, null)
                val c = cachedOf(e) ?: return PlanRead(null, "Cannot read ${e.name}")
                c.plan?.let { return it }
                val read = when {
                    c.text.isBlank() -> PlanRead(null, null)
                    else -> try {
                        PlanRead(JSONObject(c.text), null)
                    } catch (ex: Exception) {
                        PlanRead(null, "${e.name} is incomplete or corrupt (sync in progress?)")
                    }
                }
                return read.also { c.plan = it }
            }

            override fun events(month: String): EventsRead {
                val all = ArrayList<RawEvent>()
                var malformed = 0
                var partial = false
                val files = ArrayList<String>()
                for (e in entries) {
                    val info = Ledger.parseTxFileName(e.name) ?: continue
                    if (info.second != month) continue
                    val c = cachedOf(e) ?: continue
                    val parsed = c.jsonl ?: Ledger.parseJsonl(c.text, e.name).also { c.jsonl = it }
                    all += parsed.entries
                    malformed += parsed.malformed
                    partial = partial || parsed.partialTail
                    files += e.name
                }
                return EventsRead(all, malformed, partial, files.sorted())
            }

            override fun planMonths(): List<String> = entries.mapNotNull { Ledger.parsePlanFileName(it.name) }
        }
    }

    /** True if the month has its own plan file. */
    fun planFileExists(month: String): Boolean = folder.list().any { it.name == Ledger.planFileName(month) }

    /** The month's own plan file, or null if there isn't one or it can't be read. */
    fun readPlan(month: String): Plan? {
        val e = folder.list().firstOrNull { it.name == Ledger.planFileName(month) } ?: return null
        val text = folder.readText(e) ?: return null
        return try { Ledger.normalizePlan(JSONObject(text), month) } catch (ex: Exception) { null }
    }

    /** Replaces the month's plan file with this plan. */
    fun writePlan(plan: Plan) {
        val name = Ledger.planFileName(plan.month)
        // Never overwrite a plan file that exists but can't be read yet (Syncthing may be mid-copy).
        // A month running on an earlier month's plan has no file, so its first save creates one.
        known[name]?.let { e ->
            val text = folder.readText(e)
            if (text != null && text.isNotBlank() && runCatching { JSONObject(text) }.isFailure) {
                throw IllegalStateException("$name is still arriving from another device. Try again in a moment.")
            }
        }
        invalidate(name)
        folder.writeText(name, Ledger.serializePlan(plan.copy(updatedAt = Ledger.nowTs())), known[name]?.docId)
    }

    /** Every device that has written logs here, this one first (see Ledger.summarizeDevices). */
    fun devices(): List<DeviceSummary> {
        val logs = listing().filter { it.name.startsWith("tx-") }.map { DeviceLog(it.name, cachedOf(it)?.text ?: "", it.lastModified) }
        return Ledger.summarizeDevices(logs, deviceId)
    }

    /**
     * Moves another device's entries into this device's logs, month by month, then deletes its files.
     * The lines are copied exactly (ids included), checked, and only then are the old files removed, so
     * nothing can be lost; running it twice or on a device that's still in use just repeats ids, which the
     * merge ignores. Returns (entries moved, files removed).
     */
    fun absorbDevice(other: String): Pair<Int, Int> {
        require(other != deviceId) { "That's this device" }
        val files = listing().filter { Ledger.parseTxFileName(it.name)?.first == other }
        val plan = files.map { e ->
            val text = folder.readText(e) ?: throw IllegalStateException("Couldn't read ${e.name}")
            Triple(e, Ledger.parseTxFileName(e.name)!!.second, Ledger.moveLines(text))
        }
        var moved = 0
        for ((_, month, lines) in plan) {
            if (lines.isEmpty()) continue
            val own = Ledger.txFileName(deviceId, month)
            invalidate(own)
            folder.appendLine(own, lines.joinToString("\n"), known[own]?.docId)
            moved += lines.size
        }
        // Check every line arrived before deleting anything.
        val after = listing().associateBy { it.name }
        for ((_, month, lines) in plan) {
            if (lines.isEmpty()) continue
            val own = Ledger.txFileName(deviceId, month)
            val text = after[own]?.let { folder.readText(it) } ?: throw IllegalStateException("Couldn't read back $own")
            if (lines.any { !text.contains(it) }) throw IllegalStateException("$own is missing moved entries, so nothing was deleted")
        }
        for ((e, _, _) in plan) { folder.delete(e); cache.remove(e.docId) }
        listing()
        return moved to files.size
    }

    /** Every plan and log in the folder, as they are (conflict copies included), for a backup. */
    fun backupFiles(): List<BackupFile> =
        listing().filter { Ledger.isBackupFile(it.name) }.sortedBy { it.name }
            .map { BackupFile(it.name, folder.readText(it) ?: throw IllegalStateException("Couldn't read ${it.name}")) }

    /** What restoring these backup files would add to the folder (see Ledger.planRestore). */
    fun previewRestore(backup: List<BackupFile>): RestorePlan = Ledger.planRestore(backup, backupFiles(), deviceId)

    /** Adds the missing entries to this device's logs and writes the missing plan files. */
    fun applyRestore(plan: RestorePlan) {
        for ((name, lines) in plan.appends) {
            invalidate(name)
            folder.appendLine(name, lines.joinToString("\n"), known[name]?.docId)
        }
        for (p in plan.plans) folder.writeText(p.name, p.text, known[p.name]?.docId)
        listing()
    }

    /** Appends to THIS device's own log for [month] only. */
    fun append(month: String, event: OutEvent) {
        val name = Ledger.txFileName(deviceId, month)
        invalidate(name)
        folder.appendLine(name, Ledger.serializeEvent(event), known[name]?.docId)
    }
}
