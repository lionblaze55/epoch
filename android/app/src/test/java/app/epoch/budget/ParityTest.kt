package app.epoch.budget

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.epoch.budget.core.BackupFile
import app.epoch.budget.core.DeviceLog
import app.epoch.budget.core.EventsRead
import app.epoch.budget.core.Ledger
import app.epoch.budget.core.MonthLoader
import app.epoch.budget.core.PlanRead
import app.epoch.budget.core.RawEvent
import org.json.JSONObject
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * The parity check: proof that Ledger.kt gives the same answers as the browser's core.js.
 *
 * [dump] runs everything the two cores share over a folder of budget files and prints the results as
 * text. web/test/parity.js does exactly the same in JavaScript and saves its output in web/test/golden/.
 * This test compares Ledger.kt's output with those files; `npm test` compares core.js with them. If both
 * pass, the two cores agree.
 *
 * When this fails, the message shows the first line that differs. Either Ledger.kt has a bug, or core.js
 * was changed without changing Ledger.kt (or the other way round). After an intended change to both, run
 * `npm run golden` in web/ to rewrite the golden files. If you add something to the cores, add a line for
 * it to dump() here AND in web/test/parity.js.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ParityTest {
    private class Case(val name: String, val dirs: List<String>, val today: String, val months: List<String>)

    /** Keep identical to CASES in web/test/parity.js. */
    private val cases = listOf(
        Case("fixture", listOf("fixture"), "2026-12-16", listOf("2026-11", "2026-12")),
        Case("fixture-month-end", listOf("fixture"), "2026-12-31", listOf("2026-12", "2027-01")),
        Case("gap-in-plans", listOf("parity/gap-in-plans"), "2026-12-16", listOf("2026-09", "2026-12")),
        Case("people", listOf("parity/people"), "2026-12-16", listOf("2026-10", "2026-11", "2026-12")),
        Case("income", listOf("parity/people", "parity/income"), "2026-12-16", listOf("2026-08", "2026-11", "2026-12")),
        Case("missing-categories", listOf("fixture", "parity/missing"), "2027-01-01", listOf("2026-12", "2027-01", "2027-02")),
        Case("full-year", listOf("parity/full-year"), "2026-12-16", listOf("2025-12", "2026-01", "2026-06", "2026-12")),
        Case("full-year-in-march", listOf("parity/full-year"), "2026-03-02", listOf("2026-01", "2026-03")),
        Case("full-year-next-january", listOf("parity/full-year"), "2027-01-05", listOf("2026-12", "2027-01")),
        Case("fixture-with-history", listOf("year-history", "fixture"), "2026-12-16", listOf("2026-11", "2026-12")),
    )

    /** web/test in the repo (set by app/build.gradle.kts; the fallback works when run from android/app). */
    private val webTest = File(System.getProperty("epoch.web") ?: "../../web", "test")

    @Test
    fun ledgerMatchesTheGoldenFiles() {
        for (c in cases) {
            val dir = File(System.getProperty("epoch.out") ?: "build/test-out", "parity-${c.name}").apply { deleteRecursively(); mkdirs() }
            c.dirs.forEach { d -> File(webTest, d).listFiles()!!.forEach { it.copyTo(File(dir, it.name), overwrite = true) } }
            val got = dump(dir, LocalDate.parse(c.today), c.months).split("\n")
            val want = File(webTest, "golden/${c.name}.txt").readText().split("\n")
            val at = got.indices.firstOrNull { it >= want.size || got[it] != want[it] } ?: if (got.size != want.size) got.size else -1
            if (at != -1) {
                fail(
                    "Ledger.kt no longer matches web/test/golden/${c.name}.txt at line ${at + 1}:\n" +
                        "  golden:    ${want.getOrNull(at)}\n  Ledger.kt: ${got.getOrNull(at)}\n" +
                        "If the change is intended, change core.js the same way and run `npm run golden` in web/.",
                )
            }
        }
    }

    private fun loaderFor(dir: File): MonthLoader {
        val names = dir.list()!!.toList()
        return object : MonthLoader {
            override fun plan(month: String): PlanRead {
                val f = File(dir, Ledger.planFileName(month))
                if (!f.exists()) return PlanRead(null, null)
                return try { PlanRead(JSONObject(f.readText()), null) } catch (e: Exception) { PlanRead(null, "corrupt") }
            }
            override fun events(month: String): EventsRead {
                val entries = ArrayList<RawEvent>(); var malformed = 0; var partial = false; val files = ArrayList<String>()
                for (n in names) {
                    val info = Ledger.parseTxFileName(n) ?: continue
                    if (info.second != month) continue
                    val p = Ledger.parseJsonl(File(dir, n).readText(), n)
                    entries += p.entries; malformed += p.malformed; partial = partial || p.partialTail; files += n
                }
                return EventsRead(entries, malformed, partial, files)
            }
            override fun planMonths() = names.mapNotNull { Ledger.parsePlanFileName(it) }
        }
    }

    private fun jsonList(items: List<String>) = "[" + items.joinToString(",") { Ledger.jsonString(it) } + "]"

    /** Everything the two cores share, worked out for one folder, as text. Mirrors dump() in web/test/parity.js. */
    private fun dump(dir: File, today: LocalDate, months: List<String>): String {
        val out = StringBuilder()
        fun line(s: String) { out.append(s).append('\n') }
        val loader = loaderFor(dir)

        // Month views.
        for (m in months) {
            val v = Ledger.computeMonthView(m, loader, today)
            line("month=${v.month} elapsed=${"%.6f".format(java.util.Locale.ROOT, v.elapsed)} malformed=${v.malformedLines} partial=${v.partialTail} jot=${v.jotSourceMonth} inh=${v.planInherited} src=${v.planSourceMonth} fc=${v.forecast.state}/${v.forecast.projected}/${v.forecast.budget}/${v.forecast.diff}")
            if (v.missing.isNotEmpty()) line("missing ${v.missing.joinToString("|") { it.id + ":" + it.name + ":" + it.allocatedCents }}")
            line("totals=${v.totals.income},${v.totals.allocated},${v.totals.unallocated},${v.totals.effective},${v.totals.spent} uncat=${v.uncategorizedSpent} extra=${v.totals.extraIncome}")
            v.categories.forEach { line("cat ${it.id} a=${it.allocated} c=${it.carry} e=${it.effective} s=${it.spent} st=${it.status.name.lowercase()} fx=${it.fixedStamped} ic=${it.icon} pj=${it.projected}") }
            v.transactions.forEach { line("tx ${it.id} ${it.date} ${it.catId} ${it.amountCents} ${it.author} lb=${it.loggedBy} ${it.edited} ${it.catIcon} ${Ledger.jsonString(it.note)}") }
            v.income.forEach { line("in ${it.id} ${it.date} ${it.catId} ${it.amountCents} ${it.author} lb=${it.loggedBy} ${it.edited} ${it.catName} ${it.catIcon} ${Ledger.jsonString(it.note)}") }
            if (v.income.isNotEmpty()) line("entries ${Ledger.monthEntries(v).joinToString(",") { it.id }}")
            line("people ${v.people.joinToString("|")} bills=${v.sharedBills} cmp=${v.compare.has}/${v.compare.current}/${v.compare.previous}/${v.compare.day} prev=${v.categories.joinToString(",") { it.prevSpent.toString() }}")
            v.byPerson.forEach { p -> line("person ${p.name} ${p.spent} ${p.count} ${p.categories.joinToString(",") { "${it.id}:${it.name}:${it.icon}:${it.spent}:${it.count}" }}") }
        }

        // Year views and both CSV exports.
        val years = (months.map { it.substring(0, 4).toInt() } + today.year).distinct().sorted()
        for (yr in years) {
            val v = Ledger.computeYearView(yr, loader, today)
            line("year ${v.year} cur=${v.isCurrentYear} n=${v.completeMonths} avg=${v.avgMonthly} tr=${v.trendRecentMonths}/${v.trendEarlierMonths} tot=${v.totals.spent},${v.totals.budget},${v.totals.income},${v.totals.extraIncome},${v.totals.saved} bills=${v.sharedBills}")
            v.months.forEach { m -> line("ym ${m.month} ${m.short} ${m.state} ${m.hasData} ${m.hasPlan} ${m.spent} ${m.budget} ${m.income} ${m.extraIncome}") }
            v.categories.forEach { c -> line("yc ${c.id} ${c.name} ${c.color} ${c.icon} ${c.fixed} ${c.monthly.joinToString(",") { it?.toString() ?: "n" }} ${c.total} ${c.budget} ${c.avg} ${c.recentAvg} ${c.earlierAvg} ${c.trendPct}") }
            v.people.forEach { p -> line("yp ${p.name} ${p.spent} ${p.count}") }
            out.append(Ledger.yearCsv(v))
        }
        out.append(Ledger.transactionsCsv(Ledger.transactionsForMonths(months, loader, today)))

        // Devices, restore planning and moving lines between logs.
        val names = dir.list()!!.sorted()
        val logs = names.filter { it.startsWith("tx-") }.map { DeviceLog(it, File(dir, it).readText(), 0) }
        Ledger.summarizeDevices(logs, "android-a8f3").forEach { d ->
            line("dev ${d.device} this=${d.isThis} files=${d.files.joinToString("|")} months=${d.months.joinToString("|")} e=${d.entries} a=${d.adds} bad=${d.malformed} last=${d.lastTs}/${d.lastMillis} by=${d.authors.joinToString("|")}")
        }
        val all = names.map { BackupFile(it, File(dir, it).readText()) }
        val r = Ledger.planRestore(all, all.filterIndexed { i, _ -> i % 3 == 0 }, "android-a8f3") // pretend two thirds of the folder was lost
        line("restore e=${r.entries} plans=${r.plans.joinToString("|") { it.name }} " + r.appends.joinToString(" ") { it.first + ":" + it.second.size + ":" + jsonList(it.second.takeLast(1)) })
        line("backupfiles " + all.count { Ledger.isBackupFile(it.name) })
        logs.forEach { l -> val moved = Ledger.moveLines(l.text); line("move ${l.name} ${moved.size} ${jsonList(moved.takeLast(1))}") }

        // Writing files: events and plans must come out byte for byte the same.
        line(Ledger.serializeEvent(Ledger.makeAddEvent("2026-12-01", "linux-x", "Me \"q\"", "cat_g", 8450, "a\nb\u0001é", id = "ID", ts = "2026-12-01T00:00:00.000Z")))
        line(Ledger.serializeEvent(Ledger.makeIncomeEvent("2026-12-01", "linux-x", "Sam", 5000, "Gift", id = "ID", ts = "2026-12-01T00:00:00.000Z", loggedBy = "Me")))
        line(Ledger.serializeEvent(Ledger.makeEditEvent("T", "dev", amountCents = 90000, note = "n", ts = "2026-12-01T00:00:00.000Z")).replace(Regex("\"id\":\"[^\"]+\""), "\"id\":\"X\""))
        out.append(Ledger.serializePlan(Ledger.normalizePlan(JSONObject(File(dir, "plan-2026-12.json").readText()), "2026-12")!!))
        out.append(Ledger.serializePlan(Ledger.normalizePlan(JSONObject("""{"month":"2027-01","income":1,"categories":[{"id":"a","name":"A","allocated":2}],"removed":["x","a","x",5,"","y\""]}"""), "2027-01")!!))
        out.append(Ledger.serializePlan(Ledger.newPlan("2027-02", Ledger.starterCategories(), 650000).copy(updatedAt = "X")))

        // The keypad calculator, icon guessing and timestamp parsing.
        listOf("45.20 + 12.80", "3×4.99", "(20+5)÷2", "10+", "−5+2", "1..2", "5/0", "", ".5", "12.", "2*(3+4", "0.1+0.2").forEach {
            line("expr '$it' = ${Ledger.evalExpression(it)?.let { v -> Ledger.centsToJson(Ledger.toCents(v)) }}")
        }
        listOf("Groceries", "Mortgage", "Household", "Credit card", "Education", "Holiday gifts", "Car insurance", "Personal care", "Pets", "Kids", "Student loan", "Textbooks", "Classic car", "Car loan", "Random", "HOA fees", "Cell phone")
            .forEach { line("icon $it ${Ledger.guessIcon(it)}") }
        listOf("2026-12-14T14:22:00Z", "2026-12-14T14:22:00.5+02:00", "nope", "2026-12-14T24:00:00Z").forEach { line("ts $it ${Ledger.tsMillis(it)}") }
        return out.toString()
    }
}
