package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.*
import java.util.Base64
import org.jsoup.Jsoup

/** yts-subs.com (the YIFY subtitle site). Movies only; looked up by IMDb id. No key. */
class YtsSubsSource(private val http: Http, private val base: String = "https://yts-subs.com") : SubtitleSource {
    override val id = "yts"
    override val name = "YIFY Subtitles (YTS)"
    override val category = SourceCategory.GENERAL

    internal fun parse(html: String, mediaTitle: String, lang: Lang = Lang.ARABIC): List<SubtitleResult> =
        Jsoup.parse(html).select("tbody tr").mapNotNull { tr ->
            if (tr.selectFirst(".sub-lang")?.text().orEmpty().trim().lowercase() !in lang.siteNames) return@mapNotNull null
            val a = tr.select("td a").firstOrNull { it.attr("href").startsWith("/subtitles/") } ?: return@mapNotNull null
            val rel = a.text().removePrefix("subtitle").trim()
            SubtitleResult(id, name, category, mediaTitle, rel, tr.selectFirst(".uploader-cell")?.text()?.trim(), "srt",
                a.attr("href"), base + a.attr("href"), lang.code)
        }

    override suspend fun search(query: SearchQuery): List<SubtitleResult> {
        if (query.type == MediaType.SERIES || query.type == MediaType.ANIME && query.episode != null) return emptyList()
        val imdb = query.imdbId ?: return emptyList()
        val html = try { http.getString("$base/movie-imdb/$imdb") } catch (e: HttpException) { if (e.code == 404) return emptyList() else throw e }
        val title = query.title
        return parse(html, title, query.lang)
    }

    override suspend fun download(result: SubtitleResult, query: SearchQuery?): DownloadedSubtitle {
        val page = http.getString("$base${result.downloadRef}")
        val enc = Jsoup.parse(page).selectFirst("#btn-download-subtitle")?.attr("data-link")
            ?: error("Download link not found on YTS page")
        val url = String(Base64.getDecoder().decode(enc))
        val raw = http.getBytes(url, mapOf("Referer" to base))
        return SubtitleFiles.unpack(raw, "${result.releaseName}.srt", lang = Lang.get(result.language), keepPack = query?.keepPack == true)
    }
}
