package app.epoch.budget.core

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/*
 * Epoch's shared budget logic, Android copy. Its twin is web/src/core.js.
 *
 * THE TWO FILES MUST GIVE IDENTICAL RESULTS. Phones and browsers read and write the same files, so if
 * the two copies disagree, two people looking at the same budget see different numbers. Every function
 * here has a twin with the same name in core.js, in the same order. When you change one, change the
 * other the same way, then run the parity check (see ParityTest.kt and web/test/parity.js), which
 * compares both against web/test/golden/.
 *
 * This file knows nothing about Android or storage. It only turns file contents into results, which is
 * what makes it easy to test. It gets file contents through [MonthLoader] and the current date through
 * [Now]. All money is whole cents (Long); nothing here does arithmetic on fractions of a cent.
 *
 * Contents, in order:
 *   Data classes        what the functions return: Plan, Tx, MonthView, YearView, ...
 *   object Ledger
 *     constants         limits, icon names and the rules for guessing an icon from a name
 *     file names        plan-YYYY-MM.json, tx-<device>-YYYY-MM.jsonl, Syncthing conflict copies
 *     dates             months, days, timestamps
 *     money             cents <-> text
 *     keypad            the calculator behind the Add screen (45.20+12.80, 3×4.99)
 *     plans             reading, tidying and writing plan files
 *     events            reading log lines, the merge rules, building add / edit / delete events
 *     month view        computeMonthView: everything the screens show for one month
 *     devices           who has written to the folder, and moving an old device's lines
 *     undo              the events that take back the last change
 *     backup & restore  what a restore would add
 *     year view         computeYearView: the year at a glance, averages and trends
 *     CSV export        the two spreadsheet exports
 *
 * Further reading: docs/wiki/How-Sync-Works.md (merge rules), Budget-Maths.md (the sums),
 * File-Format.md (the files), Changing-and-Extending.md (how to add to this safely).
 */

/** One category in a month's plan. Money is in cents. `rollover` carries what's left (or overspent) into next month; `fixedRecurring` marks a bill that's the same every month and can be logged with one tap. */
data class Category(
    val id: String,
    val name: String,
    val color: String,
    val allocatedCents: Long,
    val rollover: Boolean,
    val fixedRecurring: Boolean,
    /** Explicit icon key, or "" to guess from the name (see [Ledger.resolveIcon]). */
    val icon: String = "",
)

/** A month's plan as stored in plan-YYYY-MM.json: income and the categories it's split into. `updatedAt` decides which copy wins when two devices saved it. */
data class Plan(
    val month: String,
    val incomeCents: Long,
    val updatedAt: String,
    val categories: List<Category>,
    /** Ids of categories taken out of this month on purpose, so they aren't offered back (see [Ledger.missingCategories]). */
    val removed: List<String> = emptyList(),
)

/** One readable line from a device log, with the file and line number it came from (used for ordering). */
data class RawEvent(val obj: JSONObject, val file: String, val line: Int)

/** The result of reading a log file: the readable lines, how many were garbled, and whether the last line was cut off mid-write. */
data class ParsedJsonl(val entries: List<RawEvent>, val malformed: Int, val partialTail: Boolean)

/** A transaction after all the adds, edits and deletes for it have been merged. `updatedTs` is the time of the last edit applied. */
data class Tx(
    val id: String,
    val ts: String,
    val date: String,
    val device: String,
    val author: String,
    val catId: String,
    val amountCents: Long,
    val note: String,
    val edited: Boolean,
    val updatedTs: String,
    /** Who typed it in, when that isn't the person the spending belongs to ([author]). */
    val loggedBy: String = "",
    /** Extra income (a gift, a side job) rather than spending. It has no category: [catId] is [Ledger.INCOME_ID]. */
    val income: Boolean = false,
)

/** Merged spending, merged extra income, every id ever added (deleted ones included, so ids are never reused), and how many event lines were invalid. */
data class MergeResult(val transactions: List<Tx>, val income: List<Tx>, val allIds: Set<String>, val invalid: Int)

/** How a category is doing: OK, AHEAD (spending faster than the month is passing) or OVER (more than its budget). */
enum class PaceStatus { OK, AHEAD, OVER }

/** A category as the screens show it for one month. effective = allocated + carry (what's actually available); remaining = effective − spent; pct = spent ÷ effective. `fixedStamped` is true once a fixed bill has been logged this month. */
data class CategoryView(
    val id: String,
    val name: String,
    val color: String,
    val icon: String,
    val rollover: Boolean,
    val fixedRecurring: Boolean,
    val allocated: Long,
    val carry: Long,
    val effective: Long,
    val spent: Long,
    val remaining: Long,
    val pct: Double,
    val status: PaceStatus,
    val fixedStamped: Boolean,
    /** Expected spending by the end of the month (see Forecast). */
    val projected: Long = 0,
    /** Spent in this category by the same day last month (one-tap fixed bills left out). */
    val prevSpent: Long = 0,
)

/** A transaction ready to display: the merged entry plus its category's name, colour and icon. `inPlan` is false when its category isn't in this month's plan. */
data class TxView(
    val id: String,
    val ts: String,
    val date: String,
    val device: String,
    val author: String,
    val catId: String,
    val amountCents: Long,
    val note: String,
    val edited: Boolean,
    val catName: String,
    val catColor: String,
    val inPlan: Boolean,
    val catIcon: String = "tag",
    val loggedBy: String = "",
    /** Extra income rather than spending; see [Tx.income]. */
    val income: Boolean = false,
)

/** One person's spending in a category for the month. id is "" for spending outside the plan. */
data class PersonCategory(val id: String, val name: String, val color: String, val icon: String, val spent: Long, val count: Int)

/** One person's spending for the month, with their categories biggest first. */
data class PersonSpend(val name: String, val spent: Long, val count: Int, val categories: List<PersonCategory>)

/** A category offered on the Add screen. */
data class JotCategory(val id: String, val name: String, val color: String, val icon: String = "tag")

/** The month's totals in cents. income is the plan's; extraIncome is what was logged on top of it. unallocated = income − allocated; effective = allocated plus all carry-overs. */
data class Totals(
    val income: Long,
    val allocated: Long,
    val unallocated: Long,
    val effective: Long,
    val spent: Long,
    val extraIncome: Long = 0,
)

/**
 * Month-end forecast. state: "current" (this month, projected), "closed" (a past month: how it
 * finished), "upcoming" (not started) or "none" (no plan). diff = budget - projected; positive is under.
 */
data class Forecast(val state: String, val projected: Long, val budget: Long, val diff: Long)

/**
 * This month so far against last month up to the same day ([day]; 31 for a finished month). Both sides
 * leave out one-tap fixed bills. [has] is false when last month has nothing to compare with.
 */
data class Compare(val has: Boolean, val current: Long, val previous: Long, val day: Int)

/** Everything the screens need for one month; built by [Ledger.computeMonthView]. `jotCategories` and `jotSourceMonth` say which plan the Add screen uses (a month with no plan borrows the latest earlier one). `allIds`, `files`, `malformedLines`, `partialTail` and `conflictFiles` describe the raw files and drive the warning banners. */
data class MonthView(
    val month: String,
    val monthLabel: String,
    val isCurrentMonth: Boolean,
    val elapsed: Double,
    val today: String,
    val plan: Plan?,
    val planError: String?,
    val jotCategories: List<JotCategory>,
    val jotSourceMonth: String?,
    val categories: List<CategoryView>,
    val uncategorizedSpent: Long,
    val totals: Totals,
    val transactions: List<TxView>,
    /** Extra income this month, newest first. Kept apart from [transactions] so it never counts as spending. */
    val income: List<TxView>,
    val authors: List<String>,
    val allIds: Set<String>,
    val malformedLines: Int,
    val partialTail: Boolean,
    val files: List<String>,
    val conflictFiles: List<String> = emptyList(),
    /** True when this month has no plan file of its own and runs on an earlier month's plan. */
    val planInherited: Boolean = false,
    /** The month whose plan file is in effect (this month, or the one it carries forward from). */
    val planSourceMonth: String? = null,
    /** Last month's categories that this month's own plan doesn't have; see [Ledger.missingCategories]. */
    val missing: List<Category> = emptyList(),
    val forecast: Forecast = Forecast("none", 0, 0, 0),
    /** Everyone who logged anything this month or in the two before it. */
    val people: List<String> = emptyList(),
    /** Spending per person this month, biggest first. */
    val byPerson: List<PersonSpend> = emptyList(),
    /** Fixed bills logged with one tap this month; counted for the household, not a person. */
    val sharedBills: Long = 0,
    val compare: Compare = Compare(false, 0, 0, 0),
)

/** One month of a [YearView]. state: "past", "current" or "future" (not computed). */
data class MonthSummary(
    val month: String, val short: String, val state: String, val hasData: Boolean, val hasPlan: Boolean,
    val spent: Long, val budget: Long, val income: Long, val extraIncome: Long = 0,
)

/**
 * A category across the year. [monthly] has 12 entries: null for months still to come or with no data.
 * [avg] covers complete months; [trendPct] compares the last few complete months with the ones before.
 */
data class YearCategory(
    val id: String, val name: String, val color: String, val icon: String, val fixed: Boolean,
    val monthly: List<Long?>, val total: Long, val budget: Long, val avg: Long?, val recentAvg: Long?, val earlierAvg: Long?,
    val trendPct: Int?,
)

/** One person's spending over the year (one-tap fixed bills left out). */
data class YearPerson(val name: String, val spent: Long, val count: Int)

/** The year's totals in cents. income is from the plans, extraIncome was logged on top. saved = income + extraIncome − spent. */
data class YearTotals(val spent: Long, val budget: Long, val income: Long, val extraIncome: Long, val saved: Long)

/** A calendar year at a glance; built by [Ledger.computeYearView]. Averages and trends use "complete" months only: finished months that have a plan or spending. */
data class YearView(
    val year: Int,
    val isCurrentYear: Boolean,
    val months: List<MonthSummary>,
    val totals: YearTotals,
    val completeMonths: Int,
    val avgMonthly: Long?,
    val trendRecentMonths: Int,
    val trendEarlierMonths: Int,
    val categories: List<YearCategory>,
    val people: List<YearPerson>,
    val sharedBills: Long,
)

/** One device's logs in the folder (see Ledger.summarizeDevices). lastMillis is 0 when nothing is known. */
data class DeviceSummary(
    val device: String, val isThis: Boolean, val files: List<String>, val months: List<String>,
    val entries: Int, val adds: Int, val malformed: Int, val lastTs: String?, val lastMillis: Long, val authors: List<String>,
)

/** A device log's file name, text and last-modified time, for summarizeDevices. */
data class DeviceLog(val name: String, val text: String, val mtime: Long)

/** The last thing done, as much as is needed to take it back (see Ledger.undoEvents). */
sealed interface UndoAction {
    /** Entries just added: (id, month) each. */
    data class Added(val items: List<Pair<String, String>>) : UndoAction
    /** An edit that stayed in the same month: the entry as it was before. */
    data class Edited(val before: TxView) : UndoAction
    /** An edit that moved the entry to another month: the copy made there, and the original. */
    data class Moved(val newId: String, val newMonth: String, val before: TxView) : UndoAction
    /** A delete: the entry that was removed. */
    data class Deleted(val before: TxView) : UndoAction
}

/** A file in a backup or in the folder, for Ledger.planRestore. */
data class BackupFile(val name: String, val text: String)

/** What a restore would add: lines per log of this device, and plan files to write back. */
data class RestorePlan(val appends: List<Pair<String, List<String>>>, val plans: List<BackupFile>, val entries: Int)

/** What a loader found for a month's plan file: the parsed JSON, or an error message if the file exists but can't be read. Both null means there is no file. */
data class PlanRead(val json: JSONObject?, val error: String?)
/** Every device's log lines for one month, with counts of unreadable lines and the names of the files read. */
data class EventsRead(val entries: List<RawEvent>, val malformed: Int, val partialTail: Boolean, val files: List<String>)

/** How the core gets file contents without knowing about storage. The app's repository implements it over the real folder; tests implement it over plain files. */
interface MonthLoader {
    /** The plan file for a month, if there is one. */
    fun plan(month: String): PlanRead
    /** Every device's log lines for a month. */
    fun events(month: String): EventsRead
    /** The months that have a plan file (used to find the plan a later month inherits). */
    fun planMonths(): List<String>
}

/** Event to be written (amounts in cents). Null fields are omitted on edit events. */
data class OutEvent(
    val op: String,
    val id: String,
    val ts: String,
    val device: String,
    val targetId: String? = null,
    val date: String? = null,
    val author: String? = null,
    val catId: String? = null,
    val amountCents: Long? = null,
    val note: String? = null,
    val loggedBy: String? = null,
)

/** The shared budget logic. Every function here has a twin of the same name in web/src/core.js; see the note at the top of this file. */
object Ledger {
    private val TX_FILE_RE = Regex("^tx-([A-Za-z0-9][A-Za-z0-9_-]*)-(\\d{4}-\\d{2})\\.jsonl$")
    private val PLAN_FILE_RE = Regex("^plan-(\\d{4}-\\d{2})\\.json$")
    private val MONTH_RE = Regex("^(\\d{4})-(0[1-9]|1[0-2])$")
    private val DATE_RE = Regex("^(\\d{4})-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")
    private val HEX_RE = Regex("^#[0-9A-Fa-f]{6}$")
    private val TS_RE = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d+))?(Z|[+-]\\d{2}:\\d{2})$")
    const val ROLLOVER_MAX_DEPTH = 24
    /** People who logged anything this month or in the two before it are offered when adding. */
    const val PEOPLE_LOOKBACK_MONTHS = 2
    const val PACE_TOLERANCE = 0.10
    /** A month with no plan file of its own uses the newest plan before it, up to this far back. */
    const val INHERIT_LOOKBACK_MONTHS = 24
    /** For the month-end forecast: over the first week, lean on the plan rather than a few days' spending. */
    const val FORECAST_RAMP_DAYS = 7
    val PALETTE = listOf(
        "#5B8DEF", "#34C38F", "#F5A524", "#EF5DA8", "#9B7BF4", "#22B8CF", "#F2C94C", "#C08B5C",
        "#7C8DA6", "#F06A6A", "#6C7CF0", "#8BD450", "#FF8A4C", "#2EC4B6", "#C3D94E", "#E879F9",
    )

    /** Category icon keys (must match tools/gen-icons.mjs CATEGORY and core.js ICON_KEYS). */
    val ICON_KEYS = listOf(
        "home", "cart", "bolt", "water", "flame", "wifi", "phone", "car", "fuel", "bus", "bike", "plane",
        "utensils", "coffee", "wine", "apple", "baby", "school", "book", "paw", "health", "doctor", "pill", "fitness",
        "shield", "umbrella", "shirt", "scissors", "bag", "gift", "tv", "film", "music", "game", "ticket", "sparkles",
        "sofa", "wrench", "tools", "sprout", "trees", "palette", "piggy", "card", "bank", "receipt", "work",
        "laptop", "charity", "heart", "package", "tag",
    )

    private val ICON_RULES: List<Pair<String, List<String>>> = listOf(
        "sofa" to listOf("household", "furniture", "home goods"),
        "home" to listOf("mortgage", "rent", "housing", "home", "house", "=hoa"),
        "bolt" to listOf("utilit", "electric", "power", "energy"),
        "water" to listOf("water", "sewer"),
        "flame" to listOf("heating", "propane", "natural gas"),
        "wifi" to listOf("internet", "wifi", "broadband"),
        "phone" to listOf("phone", "mobile", "cell"),
        "utensils" to listOf("dining", "restaurant", "eating out", "takeout", "lunch"),
        "coffee" to listOf("coffee", "cafe"),
        "cart" to listOf("grocer", "food", "supermarket"),
        "gift" to listOf("gift", "birthday", "christmas"),
        "plane" to listOf("travel", "vacation", "holiday", "flight", "trip"),
        "school" to listOf("student", "school", "tuition", "education", "college", "university", "=uni", "textbook", "course", "=class", "=classes"),
        "card" to listOf("debt", "loan", "credit"),
        "fuel" to listOf("gas", "fuel", "petrol"),
        "bus" to listOf("transit", "=bus", "train", "metro", "commute"),
        "car" to listOf("=car", "=cars", "auto", "vehicle", "transport", "parking", "toll"),
        "baby" to listOf("baby", "daycare", "childcare", "kid", "child"),
        "paw" to listOf("=pet", "=pets", "dog", "=cat", "=cats", "=vet"),
        "pill" to listOf("pharmacy", "medicine", "prescription"),
        "health" to listOf("health", "medical", "doctor", "dental", "hospital"),
        "fitness" to listOf("=gym", "fitness", "sport"),
        "shield" to listOf("insurance"),
        "shirt" to listOf("cloth", "apparel", "shoes"),
        "scissors" to listOf("hair", "beauty", "personal care", "salon"),
        "tv" to listOf("stream", "netflix", "=tv", "subscription"),
        "game" to listOf("game", "gaming"),
        "sparkles" to listOf("fun", "entertainment", "hobby", "hobbies", "treat"),
        "wrench" to listOf("repair", "maintenance"),
        "piggy" to listOf("saving", "emergency", "invest"),
        "bank" to listOf("=tax", "=taxes", "bank", "=fee", "=fees"),
        "charity" to listOf("charity", "donation", "giving", "church", "tithe"),
        "work" to listOf("business", "work", "office"),
        "receipt" to listOf("bill", "misc"),
    )

    /** Same rules as core.js: "=word" is a whole word, other single words match prefixes, phrases match substrings. */
    fun guessIcon(name: String): String {
        val lower = name.lowercase(Locale.US)
        val words = lower.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        for ((icon, kws) in ICON_RULES) {
            for (kw in kws) {
                val hit = when {
                    kw.startsWith("=") -> kw.substring(1) in words
                    kw.contains(' ') -> lower.contains(kw)
                    else -> words.any { it.startsWith(kw) }
                }
                if (hit) return icon
            }
        }
        return "tag"
    }

    /** The category's own icon if it names a known one, otherwise a guess from its name. */
    fun resolveIcon(c: Category): String = if (c.icon.isNotEmpty() && c.icon in ICON_KEYS) c.icon else guessIcon(c.name)
    const val UNCATEGORIZED_ID = "__uncategorized__"
    const val UNCATEGORIZED_COLOR = "#6B7280"
    const val UNALLOCATED_COLOR = "#2B3140"
    const val OVER_COLOR = "#EF4444"
    // Extra income (gifts, side jobs) has no category. Screens show it with these instead; they are never written to a file.
    const val INCOME_ID = "__income__"
    const val INCOME_COLOR = "#34D399"
    const val INCOME_ICON = "piggy"
    private val MONTH_NAMES = listOf(
        "January", "February", "March", "April", "May", "June", "July",
        "August", "September", "October", "November", "December",
    )
    private val TS_OUT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).withZone(ZoneOffset.UTC)

    // ───────────────────────── file names ─────────────────────────
    fun isConflictFile(name: String) = name.contains(".sync-conflict-")

    /** Returns (device, month) or null. */
    fun parseTxFileName(name: String): Pair<String, String>? {
        if (isConflictFile(name)) return null
        val m = TX_FILE_RE.matchEntire(name) ?: return null
        if (!isValidMonth(m.groupValues[2])) return null
        return m.groupValues[1] to m.groupValues[2]
    }

    /** "plan-<YYYY-MM>.json" → its month, or null if the name isn't a plan file (conflict copies aren't). */
    fun parsePlanFileName(name: String): String? {
        if (isConflictFile(name)) return null
        val m = PLAN_FILE_RE.matchEntire(name) ?: return null
        return m.groupValues[1].takeIf { isValidMonth(it) }
    }

    /** The plan file's name for a month. */
    fun planFileName(month: String) = "plan-$month.json"
    /** A device's log file name for a month. */
    fun txFileName(deviceId: String, month: String) = "tx-$deviceId-$month.jsonl"

    /** Makes a string safe to use in a file name as a device id: lowercase letters, digits and dashes, at most 40 characters. */
    fun sanitizeDeviceId(raw: String): String {
        val s = raw.lowercase(Locale.US).replace(Regex("[^a-z0-9-]+"), "-").trim('-')
        return if (s.isEmpty()) "device" else s.take(40)
    }

    // ───────────────────────── dates & months ─────────────────────────
    fun isValidMonth(m: String?) = m != null && MONTH_RE.matches(m)

    /** How many days the month has (28 to 31). */
    fun daysInMonth(month: String): Int =
        YearMonth.of(month.substring(0, 4).toInt(), month.substring(5, 7).toInt()).lengthOfMonth()

    /** True for a "YYYY-MM-DD" string that is a real calendar date. */
    fun isValidDate(d: Any?): Boolean {
        if (d !is String) return false
        val m = DATE_RE.matchEntire(d) ?: return false
        return m.groupValues[3].toInt() <= daysInMonth("${m.groupValues[1]}-${m.groupValues[2]}")
    }

    /** The month `delta` months after (or, if negative, before) the given one. */
    fun shiftMonth(month: String, delta: Int): String {
        val idx = month.substring(0, 4).toInt() * 12 + (month.substring(5, 7).toInt() - 1) + delta
        val y = Math.floorDiv(idx, 12)
        val mo = idx - y * 12 + 1
        return String.format(Locale.US, "%04d-%02d", y, mo)
    }

    /** The month before. */
    fun prevMonth(month: String) = shiftMonth(month, -1)
    /** The month after. */
    fun nextMonth(month: String) = shiftMonth(month, 1)
    /** "2026-12-05" → "2026-12". */
    fun monthOfDate(date: String) = date.substring(0, 7)
    /** Today (or the given date) as "YYYY-MM-DD" in the device's own time zone. */
    fun localDateIso(today: LocalDate = Now.date()): String = today.toString()
    /** The current month as "YYYY-MM" in the device's own time zone. */
    fun localMonth(today: LocalDate = Now.date()): String = localDateIso(today).substring(0, 7)
    /** The current moment as an ISO timestamp in UTC, as written into every event. */
    fun nowTs(now: Instant = Instant.ofEpochMilli(Now.millis())): String = TS_OUT.format(now)
    /** "2026-12" → "December 2026". */
    fun monthLabel(month: String) = MONTH_NAMES[month.substring(5, 7).toInt() - 1] + " " + month.substring(0, 4)

    /** Strict ISO-8601 → epoch ms; anything else is 0 (identical to the JS core). */
    fun tsMillis(ts: Any?): Long {
        if (ts !is String) return 0
        val m = TS_RE.matchEntire(ts) ?: return 0
        val g = m.groupValues
        return try {
            val ms = if (g[7].isNotEmpty()) (g[7] + "00").substring(0, 3).toInt() else 0
            var base = LocalDateTime.of(g[1].toInt(), 1, 1, 0, 0)
            // Lenient field arithmetic like Date.UTC (e.g. 24:00 rolls over)
            base = base.plusMonths((g[2].toInt() - 1).toLong()).plusDays((g[3].toInt() - 1).toLong())
                .plusHours(g[4].toLong()).plusMinutes(g[5].toLong()).plusSeconds(g[6].toLong())
            var v = base.toInstant(ZoneOffset.UTC).toEpochMilli() + ms
            if (g[8] != "Z") {
                val sign = if (g[8][0] == '-') -1 else 1
                v -= sign * (g[8].substring(1, 3).toLong() * 60 + g[8].substring(4, 6).toLong()) * 60000L
            }
            v
        } catch (e: Exception) {
            0
        }
    }

    /** Past month = 1, future = 0, current = day / daysInMonth. */
    fun monthElapsed(month: String, today: LocalDate = Now.date()): Double {
        val cur = localMonth(today)
        if (month < cur) return 1.0
        if (month > cur) return 0.0
        return today.dayOfMonth.toDouble() / daysInMonth(month)
    }

    // ───────────────────────── money ─────────────────────────
    fun toCents(v: Double): Long = if (v.isFinite()) Math.round(v * 100.0) else 0L

    /** Mirrors JS `Number(x)` for the shapes we accept: numbers and numeric strings. */
    private fun numberish(v: Any?): Double = when (v) {
        is Number -> v.toDouble()
        is String -> if (v.isBlank()) 0.0 else v.trim().toDoubleOrNull() ?: Double.NaN
        is Boolean -> if (v) 1.0 else 0.0
        else -> Double.NaN
    }

    /** 8450 → "84.5", 90000 → "900", 8455 → "84.55". */
    fun centsToJson(c: Long): String {
        val neg = c < 0
        val a = abs(c)
        val whole = a / 100
        val frac = a % 100
        val s = when {
            frac == 0L -> "$whole"
            frac % 10 == 0L -> "$whole.${frac / 10}"
            else -> "$whole." + frac.toString().padStart(2, '0')
        }
        return (if (neg) "-" else "") + s
    }

    /** Cents → "$1,234.56" (or "-$5.00"), the way amounts are shown everywhere. */
    fun formatMoney(cents: Long): String {
        val neg = cents < 0
        val a = abs(cents)
        val whole = String.format(Locale.US, "%,d", a / 100)
        return (if (neg) "-$" else "$") + whole + "." + (a % 100).toString().padStart(2, '0')
    }

    // ───────────────────────── keypad math ─────────────────────────
    fun evalExpression(input: String): Double? {
        val src = input.replace('×', '*').replace('÷', '/').replace('−', '-').replace(",", "")
            .filterNot { it.isWhitespace() }
        if (src.isEmpty()) return null
        var i = 0
        fun peek(): Char? = if (i < src.length) src[i] else null

        fun number(): Double {
            val start = i
            var dots = 0
            while (i < src.length && (src[i].isDigit() || src[i] == '.')) {
                if (src[i] == '.') dots++
                i++
            }
            if (i == start || dots > 1) throw IllegalArgumentException("num")
            val text = src.substring(start, i)
            if (text == ".") throw IllegalArgumentException("num")
            return text.toDouble()
        }

        lateinit var exprRef: () -> Double
        fun factor(): Double {
            return when (peek()) {
                '-' -> { i++; -factor() }
                '+' -> { i++; factor() }
                '(' -> {
                    i++
                    val v = exprRef()
                    if (peek() == ')') i++ else if (i < src.length) throw IllegalArgumentException("paren")
                    v
                }
                else -> number()
            }
        }

        fun term(): Double {
            var v = factor()
            while (peek() == '*' || peek() == '/') {
                val op = src[i++]
                if (i >= src.length) return v
                val r = factor()
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        fun expr(): Double {
            var v = term()
            while (peek() == '+' || peek() == '-') {
                val op = src[i++]
                if (i >= src.length) return v
                val r = term()
                v = if (op == '+') v + r else v - r
            }
            return v
        }
        exprRef = ::expr

        return try {
            val v = expr()
            if (i != src.length) null else if (v.isFinite()) Math.round(v * 100.0) / 100.0 else null
        } catch (e: Exception) {
            null
        }
    }

    // ───────────────────────── plans ─────────────────────────
    private fun str(o: JSONObject, key: String): String? = o.opt(key) as? String

    /** Turns a plan file's JSON into a [Plan], dropping anything malformed and filling in defaults, so old or hand-edited files still load. Returns null when there is no JSON. */
    fun normalizePlan(raw: JSONObject?, month: String): Plan? {
        if (raw == null) return null
        val cats = ArrayList<Category>()
        val seen = HashSet<String>()
        val list = raw.opt("categories") as? JSONArray
        if (list != null) {
            for (k in 0 until list.length()) {
                val c = list.opt(k) as? JSONObject ?: continue
                val id = (str(c, "id") ?: "").trim()
                if (id.isEmpty() || !seen.add(id)) continue
                val color = str(c, "color")
                cats += Category(
                    id = id,
                    name = (str(c, "name") ?: id).take(60),
                    color = if (color != null && HEX_RE.matches(color)) color.uppercase(Locale.US) else PALETTE[cats.size % PALETTE.size],
                    allocatedCents = maxOf(0L, toCents(numberish(c.opt("allocated")))),
                    rollover = c.opt("rollover") == true,
                    fixedRecurring = c.opt("fixed_recurring") == true,
                    icon = str(c, "icon")?.takeIf { it in ICON_KEYS } ?: "",
                )
            }
        }
        val gone = ArrayList<String>()
        (raw.opt("removed") as? JSONArray)?.let { a ->
            for (k in 0 until a.length()) (a.opt(k) as? String)?.let { if (it.isNotEmpty() && it !in seen && it !in gone) gone += it }
        }
        val m = str(raw, "month")
        return Plan(
            month = if (isValidMonth(m)) m!! else month,
            incomeCents = maxOf(0L, toCents(numberish(raw.opt("income")))),
            updatedAt = str(raw, "updated_at") ?: "",
            categories = cats,
            removed = gone,
        )
    }

    /** JSON string literal exactly like JS JSON.stringify for strings. */
    fun jsonString(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') sb.append(String.format(Locale.US, "\\u%04x", ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /** A plan as the exact text to write to its file: fixed key order, two-space indent, trailing newline. Both apps must produce identical bytes. */
    fun serializePlan(plan: Plan): String {
        val l = ArrayList<String>()
        l += "{"
        l += "  \"month\": ${jsonString(plan.month)},"
        l += "  \"income\": ${centsToJson(plan.incomeCents)},"
        l += "  \"updated_at\": ${jsonString(plan.updatedAt)},"
        if (plan.categories.isEmpty()) {
            l += "  \"categories\": []"
        } else {
            l += "  \"categories\": ["
            plan.categories.forEachIndexed { idx, c ->
                l += "    {"
                l += "      \"id\": ${jsonString(c.id)},"
                l += "      \"name\": ${jsonString(c.name)},"
                l += "      \"color\": ${jsonString(c.color)},"
                if (c.icon.isNotEmpty()) l += "      \"icon\": ${jsonString(c.icon)},"
                l += "      \"allocated\": ${centsToJson(c.allocatedCents)},"
                l += "      \"rollover\": ${c.rollover},"
                l += "      \"fixed_recurring\": ${c.fixedRecurring}"
                l += "    }" + if (idx < plan.categories.size - 1) "," else ""
            }
            l += "  ]"
        }
        if (plan.removed.isNotEmpty()) {
            l[l.size - 1] += ","
            l += "  \"removed\": [${plan.removed.joinToString(", ") { jsonString(it) }}]"
        }
        l += "}"
        return l.joinToString("\n") + "\n"
    }

    /** A category name → a short id-safe word ("Dining Out" → "dining_out"). */
    private fun slug(name: String): String =
        name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24).ifEmpty { "category" }

    /** n random hex digits (for new category and device ids). */
    fun randomHex(n: Int): String = UUID.randomUUID().toString().replace("-", "").take(n)

    /** A new, unused category id like "cat_dining_out_3f9a". */
    fun newCategoryId(name: String, existing: Collection<String>): String {
        var id: String
        do {
            id = "cat_${slug(name)}_${randomHex(4)}"
        } while (id in existing)
        return id
    }

    /** The categories a brand-new plan starts with. */
    fun starterCategories(): List<Category> = listOf(
        Category("cat_housing", "Housing", "#6C7CF0", 0, false, true, "home"),
        Category("cat_utilities", "Utilities", "#22B8CF", 0, false, true, "bolt"),
        Category("cat_groceries", "Groceries", "#34C38F", 0, true, false, "cart"),
        Category("cat_transport", "Transport", "#F5A524", 0, false, false, "car"),
        Category("cat_dining", "Dining Out", "#EF5DA8", 0, true, false, "utensils"),
        Category("cat_household", "Household", "#C08B5C", 0, false, false, "sofa"),
        Category("cat_fun", "Fun Money", "#9B7BF4", 0, false, false, "sparkles"),
        Category("cat_savings", "Savings", "#2EC4B6", 0, true, false, "piggy"),
    )

    /** An empty plan for a month, stamped with the current time. */
    fun newPlan(month: String, categories: List<Category> = emptyList(), incomeCents: Long = 0) =
        Plan(month, incomeCents, nowTs(), categories)


    // ───────────────────────── events ─────────────────────────
    fun parseJsonl(text: String, fileName: String): ParsedJsonl {
        if (text.isEmpty()) return ParsedJsonl(emptyList(), 0, false)
        val entries = ArrayList<RawEvent>()
        var malformed = 0
        var partial = false
        val parts = text.split('\n')
        val endsWithNewline = text.last() == '\n'
        for (k in parts.indices) {
            val line = parts[k].removeSuffix("\r").trim()
            if (line.isEmpty()) continue
            val isTail = k == parts.size - 1 && !endsWithNewline
            val ev: JSONObject? = try {
                // Reject trailing garbage like JSON.parse does.
                val tok = JSONTokener(line)
                val v = tok.nextValue()
                if (v is JSONObject && tok.nextClean() == 0.toChar()) v else null
            } catch (e: Exception) {
                null
            }
            if (ev == null || ev.opt("op") !is String) {
                if (isTail) partial = true else malformed++
                continue
            }
            entries += RawEvent(ev, fileName, k)
        }
        return ParsedJsonl(entries, malformed, partial)
    }

    /** The value as a number if it is one and isn't NaN or infinite. */
    private fun finiteNumber(v: Any?): Double? = (v as? Number)?.toDouble()?.takeIf { it.isFinite() }
    /** The value as a string if it is a non-empty one. */
    private fun nonEmptyString(v: Any?): String? = (v as? String)?.takeIf { it.isNotEmpty() }

    /** A transaction while edits are still being applied to it during merging. */
    private class MutableTx(
        val id: String, val ts: String, var date: String, val device: String, var author: String,
        var catId: String, var amountCents: Long, var note: String, var edited: Boolean, var updatedTs: String, val loggedBy: String = "",
        val income: Boolean = false,
    )

    /** Replays every device's events in one agreed order and returns the entries that are left, with spending and extra income as separate lists. Rules: the first "add" (or "income") for an id wins, edits apply in order, and a delete always wins, whatever order it arrives in. */
    fun mergeEvents(entries: List<RawEvent>): MergeResult {
        // Parse each timestamp once (decorate-sort); order: timestamp, then file name, then line.
        val keyed = entries.map { it to tsMillis(it.obj.opt("ts")) }
        val sorted = keyed.sortedWith { (a, ta), (b, tb) ->
            when {
                ta != tb -> ta.compareTo(tb)
                a.file != b.file -> a.file.compareTo(b.file)
                else -> a.line - b.line
            }
        }.map { it.first }
        val adds = LinkedHashMap<String, MutableTx>()
        val deleted = HashSet<String>()
        val edits = HashMap<String, MutableList<JSONObject>>()
        var invalid = 0
        for (e in sorted) {
            val ev = e.obj
            when (ev.opt("op")) {
                "add", "income" -> {
                    val isIncome = ev.opt("op") == "income"
                    val id = nonEmptyString(ev.opt("id"))
                    val catId = if (isIncome) INCOME_ID else nonEmptyString(ev.opt("cat_id"))
                    val amount = finiteNumber(ev.opt("amount"))
                    val date = ev.opt("date")
                    if (id == null || catId == null || amount == null || !isValidDate(date)) { invalid++; continue }
                    if (adds.containsKey(id)) continue
                    val ts = ev.opt("ts") as? String ?: ""
                    adds[id] = MutableTx(
                        id = id, ts = ts, date = date as String,
                        device = ev.opt("device") as? String ?: (parseTxFileName(e.file)?.first ?: ""),
                        author = ev.opt("author") as? String ?: "",
                        loggedBy = ev.opt("logged_by") as? String ?: "",
                        catId = catId, amountCents = toCents(amount),
                        note = ev.opt("note") as? String ?: "",
                        edited = false, updatedTs = ts, income = isIncome,
                    )
                }
                "delete" -> {
                    val t = nonEmptyString(ev.opt("target_id"))
                    if (t == null) { invalid++; continue }
                    deleted += t
                }
                "edit" -> {
                    val t = nonEmptyString(ev.opt("target_id"))
                    if (t == null) { invalid++; continue }
                    edits.getOrPut(t) { ArrayList() }.add(ev)
                }
                else -> invalid++
            }
        }
        val out = ArrayList<Tx>()
        for ((id, tx) in adds) {
            if (id in deleted) continue
            val list = edits[id]
            if (list != null) {
                val month = monthOfDate(tx.date)
                for (p in list) {
                    if (!tx.income) nonEmptyString(p.opt("cat_id"))?.let { tx.catId = it }
                    finiteNumber(p.opt("amount"))?.let { tx.amountCents = toCents(it) }
                    (p.opt("note") as? String)?.let { tx.note = it }
                    nonEmptyString(p.opt("author"))?.let { tx.author = it }
                    val d = p.opt("date")
                    if (isValidDate(d) && monthOfDate(d as String) == month) tx.date = d
                    tx.edited = true
                    (p.opt("ts") as? String)?.let { tx.updatedTs = it }
                }
            }
            out += Tx(tx.id, tx.ts, tx.date, tx.device, tx.author, tx.catId, tx.amountCents, tx.note, tx.edited, tx.updatedTs, tx.loggedBy, tx.income)
        }
        val tsOf = HashMap<String, Long>(out.size * 2)
        for (t in out) tsOf[t.id] = tsMillis(t.ts)
        out.sortWith { a, b ->
            val ta = tsOf.getValue(a.id)
            val tb = tsOf.getValue(b.id)
            when {
                a.date != b.date -> b.date.compareTo(a.date)
                ta != tb -> tb.compareTo(ta)
                else -> a.id.compareTo(b.id)
            }
        }
        val (income, spending) = out.partition { it.income }
        return MergeResult(spending, income, adds.keys.toSet(), invalid)
    }

    /** Builds an "add" event (a new expense or refund). `logged_by` is kept only when someone else entered it. */
    fun makeAddEvent(
        date: String, device: String, author: String, catId: String, amountCents: Long, note: String,
        id: String = UUID.randomUUID().toString(), ts: String = nowTs(), loggedBy: String = "",
    ) = OutEvent(
        "add", id, ts, device, date = date, author = author, catId = catId, amountCents = amountCents, note = note,
        // Who typed it in, when that's someone other than the person the spending belongs to.
        loggedBy = loggedBy.takeIf { it.isNotEmpty() && it != author },
    )

    /** Builds an "income" event: extra money coming in, such as a gift. Like "add", but with no category. [author] is who received it. */
    fun makeIncomeEvent(
        date: String, device: String, author: String, amountCents: Long, note: String,
        id: String = UUID.randomUUID().toString(), ts: String = nowTs(), loggedBy: String = "",
    ) = OutEvent(
        "income", id, ts, device, date = date, author = author, amountCents = amountCents, note = note,
        loggedBy = loggedBy.takeIf { it.isNotEmpty() && it != author },
    )

    /** Builds an "edit" event. Only the fields that are given are changed; the rest of the entry is left alone. */
    fun makeEditEvent(
        targetId: String, device: String, date: String? = null, catId: String? = null,
        amountCents: Long? = null, note: String? = null, ts: String = nowTs(), author: String? = null,
    ) = OutEvent("edit", UUID.randomUUID().toString(), ts, device, targetId = targetId, date = date, author = author, catId = catId, amountCents = amountCents, note = note)

    /** Builds a "delete" event for an entry. */
    fun makeDeleteEvent(targetId: String, device: String, ts: String = nowTs()) =
        OutEvent("delete", UUID.randomUUID().toString(), ts, device, targetId = targetId)

    /** One JSON line, fixed key order identical to the JS serializer, no newline. */
    fun serializeEvent(ev: OutEvent): String {
        val p = ArrayList<String>()
        p += "\"op\":${jsonString(ev.op)}"
        fun s(k: String, v: String?) { if (v != null) p += "${jsonString(k)}:${jsonString(v)}" }
        if (ev.op == "add" || ev.op == "income") {
            s("id", ev.id); s("ts", ev.ts); s("date", ev.date); s("device", ev.device); s("author", ev.author ?: "")
            s("logged_by", ev.loggedBy); s("cat_id", ev.catId)
            p += "\"amount\":${centsToJson(ev.amountCents ?: 0)}"
            s("note", ev.note ?: "")
        } else {
            s("id", ev.id); s("target_id", ev.targetId); s("ts", ev.ts); s("device", ev.device)
            if (ev.op == "edit") {
                s("date", ev.date); s("cat_id", ev.catId)
                if (ev.amountCents != null) p += "\"amount\":${centsToJson(ev.amountCents)}"
                s("note", ev.note); s("author", ev.author)
            }
        }
        return "{" + p.joinToString(",") + "}"
    }

    /** The id a one-tap fixed bill gets: "fixed-<category>-<month>". */
    private fun fixedStampBase(catId: String, month: String) = "fixed-$catId-$month"

    /** The id for logging a fixed bill: "fixed-<category>-<month>" the first time, so two devices tapping it offline produce one entry, not two. If that id was used before (the bill was deleted and logged again) it gets "-r2", "-r3", … */
    fun nextFixedStampId(catId: String, month: String, allIds: Set<String>): String {
        val base = fixedStampBase(catId, month)
        if (base !in allIds) return base
        var k = 2
        while (true) {
            val id = "$base-r$k"
            if (id !in allIds) return id
            k++
        }
    }

    // ───────────────────────── month view ─────────────────────────
    private class MonthData(
        val plan: Plan?, val planSource: String?, val planError: String?, val merged: MergeResult,
        val malformed: Int, val partialTail: Boolean, val files: List<String>,
    )

    /** A copy of a plan, used as-is for a later month that has no plan of its own. */
    fun inheritPlan(src: Plan, month: String): Plan = src.copy(month = month, removed = emptyList())

    /**
     * Categories in [earlier] (normally last month's) that [plan] doesn't have. A month with its own plan
     * doesn't pick up categories added to the month before it, so the Plan screen offers them. Leaves out
     * any removed on purpose, and any whose name is already in the plan (added again by hand).
     */
    fun missingCategories(plan: Plan, earlier: List<Category>): List<Category> {
        fun key(c: Category) = c.name.trim().lowercase(Locale.ROOT)
        val ids = plan.categories.map { it.id }.toSet() + plan.removed
        val names = plan.categories.map { key(it) }.toSet()
        return earlier.filter { it.id !in ids && key(it) !in names }
    }

    /** A category's numbers for one month while carry-overs are being worked out. */
    private data class Envelope(val allocated: Long, val carry: Long, val effective: Long, val spent: Long)

    /** Everything the screens need for one month, worked out from the raw files: the plan (or the one it inherits), each category with its carry-over, spending and status, the merged transactions, per-person totals, the forecast and any warnings. The loader supplies file contents; nothing here touches storage. */
    fun computeMonthView(month: String, loader: MonthLoader, today: LocalDate = Now.date()): MonthView {
        val dataMemo = HashMap<String, MonthData>()
        val envMemo = HashMap<String, Map<String, Envelope>?>()
        val ownMemo = HashMap<String, Pair<Plan?, String?>>()
        val planMonths = loader.planMonths().filter { isValidMonth(it) }.sorted()

        /** The month's own plan file, if it has one and it can be read (plus its read error). */
        fun ownPlan(m: String): Pair<Plan?, String?> = ownMemo.getOrPut(m) {
            val p = loader.plan(m)
            normalizePlan(p.json, m) to p.error
        }

        /** The plan a month runs on: its own, or else the newest readable plan before it (plans carry forward). */
        fun resolvePlan(m: String): Pair<Plan, String>? {
            ownPlan(m).first?.let { return it to m }
            val oldest = shiftMonth(m, -INHERIT_LOOKBACK_MONTHS)
            for (k in planMonths.indices.reversed()) {
                val pm = planMonths[k]
                if (pm >= m) continue
                if (pm < oldest) break
                val src = ownPlan(pm).first
                if (src != null) return inheritPlan(src, m) to pm
            }
            return null
        }

        fun monthData(m: String): MonthData = dataMemo.getOrPut(m) {
            val resolved = resolvePlan(m)
            val ev = loader.events(m)
            val merged = mergeEvents(ev.entries)
            MonthData(resolved?.first, resolved?.second, ownPlan(m).second, merged, ev.malformed + merged.invalid, ev.partialTail, ev.files)
        }

        fun spentByCat(txs: List<Tx>): Map<String, Long> {
            val map = HashMap<String, Long>()
            for (t in txs) map[t.catId] = (map[t.catId] ?: 0L) + t.amountCents
            return map
        }

        fun envelopes(m: String, depth: Int): Map<String, Envelope>? {
            if (envMemo.containsKey(m)) return envMemo[m]
            val d = monthData(m)
            val plan = d.plan
            if (plan == null) { envMemo[m] = null; return null }
            val spent = spentByCat(d.merged.transactions)
            val needsPrev = plan.categories.any { it.rollover }
            val prev = if (needsPrev && depth < ROLLOVER_MAX_DEPTH) envelopes(prevMonth(m), depth + 1) else null
            val map = LinkedHashMap<String, Envelope>()
            for (c in plan.categories) {
                var carry = 0L
                val p = prev?.get(c.id)
                if (c.rollover && p != null) carry = p.effective - p.spent
                map[c.id] = Envelope(c.allocatedCents, carry, c.allocatedCents + carry, spent[c.id] ?: 0L)
            }
            envMemo[m] = map
            return map
        }

        val cur = monthData(month)
        val env = envelopes(month, 0)
        val elapsed = monthElapsed(month, today)

        // The plan in effect this month (its own or carried forward), else the newest readable plan at all
        // (months before the first plan). Identical to core.js.
        val jotSource: String? = if (cur.plan != null) month else planMonths.lastOrNull { ownPlan(it).first != null }
        val jotPlan = jotSource?.let { if (it == month) cur.plan else ownPlan(it).first }
        val jotCategories = jotPlan?.categories?.map { JotCategory(it.id, it.name, it.color, resolveIcon(it)) } ?: emptyList()

        val nameLookup = HashMap<String, JotCategory>()
        jotCategories.forEach { nameLookup[it.id] = it }
        cur.plan?.categories?.forEach { nameLookup[it.id] = JotCategory(it.id, it.name, it.color, resolveIcon(it)) }

        val txs = cur.merged.transactions
        val liveIds = txs.map { it.id }.toHashSet()
        val planIds = cur.plan?.categories?.map { it.id }?.toHashSet() ?: HashSet()

        val categories = ArrayList<CategoryView>()
        var allocatedTotal = 0L
        var effectiveTotal = 0L
        var spentTotal = 0L
        if (cur.plan != null && env != null) {
            for (c in cur.plan.categories) {
                val e = env.getValue(c.id)
                val pct = if (e.effective > 0) e.spent.toDouble() / e.effective
                else if (e.spent > 0) Double.POSITIVE_INFINITY else 0.0
                val status = when {
                    e.effective <= 0 -> if (e.spent > 0) PaceStatus.OVER else PaceStatus.OK
                    pct > 1 -> PaceStatus.OVER
                    !c.fixedRecurring && pct > elapsed + PACE_TOLERANCE -> PaceStatus.AHEAD
                    else -> PaceStatus.OK
                }
                val base = fixedStampBase(c.id, month)
                val stamped = liveIds.any { it == base || it.startsWith("$base-r") }
                categories += CategoryView(
                    c.id, c.name, c.color, resolveIcon(c), c.rollover, c.fixedRecurring,
                    e.allocated, e.carry, e.effective, e.spent, e.effective - e.spent, pct, status, stamped,
                )
                allocatedTotal += e.allocated
                effectiveTotal += e.effective
                spentTotal += e.spent
            }
        }
        var uncategorizedSpent = 0L
        for (t in txs) if (t.catId !in planIds) uncategorizedSpent += t.amountCents
        if (cur.plan == null) spentTotal = 0
        spentTotal += uncategorizedSpent

        val authors = ArrayList<String>()
        fun sawAuthor(t: Tx) { if (t.author.isNotEmpty() && t.author !in authors) authors += t.author }
        val transactions = txs.map { t ->
            val c = nameLookup[t.catId]
            sawAuthor(t)
            TxView(
                t.id, t.ts, t.date, t.device, t.author, t.catId, t.amountCents, t.note, t.edited,
                c?.name ?: "Uncategorized", c?.color ?: UNCATEGORIZED_COLOR, t.catId in planIds,
                c?.icon ?: "tag", t.loggedBy,
            )
        }

        // Extra income: listed and totalled on its own. It never touches spending, budgets or the forecast.
        var extraIncome = 0L
        val income = cur.merged.income.map { t ->
            sawAuthor(t)
            extraIncome += t.amountCents
            TxView(
                t.id, t.ts, t.date, t.device, t.author, INCOME_ID, t.amountCents, t.note, t.edited,
                "Income", INCOME_COLOR, false, INCOME_ICON, t.loggedBy, income = true,
            )
        }

        // Spending per person (identical to core.js): totals and their categories, biggest first.
        class PC(val id: String, val name: String, val color: String, val icon: String) { var spent = 0L; var count = 0 }
        class PP(val name: String) { var spent = 0L; var count = 0; val cats = LinkedHashMap<String, PC>() }
        // One-tap fixed bills (ids starting "fixed-") belong to the household, not to whoever tapped the button.
        val personMap = LinkedHashMap<String, PP>()
        var sharedBills = 0L
        for (t in transactions) {
            if (t.id.startsWith("fixed-")) { sharedBills += t.amountCents; continue }
            val p = personMap.getOrPut(t.author) { PP(t.author) }
            p.spent += t.amountCents; p.count++
            val key = if (t.inPlan) t.catId else ""
            val pc = p.cats.getOrPut(key) { PC(key, t.catName, t.catColor, t.catIcon) }
            pc.spent += t.amountCents; pc.count++
        }
        val byPerson = personMap.values.map { p ->
            PersonSpend(p.name, p.spent, p.count, p.cats.values
                .sortedWith(compareByDescending<PC> { it.spent }.thenBy { it.id })
                .map { PersonCategory(it.id, it.name, it.color, it.icon, it.spent, it.count) })
        }.sortedWith(compareByDescending<PersonSpend> { it.spent }.thenBy { it.name })

        // Everyone seen recently, so you can log for a partner even before they've spent anything this month.
        val people = ArrayList(authors)
        for (k in 1..PEOPLE_LOOKBACK_MONTHS) {
            val merged = monthData(shiftMonth(month, -k)).merged
            for (t in merged.transactions + merged.income) {
                if (t.author.isNotEmpty() && t.author !in people) people += t.author
            }
        }
        people.sort()

        // Month-end forecast (identical to core.js). Bills count at their planned amount (or what was paid,
        // if more); everyday categories continue at their rate so far, blended with the planned rate in week one.
        val curMonth = localMonth(today)
        val forecast: Forecast
        if (cur.plan == null) {
            forecast = Forecast("none", spentTotal, 0, 0)
        } else if (month < curMonth) {
            for (i in categories.indices) categories[i] = categories[i].copy(projected = categories[i].spent)
            forecast = Forecast("closed", spentTotal, effectiveTotal, effectiveTotal - spentTotal)
        } else if (month > curMonth) {
            for (i in categories.indices) categories[i] = categories[i].copy(projected = maxOf(categories[i].spent, categories[i].effective))
            forecast = Forecast("upcoming", effectiveTotal, effectiveTotal, 0)
        } else {
            val daysIn = daysInMonth(month)
            val day = today.dayOfMonth
            val daysLeft = daysIn - day
            val w = minOf(1.0, day.toDouble() / FORECAST_RAMP_DAYS)
            var projected = uncategorizedSpent
            for (i in categories.indices) {
                val c = categories[i]
                val p = if (c.fixedRecurring) maxOf(c.spent, c.effective) else {
                    val actualRate = maxOf(0L, c.spent).toDouble() / day
                    val plannedRate = maxOf(0L, c.effective).toDouble() / daysIn
                    Math.round(c.spent + (w * actualRate + (1 - w) * plannedRate) * daysLeft)
                }
                categories[i] = c.copy(projected = p)
                projected += p
            }
            forecast = Forecast("current", projected, effectiveTotal, effectiveTotal - projected)
        }

        // Compared with the same point last month (identical to core.js).
        val cutoffDay = if (month < curMonth) 31 else if (month > curMonth) 0 else today.dayOfMonth
        val prevByCat = HashMap<String, Long>()
        var prevTotal = 0L
        var prevAny = false
        for (t in monthData(shiftMonth(month, -1)).merged.transactions) {
            if (t.id.startsWith("fixed-")) continue
            prevAny = true
            if (t.date.substring(8, 10).toInt() > cutoffDay) continue
            prevByCat[t.catId] = (prevByCat[t.catId] ?: 0L) + t.amountCents
            prevTotal += t.amountCents
        }
        val curEveryday = transactions.filter { !it.id.startsWith("fixed-") }.sumOf { it.amountCents }
        for (i in categories.indices) categories[i] = categories[i].copy(prevSpent = prevByCat[categories[i].id] ?: 0L)
        val compare = Compare(prevAny && cutoffDay > 0, curEveryday, prevTotal, cutoffDay)

        // Only this month and later ones: an old month without a newer category is just history.
        val lastMonth = if (cur.plan != null && cur.planSource == month && month >= localMonth(today)) resolvePlan(shiftMonth(month, -1)) else null
        val missing = if (cur.plan != null && lastMonth != null) missingCategories(cur.plan, lastMonth.first.categories) else emptyList()

        val plannedIncome = cur.plan?.incomeCents ?: 0L
        return MonthView(
            month = month,
            monthLabel = monthLabel(month),
            isCurrentMonth = month == localMonth(today),
            elapsed = elapsed,
            today = localDateIso(today),
            plan = cur.plan,
            planError = cur.planError,
            jotCategories = jotCategories,
            jotSourceMonth = jotSource,
            categories = categories,
            uncategorizedSpent = uncategorizedSpent,
            totals = Totals(plannedIncome, allocatedTotal, plannedIncome - allocatedTotal, effectiveTotal, spentTotal, extraIncome),
            transactions = transactions,
            income = income,
            authors = authors.sorted(),
            allIds = cur.merged.allIds,
            malformedLines = cur.malformed,
            partialTail = cur.partialTail,
            files = cur.files,
            planInherited = cur.plan != null && cur.planSource != month,
            planSourceMonth = cur.planSource,
            missing = missing,
            forecast = forecast,
            people = people,
            byPerson = byPerson,
            sharedBills = sharedBills,
            compare = compare,
        )
    }


    /** A month's spending and extra income as one list, newest first, for Activity. */
    fun monthEntries(view: MonthView): List<TxView> =
        (view.transactions + view.income).sortedWith(compareByDescending<TxView> { it.date }.thenByDescending { tsMillis(it.ts) }.thenBy { it.id })

    // ───────────────────────── devices ─────────────────────────
    /** One summary per device that has written logs, this device first, then newest activity first. Mirrors core.js. */
    fun summarizeDevices(logs: List<DeviceLog>, thisDevice: String): List<DeviceSummary> {
        class Acc(val id: String) {
            val files = ArrayList<String>(); val months = ArrayList<String>(); var entries = 0; var adds = 0; var malformed = 0
            var lastTs: String? = null; var lastMillis = 0L; val authors = ArrayList<String>()
        }
        val map = LinkedHashMap<String, Acc>()
        fun dev(id: String) = map.getOrPut(id) { Acc(id) }
        if (thisDevice.isNotEmpty()) dev(thisDevice)
        for (log in logs) {
            if (isConflictFile(log.name)) continue
            val info = parseTxFileName(log.name) ?: continue
            val d = dev(info.first)
            d.files += log.name
            if (info.second !in d.months) d.months += info.second
            val parsed = parseJsonl(log.text, log.name)
            d.malformed += parsed.malformed + if (parsed.partialTail) 1 else 0
            for (e in parsed.entries) {
                d.entries++
                if (e.obj.optString("op").let { it == "add" || it == "income" }) {
                    d.adds++
                    val a = e.obj.opt("author")
                    if (a is String && a.isNotEmpty() && a !in d.authors) d.authors += a
                }
                val ms = tsMillis(e.obj.opt("ts"))
                if (ms > d.lastMillis) { d.lastMillis = ms; d.lastTs = e.obj.opt("ts") as? String }
            }
            if (d.lastTs == null && log.mtime > d.lastMillis) d.lastMillis = log.mtime
        }
        return map.values.map { a ->
            DeviceSummary(a.id, a.id == thisDevice, a.files.sorted(), a.months.sorted(), a.entries, a.adds, a.malformed, a.lastTs, a.lastMillis, a.authors.sorted())
        }.sortedWith(compareByDescending<DeviceSummary> { it.isThis }.thenByDescending { it.lastMillis }.thenBy { it.device })
    }

    /** The readable event lines of a device log, exactly as written; torn or garbled lines are left behind. */
    fun moveLines(text: String): List<String> {
        val parts = text.split('\n')
        return parseJsonl(text, "").entries.map { parts[it.line].removeSuffix("\r").trim() }
    }


    // ───────────────────────── undo ─────────────────────────
    /**
     * The events that take back [action]. Logs are append-only, so undo is more events. A deleted id can
     * never come back (deletes always win), so putting an entry back adds it under a new id, keeping its
     * original time. Returns (month, event) pairs. Mirrors undoEvents in core.js.
     */
    fun undoEvents(action: UndoAction, device: String, allIds: Set<String> = emptySet()): List<Pair<String, OutEvent>> {
        val out = ArrayList<Pair<String, OutEvent>>()
        fun readd(t: TxView) {
            val month = monthOfDate(t.date)
            if (t.income) {
                out += month to makeIncomeEvent(t.date, device, t.author, t.amountCents, t.note, ts = t.ts, loggedBy = t.loggedBy)
                return
            }
            val id = if (t.id.startsWith("fixed-")) nextFixedStampId(t.catId, month, allIds) else UUID.randomUUID().toString()
            out += month to makeAddEvent(t.date, device, t.author, t.catId, t.amountCents, t.note, id = id, ts = t.ts, loggedBy = t.loggedBy)
        }
        when (action) {
            is UndoAction.Added -> action.items.forEach { (id, month) -> out += month to makeDeleteEvent(id, device) }
            is UndoAction.Edited -> {
                val b = action.before
                out += monthOfDate(b.date) to makeEditEvent(b.id, device, date = b.date, catId = b.catId.takeIf { !b.income }, amountCents = b.amountCents, note = b.note, author = b.author.takeIf { it.isNotEmpty() })
            }
            is UndoAction.Moved -> {
                out += action.newMonth to makeDeleteEvent(action.newId, device)
                readd(action.before)
            }
            is UndoAction.Deleted -> readd(action.before)
        }
        return out
    }

    // ───────────────────────── backup & restore ─────────────────────────
    /**
     * What restoring [backup] into a folder holding [current] would do. Restore only ever adds: entries the
     * folder no longer has go into THIS device's logs, and plan files it no longer has are written back.
     * Nothing that's there now is changed or removed. Mirrors planRestore in core.js.
     */
    fun planRestore(backup: List<BackupFile>, current: List<BackupFile>, thisDevice: String): RestorePlan {
        val have = HashSet<String>()
        val names = HashSet<String>()
        for (f in current) {
            names += f.name
            if (!isConflictFile(f.name) && parseTxFileName(f.name) != null) have += moveLines(f.text)
        }
        val appends = java.util.TreeMap<String, ArrayList<String>>()
        val plans = ArrayList<BackupFile>()
        var entries = 0
        for (f in backup.sortedBy { it.name }) {
            if (isConflictFile(f.name)) continue
            val tx = parseTxFileName(f.name)
            if (tx != null) {
                val own = txFileName(thisDevice, tx.second)
                for (l in moveLines(f.text)) {
                    if (!have.add(l)) continue
                    appends.getOrPut(own) { ArrayList() } += l
                    entries++
                }
            } else if (parsePlanFileName(f.name) != null && f.name !in names) {
                if (runCatching { JSONObject(f.text) }.isSuccess) { plans += f; names += f.name }
            }
        }
        return RestorePlan(appends.map { it.key to it.value.toList() }, plans, entries)
    }

    private val BACKUP_NAME = Regex("^[A-Za-z0-9._~-]+$")
    private val BACKUP_PLAN = Regex("^plan-\\d{4}-\\d{2}\\b.*\\.json$")
    private val BACKUP_TX = Regex("^tx-.+\\.jsonl$")

    /** True for the files a backup holds: plans and logs, conflict copies included. */
    fun isBackupFile(name: String) = BACKUP_NAME.matches(name) && (BACKUP_PLAN.matches(name) || BACKUP_TX.matches(name))

    // ───────────────────────── year view ─────────────────────────
    val MONTH_SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private const val TREND_RECENT_MONTHS = 3

    /** Wraps a loader so many month views in a row read and parse each file once. */
    fun memoLoader(loader: MonthLoader): MonthLoader = object : MonthLoader {
        private val plans = HashMap<String, PlanRead>()
        private val events = HashMap<String, EventsRead>()
        private var months: List<String>? = null
        override fun plan(month: String) = plans.getOrPut(month) { loader.plan(month) }
        override fun events(month: String) = events.getOrPut(month) { loader.events(month) }
        override fun planMonths() = months ?: loader.planMonths().also { months = it }
    }

    /**
     * A calendar year at a glance. Each month up to today is worked out exactly like the month view, so
     * the numbers always agree with it. Averages and trends use complete months only (finished months
     * with a plan or spending). Mirrors computeYearView in core.js.
     */
    fun computeYearView(year: Int, loader: MonthLoader, today: LocalDate = Now.date()): YearView {
        val l = memoLoader(loader)
        val curMonth = localMonth(today)
        val months = ArrayList<MonthSummary>()
        class Acc(val id: String) {
            var name = ""; var color = ""; var icon = "tag"; var fixed = false
            val monthly = arrayOfNulls<Long>(12); var total = 0L; var budget = 0L
        }
        val cats = LinkedHashMap<String, Acc>()
        val people = LinkedHashMap<String, LongArray>() // spent, count
        val tracked = BooleanArray(12)
        var sharedBills = 0L

        for (i in 0 until 12) {
            val m = "$year-" + (i + 1).toString().padStart(2, '0')
            if (m > curMonth) {
                months += MonthSummary(m, MONTH_SHORT[i], "future", false, false, 0, 0, 0)
                continue
            }
            val v = computeMonthView(m, l, today)
            // Averages and trends are about spending, so a month with nothing but extra income isn't "tracked".
            tracked[i] = v.plan != null || v.transactions.isNotEmpty()
            val hasData = tracked[i] || v.income.isNotEmpty()
            months += MonthSummary(
                m, MONTH_SHORT[i], if (m == curMonth) "current" else "past", hasData, v.plan != null,
                v.totals.spent, if (v.plan != null) v.totals.effective else 0, v.totals.income, v.totals.extraIncome,
            )
            for (c in v.categories) {
                val e = cats.getOrPut(c.id) { Acc(c.id) }
                e.name = c.name; e.color = c.color; e.icon = c.icon; e.fixed = c.fixedRecurring
                e.monthly[i] = c.spent; e.total += c.spent; e.budget += c.effective
            }
            if (v.uncategorizedSpent != 0L) {
                val e = cats.getOrPut(UNCATEGORIZED_ID) { Acc(UNCATEGORIZED_ID) }
                e.name = "Uncategorized"; e.color = UNCATEGORIZED_COLOR; e.icon = "tag"
                e.monthly[i] = v.uncategorizedSpent; e.total += v.uncategorizedSpent
            }
            for (p in v.byPerson) {
                val a = people.getOrPut(p.name) { LongArray(2) }
                a[0] += p.spent; a[1] += p.count.toLong()
            }
            sharedBills += v.sharedBills
        }

        val complete = months.indices.filter { months[it].state == "past" && tracked[it] }
        val n = complete.size
        val recentN = minOf(TREND_RECENT_MONTHS, n / 2)
        val earlier = complete.subList(0, n - recentN)
        val recent = complete.subList(n - recentN, n)

        val categories = cats.values.map { c ->
            for (i in 0 until 12) if (months[i].hasData && months[i].state != "future" && c.monthly[i] == null) c.monthly[i] = 0L
            val completeSum = complete.sumOf { c.monthly[it]!! }
            val recentSum = recent.sumOf { c.monthly[it]!! }
            val earlierSum = earlier.sumOf { c.monthly[it]!! }
            val trend = if (recentN > 0 && earlierSum > 0) {
                val r = recentSum.toDouble() / recentN
                val e = earlierSum.toDouble() / earlier.size
                Math.round((r - e) * 100 / e).toInt()
            } else null
            YearCategory(
                c.id, c.name, c.color, c.icon, c.fixed, c.monthly.toList(), c.total, c.budget,
                if (n > 0) Math.round(completeSum.toDouble() / n) else null,
                if (recentN > 0) Math.round(recentSum.toDouble() / recentN) else null,
                if (recentN > 0) Math.round(earlierSum.toDouble() / earlier.size) else null,
                trend,
            )
        }.filter { it.total != 0L || it.budget != 0L }
            .sortedWith(compareByDescending<YearCategory> { it.total }.thenBy { it.id })

        val spent = months.sumOf { it.spent }
        val budget = months.sumOf { it.budget }
        val income = months.sumOf { it.income }
        val extraIncome = months.sumOf { it.extraIncome }
        val completeSpent = complete.sumOf { months[it].spent }
        return YearView(
            year = year,
            isCurrentYear = year.toString() == curMonth.substring(0, 4),
            months = months,
            totals = YearTotals(spent, budget, income, extraIncome, income + extraIncome - spent),
            completeMonths = n,
            avgMonthly = if (n > 0) Math.round(completeSpent.toDouble() / n) else null,
            trendRecentMonths = recentN,
            trendEarlierMonths = earlier.size,
            categories = categories,
            people = people.map { (k, a) -> YearPerson(k, a[0], a[1].toInt()) }
                .sortedWith(compareByDescending<YearPerson> { it.spent }.thenBy { it.name }),
            sharedBills = sharedBills,
        )
    }

    /** Every entry of the given months, spending and extra income together (categories and people resolved), oldest first. */
    fun transactionsForMonths(monthList: List<String>, loader: MonthLoader, today: LocalDate = Now.date()): List<TxView> {
        val l = memoLoader(loader)
        return monthList.flatMap { m -> computeMonthView(m, l, today).let { it.transactions + it.income } }
            .sortedWith(compareBy<TxView> { it.date }.thenBy { tsMillis(it.ts) }.thenBy { it.id })
    }

    // ───────────────────────── CSV export ─────────────────────────
    // UTF-8 with a byte-order mark, CRLF, plain-number amounts; text a spreadsheet would run as a
    // formula gets a leading apostrophe. Mirrors core.js.
    private const val CSV_BOM = "\uFEFF"
    private val CSV_FORMULA = Regex("^[=+\\-@\t\r]")
    private val CSV_QUOTE = Regex("[\",\r\n]")

    /** A text cell for a CSV file: quoted when needed, and with a leading apostrophe if a spreadsheet would treat it as a formula. */
    fun csvText(v: String?): String {
        var s = v ?: ""
        if (CSV_FORMULA.containsMatchIn(s)) s = "'" + s
        if (CSV_QUOTE.containsMatchIn(s)) s = "\"" + s.replace("\"", "\"\"") + "\""
        return s
    }

    /** Cents → a plain decimal like "84.50" for a CSV cell, so spreadsheets can add it up. Empty for null. */
    fun csvAmount(cents: Long?): String {
        if (cents == null) return ""
        val a = Math.abs(cents)
        return (if (cents < 0) "-" else "") + (a / 100) + "." + (a % 100).toString().padStart(2, '0')
    }

    /** Rows → CSV text: UTF-8 byte-order mark first, commas between cells, CRLF line endings. */
    private fun csvJoin(rows: List<List<String>>) = CSV_BOM + rows.joinToString("\r\n") { it.joinToString(",") } + "\r\n"

    /** The transactions export: one row per entry. Extra income has its own last column, so adding up Amount still gives what was spent. */
    fun transactionsCsv(txs: List<TxView>): String {
        val rows = ArrayList<List<String>>()
        rows += listOf("Date", "Category", "Amount", "Note", "Person", "Logged by", "ID", "Income")
        for (t in txs) rows += listOf(t.date, csvText(t.catName), if (t.income) "" else csvAmount(t.amountCents), csvText(t.note), csvText(t.author), csvText(t.loggedBy), csvText(t.id), if (t.income) csvAmount(t.amountCents) else "")
        return csvJoin(rows)
    }

    /** The year summary export: one row per category, one column per month, then totals. */
    fun yearCsv(y: YearView): String {
        val rows = ArrayList<List<String>>()
        rows += listOf("Category") + MONTH_SHORT.map { "$it ${y.year}" } + listOf("Total", "Monthly average", "Budget")
        for (c in y.categories) rows += listOf(csvText(c.name)) + c.monthly.map { csvAmount(it) } + listOf(csvAmount(c.total), csvAmount(c.avg), csvAmount(c.budget))
        fun monthRow(label: String, value: (MonthSummary) -> Long, total: Long, avg: Long?) =
            listOf(label) + y.months.map { if (it.state == "future" || !it.hasData) "" else csvAmount(value(it)) } + listOf(csvAmount(total), csvAmount(avg), "")
        rows += monthRow("Total spent", { it.spent }, y.totals.spent, y.avgMonthly)
        rows += monthRow("Budget", { it.budget }, y.totals.budget, null)
        rows += monthRow("Income", { it.income }, y.totals.income, null)
        rows += monthRow("Extra income", { it.extraIncome }, y.totals.extraIncome, null)
        return csvJoin(rows)
    }
}
