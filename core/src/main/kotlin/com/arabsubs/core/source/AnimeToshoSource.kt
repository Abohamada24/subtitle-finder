package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.*
import java.net.URLEncoder
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel
import org.jsoup.Jsoup

/**
 * animetosho.net: every processed release has an "All Attachments" archive (/download/<id>/subs/all, a .7z with the
 * subtitle tracks extracted from the video, named trackN.<lang>.ass/srt). We fetch ONLY that small archive, never the
 * torrent or the video, and keep the tracks in the wanted language (ISO tag such as eng, ara, fre). English is common; Arabic is rare.
 */
class AnimeToshoSource(private val http: Http, private val base: String = "https://animetosho.net") : SubtitleSource {
    override val id = "animetosho"
    override val name = "AnimeTosho"
    override val category = SourceCategory.ANIME
    override val enabledByDefault = false
    private fun trackRegex(l: Lang) = Regex("(?i)track\\d+\\.(" + l.iso3.joinToString("|") + ")\\.(ass|ssa|srt|vtt)$")
    private val maxArchive = 40L * 1024 * 1024
    private val cache = object : LinkedHashMap<String, ByteArray>(4, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ByteArray>?) = size > 2 }

    internal fun releases(html: String): List<Pair<String, String>> = Jsoup.parse(html).select("div.home_list_entry").mapNotNull { e ->
        val sub = e.selectFirst("a[href*=/subs/all]") ?: return@mapNotNull null
        val rid = Regex("/download/(\\d+)/subs/all").find(sub.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
        rid to (e.selectFirst("div.link a")?.text() ?: "release $rid")
    }

    internal fun languageEntries(bytes: ByteArray, lang: Lang = Lang.ARABIC): List<String> = SevenZFile(SeekableInMemoryByteChannel(bytes)).use { z ->
        val out = mutableListOf<String>()
        while (true) { val e = z.nextEntry ?: break; if (!e.isDirectory && trackRegex(lang).containsMatchIn(e.name)) out += e.name }
        out
    }

    private suspend fun archive(rid: String): ByteArray? = cache[rid] ?: http.getBytesCapped("$base/download/$rid/subs/all", maxArchive)?.also { cache[rid] = it }

    override suspend fun search(query: SearchQuery): List<SubtitleResult> {
        val q = buildString { append(query.title); if (query.episode != null) append(" ").append("%02d".format(query.episode)) }
        val html = http.getString("$base/search?q=${URLEncoder.encode(q, "UTF-8")}&disp=attachments")
        val out = mutableListOf<SubtitleResult>()
        for ((rid, title) in releases(html).take(6)) {
            val bytes = runCatching { archive(rid) }.getOrNull() ?: continue
            val names = runCatching { languageEntries(bytes, query.lang) }.getOrDefault(emptyList())
            for (n in names) out += SubtitleResult(id, name, category, query.title, title + " | " + n.substringAfterLast('/'), null,
                n.substringAfterLast('.').lowercase(), "$rid|$n", "$base/view/$rid", query.lang.code)
        }
        return out
    }

    override suspend fun download(result: SubtitleResult, query: SearchQuery?): DownloadedSubtitle {
        val rid = result.downloadRef.substringBefore("|"); val entry = result.downloadRef.substringAfter("|")
        val bytes = archive(rid) ?: error("Attachment archive unavailable")
        val data = SevenZFile(SeekableInMemoryByteChannel(bytes)).use { z ->
            var found: ByteArray? = null
            while (found == null) { val e = z.nextEntry ?: break; if (e.name == entry) found = z.getInputStream(e).readBytes() }
            found ?: error("Entry not found in archive")
        }
        return SubtitleFiles.unpack(data, entry.substringAfterLast('/'), lang = Lang.get(result.language), keepPack = query?.keepPack == true)
    }
}
