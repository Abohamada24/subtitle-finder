package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.*
import java.net.URLEncoder
import org.jsoup.Jsoup

/** subf2m.co: the community mirror that took over Subscene's catalog. Scraped with Jsoup, no key. */
class Subf2mSource(private val http: Http, private val base: String = "https://subf2m.co") : SubtitleSource {
    override val id = "subf2m"
    override val name = "Subf2m (Subscene)"
    override val category = SourceCategory.GENERAL

    data class Title(val name: String, val href: String)

    internal fun parseSearch(html: String): List<Title> =
        Jsoup.parse(html).select(".search-result li .title a").map { Title(it.text().trim(), it.attr("href")) }

    internal fun parseLanguageList(html: String, mediaTitle: String, pageBase: String, langNames: Lang = Lang.ARABIC): List<SubtitleResult> =
        Jsoup.parse(html).select("ul.sublist li.item").mapNotNull { li ->
            val href = li.selectFirst("a.download")?.attr("href") ?: return@mapNotNull null
            val lang = li.selectFirst(".language")?.text()?.trim().orEmpty()
            if (lang.lowercase() !in langNames.siteNames) return@mapNotNull null
            val releases = li.select(".scrolllist li").map { it.text().trim() }
            val rel = releases.joinToString(" | ")
            SubtitleResult(id, name, category, mediaTitle, rel, li.selectFirst(".comment-col b a")?.text()?.trim(),
                "srt", href, pageBase + href, langNames.code)
        }

    override suspend fun search(query: SearchQuery): List<SubtitleResult> {
        val html = http.getString("$base/subtitles/searchbytitle?query=${URLEncoder.encode(query.title, "UTF-8")}")
        val titles = parseSearch(html).filter { TitleMatch.containsAll(it.name, query.title) }
            .filter { t -> query.season == null || seasonName(t.name)?.let { it == query.season } ?: true }
            .sortedBy { t -> if (TitleMatch.tokens(baseName(t.name)) == TitleMatch.tokens(query.title)) 0 else 1 }
            .take(if (query.imdbId != null) 8 else 5)
        // The search list is short; seasons often are not in it, so also try the predictable season slug.
        val guessed = if (query.season != null && query.type != MediaType.MOVIE && query.season!! in 1..ORD.size)
            listOf(Title(query.title, "/subtitles/${TitleMatch.tokens(query.title).joinToString("-")}-${ORD[query.season!! - 1]}-season"))
                .filter { g -> titles.none { it.href == g.href } } else emptyList()
        val out = mutableListOf<SubtitleResult>()
        for (t in guessed + titles) {
            val page = try { http.getString("$base${t.href}/${query.lang.subf2mPath}") } catch (e: HttpException) { if (e.code == 404) continue else throw e }
            val pageImdb = Jsoup.parse(page).selectFirst("a.imdb")?.attr("href")?.substringAfter("/title/")?.trimEnd('/')
            // With a resolved IMDb id, only accept the page that is really that title (no look-alike titles).
            if (query.imdbId != null && pageImdb != null && pageImdb != query.imdbId) continue
            out += parseLanguageList(page, t.name, base, query.lang).filter { TitleMatch.episodeOk(it.releaseName, query.season, query.episode) }
        }
        return out
    }

    private fun baseName(n: String) = n.replace(Regex("\\(\\d{4}\\)"), "").replace(Regex("(?i)\\s*-\\s*\\w+ season.*|\\s*-\\s*season \\d+.*"), "")
    private val ORD = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")
    private fun seasonName(n: String): Int? {
        val l = n.lowercase()
        ORD.forEachIndexed { i, w -> if (Regex("\\b$w season\\b").containsMatchIn(l)) return i + 1 }
        return Regex("season (\\d+)").find(l)?.groupValues?.get(1)?.toInt()
    }

    override suspend fun download(result: SubtitleResult, query: SearchQuery?): DownloadedSubtitle {
        val raw = http.getBytes("$base${result.downloadRef}/download", mapOf("Referer" to "$base${result.downloadRef}"))
        return SubtitleFiles.unpack(raw, "${result.mediaTitle}.srt", query?.season, query?.episode, lang = Lang.get(result.language), keepPack = query?.keepPack == true)
    }
}
