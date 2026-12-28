package app.epoch.budget

import android.Manifest
import android.content.pm.ProviderInfo
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.epoch.budget.core.Category
import app.epoch.budget.core.Ledger
import app.epoch.budget.data.BudgetRepository
import app.epoch.budget.data.SyncFolder
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * Counts storage-provider round trips for the hot paths. On a phone every call is an IPC
 * to the storage provider, so this is what makes reloads and saves feel slow.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PerfTest {
    private lateinit var repo: BudgetRepository
    private val today = LocalDate.of(2026, 12, 14)

    @After
    fun releaseClock() = TestClock.release()

    @Before
    fun setUp() {
        TestClock.pin()
        val dir = File(System.getProperty("epoch.out") ?: "build/test-out", "perf-folder").apply { deleteRecursively(); mkdirs() }
        // A realistic year: 12 monthly plans with rollover categories, two devices logging ~40 purchases a month each.
        val cats = listOf(
            Category("cat_housing", "Mortgage", "#6C7CF0", 210000, false, true),
            Category("cat_groceries", "Groceries", "#34C38F", 90000, true, false),
            Category("cat_dining", "Dining Out", "#EF5DA8", 30000, true, false),
            Category("cat_fun", "Fun Money", "#9B7BF4", 20000, true, false),
            Category("cat_savings", "Savings", "#2EC4B6", 100000, true, false),
        )
        for (m in 1..12) {
            val month = String.format("2026-%02d", m)
            File(dir, Ledger.planFileName(month)).writeText(Ledger.serializePlan(Ledger.newPlan(month, cats, 650000)))
            for (dev in listOf("android-a8f3", "linux-3fa1")) {
                val sb = StringBuilder()
                repeat(40) { i ->
                    val day = String.format("%s-%02d", month, 1 + i % 28)
                    sb.append(Ledger.serializeEvent(Ledger.makeAddEvent(day, dev, "Me", cats[1 + i % 4].id, 1000L + i * 37, "Purchase $i"))).append('\n')
                }
                File(dir, Ledger.txFileName(dev, month)).writeText(sb.toString())
            }
        }
        TestDocsProvider.rootDir = dir
        val info = ProviderInfo().apply {
            authority = TestDocsProvider.AUTHORITY; exported = true; grantUriPermissions = true
            readPermission = Manifest.permission.MANAGE_DOCUMENTS; writePermission = Manifest.permission.MANAGE_DOCUMENTS
        }
        Robolectric.buildContentProvider(TestDocsProvider::class.java).create(info)
        val tree = DocumentsContract.buildTreeDocumentUri(TestDocsProvider.AUTHORITY, TestDocsProvider.ROOT_ID)
        repo = BudgetRepository(SyncFolder(ApplicationProvider.getApplicationContext(), tree), "android-a8f3")
    }

    private fun measure(label: String, block: () -> Unit): Int {
        TestDocsProvider.calls.set(0)
        TestDocsProvider.latencyMs = 15 // typical-ish SAF round trip on a mid-range phone
        val t0 = System.nanoTime()
        block()
        val ms = (System.nanoTime() - t0) / 1_000_000
        TestDocsProvider.latencyMs = 0
        val n = TestDocsProvider.calls.get()
        println("PERF $label: $n provider calls, ~$ms ms at 15 ms/call")
        return n
    }

    @Test
    fun hotPaths() {
        measure("cold reload") { repo.reload("2026-12", today) }
        measure("warm reload (nothing changed)") { repo.reload("2026-12", today) }
        measure("poll (signature only)") { repo.folder.signature() }
        measure("save expense") {
            repo.append("2026-12", Ledger.makeAddEvent("2026-12-14", "android-a8f3", "Me", "cat_groceries", 4520, "Kroger"))
        }
        measure("reload after save") { repo.reload("2026-12", today) }
        val (v, _) = repo.reload("2026-12", today)
        org.junit.Assert.assertEquals(81, v.transactions.size)
    }

    @Test
    fun appendAfterTornLineStartsFreshLine() {
        val f = File(TestDocsProvider.rootDir, Ledger.txFileName("android-a8f3", "2026-12"))
        f.writeText(f.readText().trimEnd('\n') + "\n{\"op\":\"add\",\"id\":\"tor")
        repo.reload("2026-12", today)
        repo.append("2026-12", Ledger.makeAddEvent("2026-12-14", "android-a8f3", "Me", "cat_groceries", 4520, "after torn"))
        val lines = f.readText().split('\n')
        org.junit.Assert.assertTrue(lines.any { it.startsWith("{\"op\":\"add\",\"id\":\"tor") && !it.contains("after torn") })
        val (v, _) = repo.reload("2026-12", today)
        org.junit.Assert.assertTrue(v.transactions.any { it.note == "after torn" })
        org.junit.Assert.assertEquals(81, v.transactions.size)
    }

    @Test
    fun cpuCostOfComputingAMonth() {
        repo.reload("2026-12", today)
        val t0 = System.nanoTime()
        repeat(50) { repo.reload("2026-12", today) }
        println("PERF compute (cached) per reload: ${(System.nanoTime() - t0) / 50 / 1000} us")
    }
}
