package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.*
import org.json.JSONArray

/** Wyzie Subs aggregator API (https://sub.wyzie.io, free key, listed on fmhy.net). Needs an IMDb id. */
class WyzieSource(private val http: Http, private val keys: KeyProvider) : SubtitleSource {
    override val id = "wyzie"
    override val name = "Wyzie Subs (aggregator)"
    override val category = SourceCategory.GENERAL
    override val apiKeyName = "wyzie_api_key"

    override suspend fun search(query: SearchQuery): List<SubtitleResult> {
        val key = keys.get(apiKeyName!!)?.takeIf { it.isNotBlank() } ?: throw MissingApiKeyException(apiKeyName!!)
        val imdb = query.imdbId ?: return emptyList()
        var u = "https://sub.wyzie.io/search?id=$imdb&language=${query.lang.base}&key=$key"
        if (query.season != null && query.episode != null) u += "&season=${query.season}&episode=${query.episode}"
        val arr = JSONArray(http.getString(u))
        return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
            SubtitleResult(id, name, category, it.optString("media", query.title), it.optString("release", it.optString("display", "")).ifBlank { it.optString("media") },
                it.optString("source").ifBlank { null }, it.optString("format", "srt"), it.getString("url"), language = query.lang.code)
        }
    }

    override suspend fun download(result: SubtitleResult, query: SearchQuery?): DownloadedSubtitle =
        SubtitleFiles.unpack(http.getBytes(result.downloadRef), "${result.mediaTitle}.${result.format ?: "srt"}", lang = Lang.get(result.language), keepPack = query?.keepPack == true)
}
