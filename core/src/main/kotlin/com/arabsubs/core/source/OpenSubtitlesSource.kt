package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.*
import java.net.URLEncoder
import org.json.JSONObject

/** OpenSubtitles.com REST API. Needs a free API key; downloads beyond the anonymous quota need username + password. */
@Volatile private var tokenCache: Pair<String, Long>? = null
class OpenSubtitlesSource(private val http: Http, private val keys: KeyProvider) : SubtitleSource {
    override val id = "opensubtitles"
    override val name = "OpenSubtitles"
    override val category = SourceCategory.GENERAL
    override val apiKeyName = "opensubtitles_api_key"
    private val api = "https://api.opensubtitles.com/api/v1"
    private fun headers(key: String) = mapOf("Api-Key" to key, "User-Agent" to "SubtitleFinder v2.0", "Accept" to "application/json")

    internal fun parse(json: String, lang: Lang = Lang.ARABIC): List<SubtitleResult> {
        val data = JSONObject(json).optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val a = data.getJSONObject(i).getJSONObject("attributes")
            if (!a.optString("language").equals(lang.openSubtitlesCode, true) && !a.optString("language").equals(lang.base, true)) return@mapNotNull null
            val f = a.optJSONArray("files")?.optJSONObject(0) ?: return@mapNotNull null
            val fd = a.optJSONObject("feature_details")
            val title = fd?.optString("title").orEmpty().ifBlank { fd?.optString("movie_name").orEmpty() }
            SubtitleResult(id, name, category, title, a.optString("release", f.optString("file_name")),
                a.optJSONObject("uploader")?.optString("name")?.ifBlank { null }, "srt", f.get("file_id").toString(), a.optString("url").ifBlank { null }, lang.code)
        }
    }

    override suspend fun search(query: SearchQuery): List<SubtitleResult> {
        val key = keys.get(apiKeyName!!)?.takeIf { it.isNotBlank() } ?: throw MissingApiKeyException(apiKeyName!!)
        val sb = StringBuilder("$api/subtitles?languages=${query.lang.openSubtitlesCode}&order_by=download_count")
        if (query.imdbId != null) sb.append("&imdb_id=${query.imdbId!!.removePrefix("tt")}") else sb.append("&query=${URLEncoder.encode(query.title.lowercase(), "UTF-8")}")
        query.season?.let { sb.append("&season_number=$it") }
        query.episode?.let { sb.append("&episode_number=$it") }
        return parse(http.getString(sb.toString(), headers(key)), query.lang)
    }

    override suspend fun download(result: SubtitleResult, query: SearchQuery?): DownloadedSubtitle {
        val key = keys.get(apiKeyName!!)?.takeIf { it.isNotBlank() } ?: throw MissingApiKeyException(apiKeyName!!)
        val h = headers(key).toMutableMap()
        val user = keys.get("opensubtitles_user"); val pass = keys.get("opensubtitles_pass")
        if (!user.isNullOrBlank() && !pass.isNullOrBlank()) loginToken(user, pass, h)?.let { h["Authorization"] = "Bearer $it" }
        val link = try {
            JSONObject(http.postJson("$api/download", JSONObject(mapOf("file_id" to result.downloadRef.toLong())).toString(), h)).getString("link")
        } catch (e: com.arabsubs.core.util.HttpException) {
            if (e.code == 401) tokenCache = null
            if (e.code == 406 || e.code == 429) error("OpenSubtitles daily download limit reached. Log in with your OpenSubtitles account in Sources for a bigger limit, or try again tomorrow.")
            throw e
        }
        return SubtitleFiles.unpack(http.getBytes(link), "${result.releaseName}.srt", lang = Lang.get(result.language), keepPack = query?.keepPack == true)
    }

    /** One login per ~20 hours instead of one per download (tokens last 24 h). */
    private suspend fun loginToken(user: String, pass: String, h: Map<String, String>): String? {
        tokenCache?.let { (t, exp) -> if (exp > System.currentTimeMillis()) return t }
        val tok = JSONObject(http.postJson("$api/login", JSONObject(mapOf("username" to user, "password" to pass)).toString(), h)).optString("token")
        if (tok.isBlank()) return null
        tokenCache = tok to System.currentTimeMillis() + 20L * 3600_000
        return tok
    }
}
