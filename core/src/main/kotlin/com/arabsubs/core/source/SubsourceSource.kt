package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.*
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * subsource.net v1 API (free key, header X-API-Key). Endpoints per https://subsource.net/api-docs.
 * The JSON field names are read tolerantly because the docs page does not publish the response schema.
 */
class SubsourceSource(private val http: Http, private val keys: KeyProvider) : SubtitleSource {
    override val id = "subsource"
    override val name = "SubSource"
    override val category = SourceCategory.GENERAL
    override val apiKeyName = "subsource_api_key"
    private val api = "https://api.subsource.net/api/v1"

    private fun items(json: String): JSONArray {
        val t = json.trim()
        if (t.startsWith("[")) return JSONArray(t)
        val o = JSONObject(t)
        for (k in listOf("data", "results", "movies", "subtitles", "items")) o.optJSONArray(k)?.let { return it }
        return JSONArray()
    }
    private fun JSONObject.firstString(vararg k: String) = k.firstNotNullOfOrNull { optString(it).takeIf { s -> s.isNotBlank() && s != "null" } }

    override suspend fun search(query: SearchQuery): List<SubtitleResult> {
        val key = keys.get(apiKeyName!!)?.takeIf { it.isNotBlank() } ?: throw MissingApiKeyException(apiKeyName!!)
        val h = mapOf("X-API-Key" to key, "Accept" to "application/json")
        val s = if (query.imdbId != null) "searchType=imdb&imdb=${query.imdbId}" else "searchType=text&q=${URLEncoder.encode(query.title, "UTF-8")}"
        val movies = items(http.getString("$api/movies/search?$s", h))
        val first = movies.optJSONObject(0) ?: return emptyList()
        val movieId = first.get(if (first.has("movieId")) "movieId" else "id").toString()
        val title = first.firstString("title", "name") ?: query.title
        val subs = items(http.getString("$api/subtitles?movieId=$movieId&language=${query.lang.subsourceName}", h))
        return (0 until subs.length()).map { subs.getJSONObject(it) }.mapNotNull {
            val sid = it.opt("subtitleId")?.toString() ?: it.opt("id")?.toString() ?: return@mapNotNull null
            val rel = it.firstString("releaseInfo", "release_info", "release", "name") ?: title
            if (!TitleMatch.episodeOk(rel, query.season, query.episode)) return@mapNotNull null
            SubtitleResult(id, name, category, title, rel, it.firstString("uploader", "author", "user"), "zip/srt", sid)
        }
    }

    override suspend fun download(result: SubtitleResult, query: SearchQuery?): DownloadedSubtitle {
        val key = keys.get(apiKeyName!!)?.takeIf { it.isNotBlank() } ?: throw MissingApiKeyException(apiKeyName!!)
        val raw = http.getBytes("$api/subtitles/${result.downloadRef}/download", mapOf("X-API-Key" to key))
        return SubtitleFiles.unpack(raw, "${result.releaseName}.srt", query?.season, query?.episode, lang = Lang.get(result.language), keepPack = query?.keepPack == true)
    }
}
