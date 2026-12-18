package app.epoch.budget.data

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One published version on GitHub, with its changelog section. */
data class ReleaseInfo(
    val version: String,
    /** The changelog for this version, as written in CHANGELOG.md (Markdown). */
    val notes: String,
    val pageUrl: String,
    /** Direct link to epoch.apk for this version, or null if the release has no APK. */
    val apkUrl: String?,
    val publishedAt: String,
)

/** What a check found: every version newer than the one installed, newest first. */
data class UpdateResult(val current: String, val newer: List<ReleaseInfo>) {
    val latest: ReleaseInfo? get() = newer.firstOrNull()
    val available: Boolean get() = newer.isNotEmpty()
}

/** Where releases come from. The real one asks GitHub; tests pass a fake. */
fun interface ReleaseSource {
    /** The published releases (not drafts or pre-releases), in any order. Throws on network errors. */
    fun releases(): List<ReleaseInfo>
}

/**
 * Asks GitHub whether there's a newer Epoch. This is the only network request the app makes:
 * one anonymous GET to GitHub's public releases list. Nothing about the user or their budget is sent.
 */
object UpdateChecker {
    const val REPO = "lionblaze55/epoch"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"

    /** Checks [source] for versions newer than [current]. */
    fun check(current: String, source: ReleaseSource): UpdateResult {
        val newer = source.releases()
            .filter { compareVersions(it.version, current) > 0 }
            .sortedWith { a, b -> compareVersions(b.version, a.version) }
        return UpdateResult(current, newer)
    }

    /** Compares "1.2.10" with "1.2.9" numerically, part by part; a leading "v" and any "-suffix" are ignored. */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /**
     * The changelog part of a release body. Release pages add install instructions, a checksum and
     * a Ko-fi line after the changelog section; those are left out of the in-app changelog.
     */
    fun changelogPart(body: String): String {
        val lines = body.replace("\r\n", "\n").lines()
        val end = lines.indexOfFirst {
            val t = it.trim()
            t.startsWith("**Install:**") || t.startsWith("**Download:**") || t.startsWith("SHA-256") || t.startsWith("Enjoying Epoch?")
        }
        return (if (end >= 0) lines.take(end) else lines).joinToString("\n").trim()
    }

    /** Parses GitHub's releases list (the JSON array from /repos/{repo}/releases). */
    fun parseReleases(json: String): List<ReleaseInfo> {
        val arr = JSONArray(json)
        val out = ArrayList<ReleaseInfo>()
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue
            val tag = r.optString("tag_name")
            if (tag.isEmpty()) continue
            val assets = r.optJSONArray("assets")
            var apk: String? = null
            if (assets != null) for (j in 0 until assets.length()) {
                val a = assets.optJSONObject(j) ?: continue
                if (a.optString("name") == "epoch.apk") apk = a.optString("browser_download_url").ifEmpty { null }
            }
            out += ReleaseInfo(
                version = tag.removePrefix("v"),
                notes = changelogPart(r.optString("body")),
                pageUrl = r.optString("html_url").ifEmpty { "$RELEASES_PAGE/tag/$tag" },
                apkUrl = apk,
                publishedAt = r.optString("published_at"),
            )
        }
        return out
    }

    /** The real source: GitHub's public API, no account or token. */
    fun github(userAgent: String): ReleaseSource = ReleaseSource {
        val conn = URL("https://api.github.com/repos/$REPO/releases?per_page=20").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", userAgent)
            val code = conn.responseCode
            if (code != 200) throw IOException("GitHub answered $code")
            parseReleases(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
