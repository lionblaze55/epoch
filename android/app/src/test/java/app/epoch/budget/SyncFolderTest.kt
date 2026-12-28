package app.epoch.budget

import android.Manifest
import android.content.pm.ProviderInfo
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.epoch.budget.core.Ledger
import app.epoch.budget.data.BudgetRepository
import app.epoch.budget.data.SyncFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Exercises the real SAF code path (DocumentsContract + ContentResolver) against a document provider. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncFolderTest {
    private lateinit var dir: File
    private lateinit var repo: BudgetRepository
    private lateinit var folder: SyncFolder
    private val today = LocalDate.of(2026, 12, 14)

    @After
    fun releaseClock() = TestClock.release()

    @Before
    fun setUp() {
        TestClock.pin()
        dir = File(System.getProperty("epoch.out") ?: "build/test-out", "android-written").apply {
            deleteRecursively(); mkdirs()
        }
        File(javaClass.getResource("/fixture")!!.toURI()).listFiles()!!.forEach { it.copyTo(File(dir, it.name)) }
        TestDocsProvider.rootDir = dir
        val info = ProviderInfo().apply {
            authority = TestDocsProvider.AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS
            writePermission = Manifest.permission.MANAGE_DOCUMENTS
        }
        Robolectric.buildContentProvider(TestDocsProvider::class.java).create(info)
        val tree = DocumentsContract.buildTreeDocumentUri(TestDocsProvider.AUTHORITY, TestDocsProvider.ROOT_ID)
        folder = SyncFolder(ApplicationProvider.getApplicationContext(), tree)
        repo = BudgetRepository(folder, "android-test")
    }

    @Test
    fun readsMergesAppendsAndWritesThroughSaf() {
        // read + merge via DocumentsContract listing
        val v = repo.loadMonthView("2026-12", today)
        assertEquals(9, v.transactions.size) // 10 adds, duplicated fixed stamp collapsed
        assertTrue(v.partialTail) // half-synced line skipped quietly
        assertEquals(listOf("plan-2026-12.sync-conflict-20261202-101500-7QWERTY.json"), v.conflictFiles)
        assertEquals(-8000L, v.categories.first { it.id == "cat_groceries" }.carry)
        assertTrue(v.categories.first { it.id == "cat_housing" }.fixedStamped)
        val aldi = v.transactions.first { it.note == "Aldi - cleaning supplies" }
        assertEquals("cat_household", aldi.catId)

        val sigBefore = folder.signature()

        // append to our own (new) log, then simulate a torn line from a crash and append again
        repo.append("2026-12", Ledger.makeAddEvent("2026-12-14", "android-test", "Wife", "cat_groceries", 4520, "Kroger"))
        val own = File(dir, "tx-android-test-2026-12.jsonl")
        own.appendText("{\"op\":\"add\",\"id\":\"torn")
        repo.append("2026-12", Ledger.makeAddEvent("2026-12-14", "android-test", "Wife", "cat_dining", 1280, "Coffee ☕"))
        val lines = own.readText().split("\n")
        assertEquals(4, lines.size) // 3 lines + trailing empty
        assertTrue(lines[1].startsWith("{\"op\":\"add\",\"id\":\"torn"))
        assertTrue(lines[2].contains("Coffee ☕"))
        assertEquals("", lines[3])
        assertFalse("provider must not have created a renamed duplicate", dir.list()!!.any { it.contains(" (1)") })

        // edit + delete events go to our own log too
        val target = v.transactions.first { it.note == "Pho night" }
        repo.append("2026-12", Ledger.makeEditEvent(target.id, "android-test", amountCents = 7000, note = "Pho night + tip"))
        val movie = v.transactions.first { it.note == "Movie" }
        repo.append("2026-12", Ledger.makeDeleteEvent(movie.id, "android-test"))

        assertNotEquals(sigBefore, folder.signature())

        val v2 = repo.loadMonthView("2026-12", today)
        assertEquals(10, v2.transactions.size) // +2 adds, -1 delete
        assertEquals(1, v2.malformedLines) // the torn line, now newline-terminated
        assertEquals(7000L, v2.transactions.first { it.id == target.id }.amountCents)

        // whole-file plan write through "wt"
        val plan = repo.readPlan("2026-12")!!
        repo.writePlan(plan.copy(incomeCents = 700000))
        assertEquals(700000L, repo.readPlan("2026-12")!!.incomeCents)
        repo.writePlan(plan.copy(categories = plan.categories.take(2)))
        val reread = repo.readPlan("2026-12")!!
        assertEquals(2, reread.categories.size) // truncated, no stale tail from the longer file

        // a brand-new month plan file is created with its exact name
        repo.writePlan(Ledger.inheritPlan(reread, "2027-01"))
        assertTrue(File(dir, "plan-2027-01.json").exists())
        println("ANDROID_WRITTEN_DIR=" + dir.absolutePath)
    }
}
