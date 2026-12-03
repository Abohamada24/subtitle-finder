package com.arabsubs.core.source

import com.arabsubs.core.util.Http
import org.json.JSONObject

/** The newest GitHub release. [number] is the integer in tags like "v11" or "v11.2" (11). */
data class ReleaseInfo(val tag: String, val number: Int, val url: String, val notes: String)

/** Looks up the latest release of the public repo. No key, no account. */
class UpdateChecker(private val http: Http, private val repo: String = REPO) {
    suspend fun latest(): ReleaseInfo? = parse(http.getString("https://api.github.com/repos/$repo/releases/latest", mapOf("Accept" to "application/vnd.github+json")))

    companion object {
        const val REPO = "Abohamada24/subtitle-finder"
        const val RELEASES_PAGE = "https://github.com/$REPO/releases"
        fun parse(json: String): ReleaseInfo? {
            val j = runCatching { JSONObject(json) }.getOrNull() ?: return null
            val tag = j.optString("tag_name").ifBlank { return null }
            val n = Regex("(\\d+)").find(tag)?.value?.toIntOrNull() ?: return null
            return ReleaseInfo(tag, n, j.optString("html_url").ifBlank { "$RELEASES_PAGE/tag/$tag" }, j.optString("body"))
        }
        fun isNewer(release: ReleaseInfo, installed: Int) = release.number > installed
    }
}
