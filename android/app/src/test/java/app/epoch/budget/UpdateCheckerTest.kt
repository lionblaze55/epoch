package app.epoch.budget

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.epoch.budget.data.ReleaseInfo
import app.epoch.budget.data.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class UpdateCheckerTest {
    @Test
    fun comparesVersionsNumerically() {
        assertTrue(UpdateChecker.compareVersions("1.2.10", "1.2.9") > 0)
        assertTrue(UpdateChecker.compareVersions("v1.1.1", "1.1.0") > 0)
        assertEquals(0, UpdateChecker.compareVersions("1.1", "1.1.0"))
        assertTrue(UpdateChecker.compareVersions("1.0.9", "1.1.0") < 0)
        assertEquals(0, UpdateChecker.compareVersions("2.0.0-beta", "2.0.0"))
    }

    @Test
    fun parsesGithubReleasesAndKeepsOnlyTheChangelog() {
        val json = """
        [
          {"tag_name":"v1.2.0","draft":false,"prerelease":false,"html_url":"https://github.com/x/r/v1.2.0","published_at":"2027-01-10T10:00:00Z",
           "body":"- **New thing.** It works.\r\n- Fix\r\n\r\n**Install:** download `epoch.apk`...\r\n\r\nSHA-256 of `epoch.apk`: `abc`\r\n\r\nEnjoying Epoch? [Support it on Ko-fi](https://ko-fi.com/x)",
           "assets":[{"name":"SHA256SUMS.txt","browser_download_url":"https://x/s"},{"name":"epoch.apk","browser_download_url":"https://x/epoch.apk"}]},
          {"tag_name":"v1.3.0-rc1","draft":false,"prerelease":true,"body":"","assets":[]},
          {"tag_name":"v9.0.0","draft":true,"prerelease":false,"body":"","assets":[]},
          {"tag_name":"v1.1.0","draft":false,"prerelease":false,"body":"- Older\n\n**Download:** `epoch.apk`","assets":[]}
        ]
        """.trimIndent()
        val list = UpdateChecker.parseReleases(json)
        assertEquals(listOf("1.2.0", "1.1.0"), list.map { it.version })
        assertEquals("- **New thing.** It works.\n- Fix", list[0].notes)
        assertEquals("https://x/epoch.apk", list[0].apkUrl)
        assertEquals("- Older", list[1].notes)
        assertNull(list[1].apkUrl)
    }

    @Test
    fun findsEveryNewerVersionNewestFirst() {
        fun r(v: String) = ReleaseInfo(v, "- $v", "https://p/$v", null, "")
        val result = UpdateChecker.check("1.1.1") { listOf(r("1.1.0"), r("1.2.0"), r("1.1.1"), r("1.10.0")) }
        assertEquals(listOf("1.10.0", "1.2.0"), result.newer.map { it.version })
        assertEquals("1.10.0", result.latest?.version)
        assertFalse(UpdateChecker.check("2.0.0") { listOf(r("1.2.0")) }.available)
    }
}
