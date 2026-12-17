package app.epoch.budget.data

import app.epoch.budget.core.EventsRead
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.MonthLoader
import app.epoch.budget.core.MonthView
import app.epoch.budget.core.OutEvent
import app.epoch.budget.core.ParsedJsonl
import app.epoch.budget.core.Plan
import app.epoch.budget.core.PlanRead
import app.epoch.budget.core.RawEvent
import org.json.JSONObject
import java.time.LocalDate

/**
 * Reads/writes the shared file format in a [SyncFolder]. Call from a background dispatcher
 * (the ViewModel serialises access with a mutex).
 *
 * Every provider call is an IPC on a real device, so file contents are cached by
 * (document id, last-modified, size) and only files that changed are re-read. The same
 * (name, mtime, size) triple drives change detection, so the cache is never staler than polling.
 */
class BudgetRepository(val folder: SyncFolder, private val deviceId: String) {
    private class Cached(val lastModified: Long, val size: Long, val text: String) {
        // Parsed forms are cached too: rollover walks back up to 24 months on every reload.
        var jsonl: ParsedJsonl? = null
        var plan: PlanRead? = null
    }

    private val cache = HashMap<String, Cached>()
    private var known: Map<String, SyncFolder.Entry> = emptyMap()

    private fun cachedOf(e: SyncFolder.Entry): Cached? {
        val c = cache[e.docId]
        if (c != null && e.lastModified > 0 && c.lastModified == e.lastModified && c.size == e.size) return c
        val t = folder.readText(e) ?: return null
        return Cached(e.lastModified, e.size, t).also { cache[e.docId] = it }
    }

    private fun invalidate(name: String) { known[name]?.let { cache.remove(it.docId) } }

    /** One listing → month view + change signature. Unchanged files come from the cache. */
    fun reload(month: String, today: LocalDate = LocalDate.now()): Pair<MonthView, String> {
        val entries = folder.list().filter { !it.isDir }
        known = entries.associateBy { it.name }
        val live = entries.mapTo(HashSet()) { it.docId }
        cache.keys.retainAll(live)
        return compute(month, entries, today) to folder.signature(entries)
    }

    fun loadMonthView(month: String, today: LocalDate = LocalDate.now()): MonthView = reload(month, today).first

    private fun compute(month: String, entries: List<SyncFolder.Entry>, today: LocalDate): MonthView {
        val byName = entries.associateBy { it.name }
        val loader = object : MonthLoader {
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
        val view = Ledger.computeMonthView(month, loader, today)
        val conflicts = entries.map { it.name }
            .filter { Ledger.isConflictFile(it) && (it.startsWith("plan-") || it.startsWith("tx-")) }
            .sorted()
        return view.copy(conflictFiles = conflicts)
    }

    fun planFileExists(month: String): Boolean = folder.list().any { it.name == Ledger.planFileName(month) }

    fun readPlan(month: String): Plan? {
        val e = folder.list().firstOrNull { it.name == Ledger.planFileName(month) } ?: return null
        val text = folder.readText(e) ?: return null
        return try { Ledger.normalizePlan(JSONObject(text), month) } catch (ex: Exception) { null }
    }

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

    /** Appends to THIS device's own log for [month] only. */
    fun append(month: String, event: OutEvent) {
        val name = Ledger.txFileName(deviceId, month)
        invalidate(name)
        folder.appendLine(name, Ledger.serializeEvent(event), known[name]?.docId)
    }
}
