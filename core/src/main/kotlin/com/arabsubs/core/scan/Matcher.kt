package com.arabsubs.core.scan

import com.arabsubs.core.model.SubtitleResult
import com.arabsubs.core.util.TitleMatch

/** Ranks subtitle candidates for one parsed video: right episode first, then release/quality tags. */
object Matcher {
    fun score(v: ParsedVideo, r: SubtitleResult): Int {
        val name = r.releaseName
        var sc = 0
        val se = TitleMatch.seasonEpisode(name)
        if (v.episode != null) {
            if (se != null) {
                val okSeason = v.season == null || se.first == 0 || se.first == v.season
                sc += if (okSeason && se.second == v.episode) 40 else -100
            }
        }
        if (v.title.isNotBlank() && TitleMatch.containsAll(name + " " + r.mediaTitle, v.title)) sc += 10
        val low = name.lowercase()
        v.resolution?.let { if (low.contains(it.lowercase())) sc += 8 }
        v.source?.let { s -> if (sourceTags(s).any { low.contains(it) }) sc += 15 }
        v.codec?.let { if (low.replace(".", "").contains(it.replace("h", "x").lowercase()) || low.contains(it)) sc += 4 }
        v.group?.let { if (low.contains(it.lowercase())) sc += 25 }
        if (r.format == "srt") sc += 1
        return sc
    }

    private fun sourceTags(s: String) = when (s) {
        "bluray" -> listOf("bluray", "blu-ray", "bdrip", "brrip", "bd ")
        "web" -> listOf("web-dl", "webdl", "web.dl", "web ", ".web.", "amzn", "nf.")
        "webrip" -> listOf("webrip", "web-rip", "web.")
        else -> listOf(s)
    }

    fun rank(v: ParsedVideo, list: List<SubtitleResult>): List<SubtitleResult> =
        list.map { it to score(v, it) }.filter { it.second > -50 }.sortedByDescending { it.second }.map { it.first }
}
