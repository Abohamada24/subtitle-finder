package com.arabsubs.core.scan

import com.arabsubs.core.model.*
import com.arabsubs.core.source.SubtitleAggregator

data class ScanHit(val result: SubtitleResult, val file: DownloadedSubtitle)

/** Finds and downloads the best subtitle in the wanted language for one video file name. */
class ScanEngine(private val agg: SubtitleAggregator) {
    fun queryFor(v: ParsedVideo, lang: Lang = Lang.ARABIC): SearchQuery {
        val type = when {
            v.episode == null -> MediaType.MOVIE
            v.season == null -> MediaType.ANIME
            else -> MediaType.SERIES
        }
        return SearchQuery(v.title, type, if (v.episode != null) (v.season ?: 1) else null, v.episode, v.year, lang = lang)
    }

    suspend fun find(video: ParsedVideo, lang: Lang = Lang.ARABIC): ScanHit? {
        val q = queryFor(video, lang)
        val out = agg.search(q)
        for (r in Matcher.rank(video, out.results).take(3)) {
            val f = runCatching { agg.download(r, q) }.getOrNull() ?: continue
            if (f.bytes.isNotEmpty()) return ScanHit(r, f)
        }
        return null
    }
}
