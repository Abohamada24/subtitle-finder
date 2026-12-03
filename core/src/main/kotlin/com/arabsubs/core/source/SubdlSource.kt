package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.*
import java.net.URLEncoder
import org.json.JSONObject

/** subdl.com official API (free key). */
class SubdlSource(private val http: Http, private val keys: KeyProvider) : SubtitleSource {
    override val id = "subdl"
    override val name = "SubDL"
    override val category = SourceCategory.GENERAL
    override val apiKeyName = "subdl_api_key"

    internal fun parse(json: String, lang: Lang = Lang.ARABIC): List<SubtitleResult> {
        val j = JSONObject(json)
        if (!j.optBoolean("status", true)) error(j.optString("error", "SubDL error"))
        val title = j.optJSONArray("results")?.optJSONObject(0)?.optString("name").orEmpty()
        val arr = j.optJSONArray("subtitles") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { val l = it.optString("language"); l.equals(lang.subdlCode, true) || l.equals(lang.base, true) || it.optString("lang").equals(lang.name, true) }.map {
            SubtitleResult(id, name, category, title.ifBlank { it.optString("name") }, it.optString("release_name", it.optString("name")),
                it.optString("author").ifBlank { null }, "zip/srt", it.getString("url"), "https://subdl.com" + it.optString("subtitlePage", ""), lang.code)
        }
    }

    override suspend fun search(query: SearchQuery): List<SubtitleResult> {
        val key = keys.get(apiKeyName!!)?.takeIf { it.isNotBlank() } ?: throw MissingApiKeyException(apiKeyName!!)
        val sb = StringBuilder("https://api.subdl.com/api/v1/subtitles?api_key=$key&languages=${query.lang.subdlCode}&subs_per_page=30&releases=1")
        if (query.imdbId != null) sb.append("&imdb_id=${query.imdbId}") else sb.append("&film_name=${URLEncoder.encode(query.title, "UTF-8")}")
        if (query.type == MediaType.MOVIE) sb.append("&type=movie") else if (query.type != MediaType.ANY) sb.append("&type=tv")
        query.season?.let { sb.append("&season_number=$it") }
        query.episode?.let { sb.append("&episode_number=$it") }
        query.year?.let { sb.append("&year=$it") }
        return parse(http.getString(sb.toString()), query.lang)
    }

    override suspend fun download(result: SubtitleResult, query: SearchQuery?): DownloadedSubtitle {
        val raw = http.getBytes("https://dl.subdl.com${result.downloadRef}")
        return SubtitleFiles.unpack(raw, "${result.releaseName}.srt", query?.season, query?.episode, lang = Lang.get(result.language), keepPack = query?.keepPack == true)
    }
}
