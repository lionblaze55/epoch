package app.epoch.budget

import androidx.compose.ui.test.performScrollTo
import android.Manifest
import android.content.pm.ProviderInfo
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import app.epoch.budget.ui.YearSort
import androidx.compose.ui.test.assertTextContains
import android.net.Uri
import java.time.LocalDate
import app.epoch.budget.widget.WidgetSnapshot
import app.epoch.budget.widget.EpochWidgets
import app.epoch.budget.core.Ledger
import app.epoch.budget.data.Backup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import androidx.core.graphics.Insets
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.epoch.budget.data.AppSettings
import app.epoch.budget.data.BudgetRepository
import app.epoch.budget.data.ReleaseSource
import app.epoch.budget.data.ReleaseInfo
import app.epoch.budget.data.SyncFolder
import app.epoch.budget.ui.BudgetViewModel
import app.epoch.budget.ui.CatSort
import app.epoch.budget.ui.EpochApp
import app.epoch.budget.ui.EpochTheme
import app.epoch.budget.ui.PendingFolder
import app.epoch.budget.ui.SetupScreen
import app.epoch.budget.ui.UiState
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * End-to-end walkthrough of every screen, driving the real ViewModel against a SAF document
 * provider backed by a copy of the fixture Syncthing folder. Each step writes a PNG.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
class WalkthroughTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val out = File(System.getProperty("epoch.out") ?: "build/test-out", "android-screens").apply { mkdirs() }
    private val main get() = shadowOf(android.os.Looper.getMainLooper())

    private fun shot(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage(File(out, "$name.png").absolutePath)
    }

    private fun waitFor(what: String, cond: () -> Boolean) {
        // Pump the paused main looper so viewModelScope (Dispatchers.Main) continuations run.
        try { compose.waitUntil(10_000) { main.idle(); cond() } } catch (e: Throwable) {
            captureScreenRoboImage(File(out, "FAIL-" + what.replace(' ', '-') + ".png").absolutePath)
            throw e
        }
        compose.waitForIdle()
        assertTrue(what, cond())
    }

    /** Let queued snackbars time out (virtual time only moves when told to). */
    private fun settle() {
        // Snackbar timeouts run on the Compose test clock: advance it past the 4 s duration.
        repeat(3) { compose.waitForIdle(); compose.mainClock.advanceTimeBy(5_000); main.idle() }
        compose.waitForIdle()
    }

    /** Robolectric's main-looper clock only moves when told to; let the 0.8 s plan autosave fire. */
    private fun passDebounce() { compose.waitForIdle(); main.idleFor(Duration.ofSeconds(1)) }

    /** The screen's vertical list (Activity also has horizontal chip rows). */
    private fun list() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    private fun scrollToTag(tag: String) = list().performScrollToNode(hasTestTag(tag))
    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun nav(label: String) = compose.onAllNodesWithText(label).filterToOne(hasClickAction()).performClick()
    private fun tapKeys(keys: String) = keys.forEach { tap(it.toString()) }

    private fun startApp(clean: Boolean = false): Pair<BudgetViewModel, File> {
        val dir = File(out.parentFile, if (clean) "clean-folder" else "walkthrough-folder").apply { deleteRecursively(); mkdirs() }
        File(javaClass.getResource("/fixture")!!.toURI()).listFiles()!!.forEach {
            if (clean && it.name.contains(".sync-conflict-")) return@forEach
            val target = File(dir, it.name)
            if (clean && it.name.endsWith(".jsonl")) {
                // A normal day: no half-synced trailing line.
                val t = it.readText()
                target.writeText(if (t.endsWith("\n")) t else t.substring(0, t.lastIndexOf('\n') + 1))
            } else it.copyTo(target)
        }
        TestDocsProvider.rootDir = dir
        val info = ProviderInfo().apply {
            authority = TestDocsProvider.AUTHORITY; exported = true; grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS; writePermission = Manifest.permission.MANAGE_DOCUMENTS
        }
        Robolectric.buildContentProvider(TestDocsProvider::class.java).create(info)
        val tree = DocumentsContract.buildTreeDocumentUri(TestDocsProvider.AUTHORITY, TestDocsProvider.ROOT_ID)
        val folder = SyncFolder(ApplicationProvider.getApplicationContext(), tree)
        val settings = AppSettings(tree.toString(), "android-a8f3", "Wife", false)
        val vm = BudgetViewModel(ApplicationProvider.getApplicationContext(), autoBoot = false)
        vm.attachForTest(BudgetRepository(folder, settings.deviceId), settings, "Internal storage/Syncthing/Budget", "2026-12")
        compose.setContent { EpochTheme { EpochApp(vm) } }
        waitFor("view loaded") { vm.state.value.view?.month == "2026-12" }
        return vm to dir
    }

    // Today is pinned (see TestClock) so the walkthrough and its screenshots don't change with the calendar.
    @Before
    fun pinClock() = TestClock.pin()

    @After
    fun releaseClock() = TestClock.release()

    @Test
    fun walkthrough() {
        val (vm, dir) = startApp()

        // ── Quick add ──
        shot("10-add-empty")
        tapKeys("45.20+12.80")
        tap("Add expense")
        compose.waitForIdle()
        shot("11-add-needs-category")
        tap("Groceries")
        shot("12-add-split-receipt-ready")
        tap("Add expense")
        waitFor("saved") { vm.state.value.view!!.transactions.any { it.amountCents == 5800L } }
        shot("13-add-saved")
        tap("Today")
        shot("14-add-date-picker")
        tap("Cancel")
        tap("−"); tapKeys("19.99")
        tap("Household")
        shot("15-add-refund")
        tap("Household")
        repeat(6) { compose.onNodeWithContentDescription("Backspace (hold to clear)").performClick() }

        // Bills are folded away until asked for.
        compose.onNodeWithText("Mortgage").assertDoesNotExist()
        compose.onNodeWithTag("toggle-bills").performClick()
        compose.onNodeWithText("Mortgage").assertExists()
        shot("16-add-bills-shown")
        compose.onNodeWithTag("toggle-bills").performClick()

        // Log something for a partner who hasn't used Epoch yet: add them, then switch from the avatar.
        vm.addPerson("Alex")
        compose.onNodeWithTag("who-switch").performClick()
        compose.waitForIdle()
        shot("17-add-switch-person")
        compose.onNodeWithTag("switch-Alex").performClick()
        waitFor("acting as Alex") { vm.state.value.actingAs == "Alex" }
        settle()
        tapKeys("18.50")
        tap("Dining Out")
        shot("18-add-for-partner")
        tap("Add expense for Alex")
        waitFor("saved for Alex") { vm.state.value.view!!.transactions.any { it.author == "Alex" && it.amountCents == 1850L && it.loggedBy == "Wife" } }
        compose.onNodeWithTag("who-switch").performClick()
        compose.onNodeWithTag("switch-Wife").performClick()
        waitFor("back to self") { vm.state.value.actingAs.isEmpty() }
        settle()

        // ── Insights ──
        nav("Insights")
        shot("20-insights")
        list().performScrollToKey("charts")
        shot("21-insights-attention-charts")
        tap("Rings")
        shot("22-insights-rings")
        tap("Side")
        list().performScrollToKey("c-cat_dining")
        compose.onNodeWithTag("bar-Dining Out").performClick()
        compose.onNodeWithText("The line marks today", substring = true).assertExists()
        shot("23-insights-categories")
        list().performScrollToKey("daily")
        shot("24-insights-by-day-and-biggest")
        list().performScrollToKey("cat-head")
        compose.onNodeWithTag("cat-sort").performClick()
        compose.waitForIdle()
        shot("24b-insights-sort-menu")
        compose.onNodeWithTag("sort-SPENT").performClick()
        waitFor("sorted") { vm.state.value.catSort == CatSort.SPENT }
        settle()
        shot("24c-insights-sorted-most-spent")
        vm.setCatSort(CatSort.PLAN)
        settle()
        list().performScrollToIndex(0)

        // Per-person insights.
        list().performScrollToKey("who")
        shot("25-insights-who-spent-what")
        compose.onNodeWithTag("person-Me").performClick()
        waitFor("person view") { vm.state.value.insightPerson == "Me" }
        list().performScrollToIndex(0)
        compose.onNodeWithTag("person-hero").assertExists()
        shot("26-insights-one-person")
        list().performScrollToKey("p-cats")
        shot("27-insights-one-person-categories")
        list().performScrollToIndex(0)
        tap("Everyone")
        waitFor("everyone") { vm.state.value.insightPerson.isEmpty() }

        // ── Plan ──
        nav("Plan")
        shot("30-plan")
        compose.onAllNodesWithText("Groceries").onFirst().performClick()
        shot("31-plan-slice-selected")
        scrollToTag("more-cat_dining")
        shot("32-plan-categories")
        scrollToTag("more-cat_groceries")
        compose.onNodeWithTag("more-cat_groceries").performClick()
        shot("33-plan-category-menu")
        tap("Icon & colour")
        shot("34-plan-icon-colour-picker")
        compose.onNodeWithTag("icon-apple").performClick()
        compose.onNodeWithTag("color-#8BD450").performClick()
        shot("35-plan-icon-colour-changed")
        tap("Done")
        passDebounce()
        waitFor("icon saved") { vm.state.value.view!!.plan!!.categories.first { it.id == "cat_groceries" }.icon == "apple" }
        assertEquals("apple", JSONObject(File(dir, "plan-2026-12.json").readText()).getJSONArray("categories").getJSONObject(2).getString("icon"))
        compose.onNodeWithTag("more-cat_groceries").performClick()
        tap("Remove")
        shot("36-plan-remove-confirm")
        tap("Cancel")

        list().performScrollToIndex(1)
        tap("Log bills (1)")
        waitFor("utilities stamped") { vm.state.value.view!!.categories.first { it.id == "cat_utilities" }.fixedStamped }
        scrollToTag("more-cat_utilities")
        shot("37-plan-fixed-bill-logged")

        list().performScrollToIndex(0)
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("5000")
        passDebounce()
        waitFor("income saved") { vm.state.value.view!!.plan!!.incomeCents == 500_000L }
        shot("38-plan-over-allocated")
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("6500")
        passDebounce()
        waitFor("income restored") { vm.state.value.view!!.plan!!.incomeCents == 650_000L }

        // A new month needs no setup: it runs on December's plan until something changes.
        val janFile = File(TestDocsProvider.rootDir, "plan-2027-01.json")
        compose.onNodeWithContentDescription("Next month").performClick()
        waitFor("january, carried over") { vm.state.value.view?.month == "2027-01" && vm.state.value.view?.planInherited == true }
        check(!janFile.exists()) { "January should not have a plan file yet" }
        compose.onNodeWithTag("plan-inherited").assertExists()
        shot("39-plan-new-month-carried-over")
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("6800")
        passDebounce()
        waitFor("january has its own plan") { vm.state.value.view?.planInherited == false }
        check(janFile.exists()) { "Editing January should create its plan file" }
        scrollToTag("more-cat_dining")
        shot("40-plan-own-version")
        nav("Insights")
        compose.onNodeWithTag("forecast").assertExists()
        shot("41-insights-upcoming-month")
        compose.onNodeWithContentDescription("Previous month").performClick()
        waitFor("december") { vm.state.value.view?.month == "2026-12" }

        // ── Activity ──
        settle()
        nav("Activity")
        shot("50-activity")
        compose.onNodeWithTag("chip-Wife").performClick()
        shot("51-activity-filtered")
        compose.onNodeWithTag("chip-Everyone").performClick()
        list().performScrollToNode(androidx.compose.ui.test.hasText("Pho night"))
        tap("Pho night")
        compose.onNodeWithTag("edit-who-Alex").performClick()
        shot("52-activity-edit-sheet")
        tap("Save changes")
        waitFor("reassigned") { vm.state.value.view!!.transactions.any { it.note == "Pho night" && it.author == "Alex" } }
        settle()
        list().performScrollToIndex(0)
        compose.onAllNodesWithContentDescription("Delete").onFirst().performClick()
        shot("53-activity-delete-confirm")
        val before = vm.state.value.view!!.transactions.size
        compose.onNodeWithTag("confirm-delete").performClick()
        waitFor("deleted") { vm.state.value.view!!.transactions.size == before - 1 }

        // Delete is also in the edit sheet, behind the same warning; confirming closes the sheet too.
        settle()
        list().performScrollToNode(androidx.compose.ui.test.hasText("Pho night"))
        tap("Pho night")
        compose.onNodeWithTag("edit-delete").performClick()
        shot("54-activity-delete-from-edit")
        compose.onNodeWithTag("confirm-delete").performClick()
        waitFor("deleted from sheet") { vm.state.value.view!!.transactions.none { it.note.startsWith("Pho night") } }
        compose.onNodeWithText("Save changes").assertDoesNotExist()

        // ── Privacy ──
        settle()
        compose.onNodeWithContentDescription("Hide amounts").performClick()
        nav("Insights")
        shot("60-privacy-insights")
        nav("Plan")
        shot("61-privacy-plan")
        nav("Add")
        shot("62-privacy-add")
        compose.onNodeWithContentDescription("Show amounts").performClick()

        // ── Plan file mid-sync ──
        val plan = File(dir, "plan-2026-12.json")
        val text = plan.readText()
        plan.writeText(text.take(180))
        vm.reload()
        waitFor("plan error") { vm.state.value.view?.planError != null }
        nav("Plan")
        shot("63-plan-waiting-for-sync")
        plan.writeText(text)
        vm.reload()
        waitFor("plan back") { vm.state.value.view?.plan != null }

        // ── Settings ──
        settle()
        nav("Settings")
        shot("70-settings")

        // Updates: a fake GitHub with a newer version (tests never touch the network).
        vm.releaseSource = ReleaseSource {
            listOf(
                ReleaseInfo("9.1.0", "- **Budgets for two months at once.** Plan ahead with ease.\n- Faster sync", "https://example.invalid/9.1.0", "https://example.invalid/epoch.apk", ""),
                ReleaseInfo("9.0.0", "- New icons", "https://example.invalid/9.0.0", null, ""),
                ReleaseInfo("0.9.0", "- Too old to show", "https://example.invalid/0.9.0", null, ""),
            )
        }
        vm.checkForUpdates(manual = false)
        waitFor("update found") { vm.state.value.update?.available == true }
        compose.onNodeWithTag("update-popup").assertExists()
        compose.onNodeWithText("Too old to show", substring = true).assertDoesNotExist()
        shot("74-update-popup")
        compose.onNodeWithTag("update-later").performClick()
        waitFor("popup hidden for now") { vm.state.value.updatePopupDismissed }
        compose.onNodeWithTag("update-popup").assertDoesNotExist()
        check(vm.state.value.updatePopupOn) { "Later must not turn the popup off" }

        // "Don't show again" turns the popup off for good; only Settings brings it back.
        vm.restoreUpdatePopupForTest()
        compose.onNodeWithTag("update-never").performClick()
        waitFor("popup off") { !vm.state.value.updatePopupOn }
        compose.onNodeWithTag("update-popup").assertDoesNotExist()
        settle()
        list().performScrollToNode(hasTestTag("update-check-now"))
        shot("75-settings-updates")
        compose.onNodeWithTag("switch-update-popup").performScrollTo().performClick()
        waitFor("popup back on") { vm.state.value.updatePopupOn }
        compose.onNodeWithTag("update-popup").assertDoesNotExist() // it comes back from the next launch

        val own = File(dir, "tx-android-a8f3-2026-12.jsonl").readText()
        assertTrue(own.contains("\"amount\":58"))
        assertTrue(own.contains("\"op\":\"delete\""))
        assertTrue(own.contains("fixed-cat_utilities-2026-12"))
    }

    @Test
    fun cleanFolder() {
        startApp(clean = true)
        shot("90-clean-add")
        nav("Insights"); shot("91-clean-insights")
        nav("Plan"); shot("92-clean-plan")
        nav("Activity"); shot("93-clean-activity")
    }

    @Test
    fun yearView() {
        val (vm, dir) = startApp(clean = true)
        // The rest of the year arrives from a tablet (same data as the browser walkthrough).
        File(javaClass.getResource("/year-history")!!.toURI()).listFiles()!!.forEach { it.copyTo(File(dir, it.name), overwrite = true) }
        vm.reload()
        nav("Insights")
        compose.onNodeWithTag("mode-year").performClick()
        waitFor("year computed") { vm.state.value.yearView?.completeMonths == 11 }
        settle()
        shot("28-insights-year")

        list().performScrollToNode(hasTestTag("year-chart"))
        compose.onNodeWithTag("ym-2026-11").performClick()
        compose.onNodeWithTag("year-tip").assertTextContains("November 2026", substring = true)
        shot("28a-insights-year-month-tapped")
        list().performScrollToNode(hasTestTag("year-trends"))
        shot("28b-insights-year-trends")
        list().performScrollToNode(hasTestTag("year-sort"))
        compose.onNodeWithTag("year-sort").performClick()
        compose.onNodeWithTag("ysort-RISE").performClick()
        waitFor("sorted by rise") { vm.state.value.yearSort == YearSort.RISE }
        list().performScrollToNode(hasTestTag("yc-cat_groceries"))
        shot("28c-insights-year-categories")

        // Tapping a month twice opens it.
        list().performScrollToNode(hasTestTag("year-chart"))
        compose.onNodeWithTag("ym-2026-08").performClick()
        compose.onNodeWithTag("ym-2026-08").performClick()
        waitFor("August opened") { vm.state.value.view?.month == "2026-08" && !vm.state.value.insightYear }
        shot("28d-insights-month-opened-from-year")

        compose.onNodeWithTag("mode-year").performClick()
        waitFor("back on the year") { vm.state.value.yearView?.year == 2026 }
        compose.onNodeWithTag("year-prev").performClick()
        waitFor("2025 computed") { vm.state.value.yearView?.year == 2025 }
        compose.onNodeWithText("Nothing in 2025 yet").assertExists()
        shot("28e-insights-year-empty")

        // ── CSV export: built in the view model, written to wherever the user picks ──
        fun export(kind: String, month: String): String {
            vm.prepareExport(kind, month)
            waitFor("$kind export built") { vm.state.value.pendingExport != null }
            val target = File(dir.parentFile, "export-$kind.csv").apply { delete() }
            vm.finishExport(Uri.fromFile(target))
            waitFor("$kind export written") { target.exists() && target.length() > 0 }
            return target.readText()
        }
        val summary = export("summary", "2026-01")
        assertTrue(summary.startsWith("\uFEFFCategory,Jan 2026,"))
        assertTrue(summary.contains("\r\nDining Out,"))
        val all = export("all", "2026-12")
        assertTrue(all.startsWith("\uFEFFDate,Category,Amount,Note,Person,Logged by,ID,Income\r\n"))
        assertTrue(all.contains("\r\n2026-01-"))
        assertTrue(all.trim().split("\r\n").size > 200)

        nav("Settings")
        settle()
        list().performScrollToNode(hasTestTag("export-all"))
        shot("76-settings-export")
    }

    @Test
    fun devices() {
        val (vm, dir) = startApp(clean = true)
        // Like a folder after a few reinstalls: two phone ids nobody uses any more, plus the laptop (linux-3fa1).
        fun add(id: String, ts: String, date: String, cat: String, amount: String, author: String, note: String) =
            """{"op":"add","id":"$id","ts":"$ts","date":"$date","device":"x","author":"$author","cat_id":"$cat","amount":$amount,"note":"$note"}"""
        File(dir, "tx-android-020f-2026-10.jsonl").writeText(
            add("o1", "2026-10-03T12:00:00.000Z", "2026-10-03", "cat_groceries", "84.5", "Wife", "Costco") + "\n" +
                add("o2", "2026-10-09T12:00:00.000Z", "2026-10-09", "cat_dining", "31", "Me", "Pho") + "\n" +
                """{"op":"edit","id":"e1","ts":"2026-10-10T12:00:00.000Z","target_id":"o2","device":"x","amount":33.25}""" + "\n" + "{\"op\":\"add\",broken\n")
        File(dir, "tx-android-020f-2026-11.jsonl").writeText(add("o3", "2026-11-02T12:00:00.000Z", "2026-11-02", "cat_fun", "45", "Wife", "Concert") + "\n")
        File(dir, "tx-android-2614-2026-10.jsonl").writeText(add("o4", "2026-10-20T12:00:00.000Z", "2026-10-20", "cat_kids", "60", "Wife", "Shoes") + "\n")

        fun spent(month: String): Pair<Long, Int> {
            vm.setMonth(month)
            waitFor("$month loaded") { vm.state.value.view?.month == month }
            return vm.state.value.view!!.let { it.totals.spent to it.transactions.size }
        }
        vm.reload()
        val before = listOf("2026-10", "2026-11", "2026-12").associateWith { spent(it) }
        assertEquals(8450L + 3325L + 6000L, before["2026-10"]!!.first)

        nav("Settings")
        waitFor("devices listed") { vm.state.value.devices?.size == 4 }
        settle()
        list().performScrollToNode(hasTestTag("tidy-old"))
        shot("77-settings-devices")
        compose.onNodeWithTag("tidy-old").performClick()
        compose.onNodeWithTag("move-dialog").assertExists()
        shot("77a-settings-devices-tidy-confirm")
        compose.onNodeWithTag("move-confirm").performClick()
        waitFor("old devices moved") { vm.state.value.devices?.map { it.device } == listOf("android-a8f3", "linux-3fa1") && !vm.state.value.devicesBusy }
        settle()
        list().performScrollToNode(hasTestTag("device-linux-3fa1"))
        shot("77b-settings-devices-tidied")

        // The old files are gone, their lines live on in this device's logs, and every month adds up the same.
        assertTrue(dir.list()!!.none { it.contains("020f") || it.contains("2614") })
        val octLog = File(dir, "tx-android-a8f3-2026-10.jsonl").readText()
        assertTrue(octLog.contains("\"id\":\"o1\"") && octLog.contains("\"id\":\"e1\"") && octLog.contains("\"id\":\"o4\""))
        assertTrue(!octLog.contains("broken"))
        listOf("2026-10", "2026-11", "2026-12").forEach { assertEquals("totals for $it", before[it], spent(it)) }

        // A device used recently gets a warning before it's moved.
        nav("Settings")
        list().performScrollToNode(hasTestTag("move-linux-3fa1"))
        compose.onNodeWithTag("move-linux-3fa1").performClick()
        compose.onNodeWithText("was used in the last 30 days", substring = true).assertExists()
        shot("77c-settings-devices-recent-warning")
        compose.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun deviceIdSurvivesReinstall() {
        val a = app.epoch.budget.data.stableDeviceHex("3f2a9c0d11e4b7aa")
        assertEquals(a, app.epoch.budget.data.stableDeviceHex("3f2a9c0d11e4b7aa"))
        assertTrue(Regex("^[0-9a-f]{6}$").matches(a!!))
        assertTrue(a != app.epoch.budget.data.stableDeviceHex("3f2a9c0d11e4b7ab"))
        assertEquals(null, app.epoch.budget.data.stableDeviceHex(null))
        assertEquals(null, app.epoch.budget.data.stableDeviceHex("9774d56d682e549c"))
    }

    /** Person first, then the note, then the amount: the keypad has to be easy to get back to. */
    @Test
    fun noteBeforeAmount() {
        val (vm, _) = startApp(clean = true)
        val count = vm.state.value.view!!.transactions.size
        val note = compose.onNodeWithTag("jot-note")
        /** Pretends the phone's keyboard opened or closed (Robolectric has none). */
        fun keyboard(up: Boolean) {
            compose.runOnUiThread {
                val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, if (up) 700 else 0))
                    .setVisible(WindowInsetsCompat.Type.ime(), up).build()
                val content = compose.activity.findViewById<android.view.ViewGroup>(android.R.id.content)
                ViewCompat.dispatchApplyWindowInsets(content.getChildAt(0), insets) // the ComposeView
            }
            compose.waitForIdle()
        }
        /** Puts the cursor in the note, does something, and expects the note to have let go of it. */
        fun leavesNote(what: String, action: () -> Unit) {
            note.performClick()
            note.assertIsFocused()
            action()
            compose.waitForIdle()
            try { note.assertIsNotFocused() } catch (e: AssertionError) { throw AssertionError("$what should leave the note", e) }
        }

        compose.onNodeWithTag("who-switch").performClick()
        compose.onNodeWithTag("switch-Me").performClick()
        waitFor("acting as Me") { vm.state.value.actingAs == "Me" }
        note.performClick()
        note.performTextReplacement("Farmers market")
        compose.onNodeWithText("Tap to enter the amount").assertExists()
        shot("19a-add-note-first")
        compose.onNodeWithTag("jot-amount").performClick()
        note.assertIsNotFocused()
        compose.onNodeWithText("Tap to enter the amount").assertDoesNotExist()

        leavesNote("Done on the keyboard") { note.performImeAction() }
        leavesNote("The user menu") { compose.onNodeWithTag("who-switch").performClick() }
        compose.onNodeWithTag("switch-Me").performClick()
        leavesNote("Picking a category") { tap("Groceries") }
        leavesNote("Hiding the keyboard") { keyboard(true); note.assertIsFocused(); keyboard(false) }

        tapKeys("12.50")
        settle() // the "Logging for Me" message covers the save button until it goes away
        compose.onNodeWithText("Add expense for Me").performClick()
        waitFor("added") { vm.state.value.view!!.transactions.size == count + 1 }
        val tx = vm.state.value.view!!.transactions.first { it.note == "Farmers market" }
        assertEquals("Me", tx.author)
        assertEquals(1250L, tx.amountCents)
    }

    /** On a small phone the keypad shrinks a little so two rows of categories still fit above it. */
    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h680dp-xhdpi")
    fun smallPhone() {
        startApp(clean = true)
        compose.onNodeWithText("Groceries").assertIsDisplayed()
        compose.onNodeWithText("Household").assertIsDisplayed() // first tile of the second row
        shot("19e-add-small-phone")
    }

    /** January has its own plan, so categories added to December later are offered on the Plan tab: add them back, or leave them out. */
    @Test
    fun missingCategories() {
        val (vm, dir) = startApp(clean = true)
        val jan = File(dir, "plan-2027-01.json")
        val dec = Ledger.normalizePlan(JSONObject(File(dir, "plan-2026-12.json").readText()), "2026-12")!!
        jan.writeText(Ledger.serializePlan(dec.copy(month = "2027-01", categories = dec.categories.filterNot { it.id == "cat_kids" || it.id == "cat_fun" })))
        compose.onNodeWithContentDescription("Next month").performClick()
        waitFor("january") { vm.state.value.view?.month == "2027-01" }
        nav("Plan")
        compose.onNodeWithText("2 categories from December aren't in January").assertExists()
        shot("40a-plan-missing-categories")
        tap("Add them")
        compose.onNodeWithTag("plan-missing").assertDoesNotExist()
        passDebounce()
        waitFor("saved") { vm.state.value.view?.plan?.categories?.size == dec.categories.size }
        assertEquals(dec.categories.toSet(), vm.state.value.view!!.plan!!.categories.toSet()) // exactly as they were, ids included

        // Removing one on purpose is remembered, so it isn't offered back.
        vm.removeCategory("cat_kids")
        passDebounce()
        waitFor("removed") { vm.state.value.view?.plan?.removed == listOf("cat_kids") }
        compose.onNodeWithTag("plan-missing").assertDoesNotExist()
        assertTrue(jan.readText().contains("\"removed\": [\"cat_kids\"]"))
    }

    /** Extra income (a gift, a side job): no category, never spending, shown in Insights, Activity and the year. */
    @Test
    fun extraIncome() {
        val (vm, dir) = startApp(clean = true)
        fun view() = vm.state.value.view!!
        fun spending() = Triple(view().totals.spent, view().transactions.size, view().forecast)
        val t0 = spending()

        // Income is a tile next to the categories.
        tap("Income")
        tap("−"); tapKeys("5")
        tap("Add income")
        compose.onNodeWithText("Income has to be more than zero").assertExists()
        repeat(2) { compose.onNodeWithContentDescription("Backspace (hold to clear)").performClick() }
        compose.onNodeWithText("Income has to be more than zero").assertDoesNotExist() // gone once the amount changes
        tapKeys("150")
        compose.onNodeWithTag("jot-note").performTextReplacement("Gift from Grandma")
        shot("19c-add-income")
        tap("Add income")
        waitFor("income added") { view().totals.extraIncome == 15000L }
        compose.onNodeWithText("Add expense").assertExists() // back to normal for the next purchase
        assertEquals(t0, spending())
        val line = File(dir, "tx-android-a8f3-2026-12.jsonl").readLines().last()
        assertTrue(line, line.startsWith("{\"op\":\"income\"") && !line.contains("cat_id"))

        // No category and no note is fine too, and it can be taken back.
        tap("Income")
        tapKeys("40")
        tap("Add income")
        waitFor("second added") { view().totals.extraIncome == 19000L }
        compose.onNodeWithTag("jot-undo").performClick()
        waitFor("second undone") { view().totals.extraIncome == 15000L }
        settle()

        // Insights shows it as one line, which opens just the income.
        nav("Insights")
        list().performScrollToKey("income")
        shot("28-insights-extra-income")
        compose.onNodeWithTag("income-row").performClick()
        compose.onNodeWithText("1 transaction (filtered)").assertExists()
        shot("55-activity-income-only")
        nav("Insights")
        nav("Activity")
        compose.onNodeWithText("Gift from Grandma").assertExists()
        shot("56-activity-with-income")

        // Editing offers no category; moving it to another month and back keeps it income.
        tap("Gift from Grandma")
        compose.onNodeWithText("Edit income").assertExists()
        compose.onNodeWithText("Who received it").assertExists()
        shot("57-edit-income")
        tap("Cancel")
        val gift = view().income.single()
        vm.editTransaction(gift, "2026-11-28", "ignored", 15000, gift.note)
        waitFor("moved") { view().income.isEmpty() }
        tap("Undo")
        waitFor("move undone") { view().totals.extraIncome == 15000L }
        settle()
        vm.deleteTransaction(view().income.single())
        waitFor("deleted") { view().income.isEmpty() }
        tap("Undo")
        waitFor("delete undone") { view().income.singleOrNull()?.note == "Gift from Grandma" }
        assertEquals(t0, spending())
        settle()

        nav("Insights")
        compose.onNodeWithTag("mode-year").performClick()
        waitFor("year") { vm.state.value.yearView?.totals?.extraIncome == 15000L }
        shot("29-year-extra-income")
        vm.setInsightYear(false)
    }

    @Test
    fun undoBackupRestore() {
        val (vm, dir) = startApp(clean = true)
        fun snap() = vm.state.value.view!!.let { it.totals.spent to it.transactions.size }
        fun spent(month: String): Pair<Long, Int> {
            vm.setMonth(month)
            waitFor("$month loaded") { vm.state.value.view?.month == month }
            return snap()
        }
        val t0 = snap()

        // Add, then take it back from the confirmation on the Add screen.
        tapKeys("9.99")
        tap("Groceries")
        tap("Add expense")
        waitFor("added") { snap().second == t0.second + 1 }
        compose.onNodeWithTag("jot-undo").assertExists()
        shot("19-add-undo")
        compose.onNodeWithTag("jot-undo").performClick()
        waitFor("add undone") { snap() == t0 }

        // Delete, then Undo on the message.
        nav("Activity")
        settle()
        compose.onAllNodesWithContentDescription("Delete").onFirst().performClick()
        compose.onNodeWithTag("confirm-delete").performClick()
        waitFor("deleted") { snap().second == t0.second - 1 }
        compose.onNodeWithText("Undo").assertExists()
        shot("54-activity-delete-undo")
        tap("Undo")
        waitFor("delete undone") { snap() == t0 }

        // Edit, then Undo: every field goes back.
        val tx = vm.state.value.view!!.transactions.first { it.note == "Pho night" }
        vm.editTransaction(tx, tx.date, "cat_fun", 100, "changed by mistake")
        waitFor("edited") { vm.state.value.view!!.transactions.any { it.note == "changed by mistake" } }
        tap("Undo")
        waitFor("edit undone") { snap() == t0 && vm.state.value.view!!.transactions.any { it.id == tx.id && it.note == "Pho night" && it.catId == tx.catId && it.amountCents == tx.amountCents } }

        // Move to another month, then Undo: it's back in December and gone from November.
        val nov0 = spent("2026-11")
        spent("2026-12")
        vm.editTransaction(tx, "2026-11-28", tx.catId, tx.amountCents, tx.note)
        waitFor("moved") { snap().second == t0.second - 1 }
        tap("Undo")
        waitFor("move undone") { snap() == t0 }
        assertEquals(nov0, spent("2026-11"))
        assertEquals(t0, spent("2026-12"))

        // ── Backup: one zip with every plan and log ──
        vm.prepareBackup()
        waitFor("backup built") { vm.state.value.pendingExport?.kind == "backup" }
        val zip = File(dir.parentFile, "epoch-backup.zip").apply { delete() }
        vm.finishExport(Uri.fromFile(zip))
        waitFor("backup written") { zip.exists() && zip.length() > 0 }
        val inZip = Backup.unzip(zip.readBytes())
        assertEquals(dir.list()!!.filter { Ledger.isBackupFile(it) }.sorted(), inZip.map { it.name }.sorted())
        inZip.forEach { assertEquals(it.name, File(dir, it.name).readText(), it.text) }

        // A log and a plan get lost (a bad delete that Syncthing copied everywhere), then come back.
        File(dir, "tx-linux-3fa1-2026-11.jsonl").delete()
        File(dir, "plan-2026-11.json").delete()
        vm.reload()
        waitFor("November lost entries") { spent("2026-11") != nov0 }
        spent("2026-12")
        nav("Settings")
        settle()
        list().performScrollToNode(hasTestTag("backup-now"))
        shot("78-settings-backup")
        vm.previewRestore(Uri.fromFile(zip), "epoch-backup-2026-12-23.zip")
        waitFor("restore previewed") { vm.state.value.pendingRestore != null }
        compose.onNodeWithTag("restore-dialog").assertExists()
        shot("78a-settings-restore-confirm")
        compose.onNodeWithTag("restore-confirm").performClick()
        waitFor("restored") { File(dir, "plan-2026-11.json").exists() && vm.state.value.pendingRestore == null }
        assertEquals(nov0, spent("2026-11"))
        assertEquals(t0, spent("2026-12"))
        assertTrue("restore must not write another device's log", !File(dir, "tx-linux-3fa1-2026-11.jsonl").exists())
        // Restoring the same backup again finds nothing to do.
        assertEquals(0, BudgetRepository(SyncFolder(ApplicationProvider.getApplicationContext(), DocumentsContract.buildTreeDocumentUri(TestDocsProvider.AUTHORITY, TestDocsProvider.ROOT_ID)), "android-a8f3").previewRestore(inZip).let { it.entries + it.plans.size })

        // A backup made by the browser page opens here too.
        val js = Backup.unzip(javaClass.getResource("/js-backup.zip")!!.readBytes())
        assertEquals(listOf("plan-2026-12.json", "tx-linux-aaaa-2026-12.jsonl"), js.map { it.name })
        assertTrue(js[0].text.contains("é ✓") && js[1].text.contains("from the browser"))
    }

    @Test
    fun widget() {
        val (vm, _) = startApp(clean = true)
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        fun render(s: WidgetSnapshot, name: String): android.view.View {
            val v = EpochWidgets.views(ctx, s).apply(ctx, android.widget.FrameLayout(ctx))
            val d = ctx.resources.displayMetrics.density
            val w = (330 * d).toInt(); val h = (74 * d).toInt()
            v.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File(out, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            return v
        }
        fun text(v: android.view.View, id: Int) = v.findViewById<android.widget.TextView>(id).text.toString()

        val view = vm.state.value.view!!
        val real = EpochWidgets.snapshot(view, false, LocalDate.of(2026, 12, 23)) // an explicit date: 9 days left, today included
        assertEquals(view.totals.effective - view.totals.spent, real.left)
        assertEquals(9, real.daysLeft)
        val v = render(real, "79-widget")
        assertEquals("Left of ${Ledger.formatMoney(real.budget).removeSuffix(".00")} · 9 days left", text(v, R.id.w_label))
        assertEquals(Ledger.formatMoney(real.left), text(v, R.id.w_amount))
        // Everything fits in a one-row widget.
        val root = v as android.view.ViewGroup
        val body = root.getChildAt(0) as android.view.ViewGroup
        assertTrue("widget content is clipped", body.height <= root.height - root.paddingTop - root.paddingBottom)

        val over = render(WidgetSnapshot(true, true, left = -4210, budget = 330000, spent = 334210, daysLeft = 1), "79a-widget-over")
        assertEquals("Over budget · 1 day left", text(over, R.id.w_label))
        assertEquals("$42.10", text(over, R.id.w_amount))
        val hidden = render(real.copy(privacy = true), "79b-widget-privacy")
        assertEquals("$•••", text(hidden, R.id.w_amount))
        assertEquals("Left this month · 9 days left", text(hidden, R.id.w_label))
        assertEquals("Spent this month · no plan yet", text(render(WidgetSnapshot(true, false, spent = 1234, daysLeft = 3), "79c-widget-no-plan"), R.id.w_label))
        assertEquals("Not set up", text(render(WidgetSnapshot(false), "79d-widget-not-set-up"), R.id.w_amount))
        // With nothing saved on the phone, the widget says so instead of failing.
        assertTrue(!EpochWidgets.load(ctx).setUp)
    }

    @Test fun setupEmpty() = setup("01-setup", UiState(loading = false, needsSetup = true))

    @Test fun setupFolderChosen() = setup(
        "02-setup-folder-chosen",
        UiState(loading = false, needsSetup = true, pendingFolder = PendingFolder("content://x", "Internal storage/Syncthing/Budget", 2, 4)),
        author = "Wife",
    )

    @Test fun setupLostAccess() = setup(
        "03-setup-lost-access",
        UiState(loading = false, needsSetup = true, author = "Wife", setupError = "Lost access to Internal storage/Syncthing/Budget. Pick the folder again."),
    )

    private fun setup(name: String, state: UiState, author: String? = null) {
        val vm = BudgetViewModel(ApplicationProvider.getApplicationContext(), autoBoot = false)
        compose.setContent { EpochTheme { SetupScreen(state, vm) } }
        if (author != null) compose.onAllNodes(hasSetTextAction())[0].performTextReplacement(author)
        shot(name)
    }
}
