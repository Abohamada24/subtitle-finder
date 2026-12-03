package com.arabsubs.core.model

import com.arabsubs.core.scan.FilenameParser

/** What can be read from a result's names: season, episode and the subtitle flavour. */
data class ResultInfo(val season: Int?, val episode: Int?, val hearingImpaired: Boolean, val forced: Boolean)

private val SEASON_ONLY = Regex("(?i)(?:\\bs(\\d{1,2})\\b|season[ ._-]*(\\d{1,2})\\b|\\bcomplete[ ._-]*s(\\d{1,2})\\b)")
private val HI = Regex("(?i)(?<![a-z])(sdh|hi|hoh|cc|hearing[ ._-]*impaired|deaf)(?![a-z])")
private val FORCED = Regex("(?i)(?<![a-z])(forced|foreign[ ._-]*parts?)(?![a-z])")

fun SubtitleResult.info(): ResultInfo {
    val text = releaseName.ifBlank { mediaTitle }
    val p = FilenameParser.parse(text)
    var season = p.season; val episode = p.episode
    if (season == null) SEASON_ONLY.find(text)?.let { m -> season = m.groups.drop(1).firstNotNullOfOrNull { it?.value?.toIntOrNull() } }
    return ResultInfo(season, episode, HI.containsMatchIn(text), FORCED.containsMatchIn(text))
}

/** The filters on the results screen. A null value means "any". */
data class ResultFilter(
    val format: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val sourceId: String? = null,
    val language: String? = null,
    val hearingImpaired: Boolean = false,
    val forced: Boolean = false,
) {
    val active: Boolean get() = this != ResultFilter()
    fun matches(r: SubtitleResult): Boolean {
        if (format != null && !format.equals(r.format ?: "?", true)) return false
        if (sourceId != null && r.sourceId != sourceId) return false
        if (language != null && !language.equals(r.language, true)) return false
        if (season == null && episode == null && !hearingImpaired && !forced) return true
        val i = r.info()
        if (season != null && i.season != season) return false
        if (episode != null && i.episode != episode) return false
        if (hearingImpaired && !i.hearingImpaired) return false
        if (forced && !i.forced) return false
        return true
    }
}

/** The values each filter can take for the current results. */
data class FilterOptions(
    val formats: List<String>, val seasons: List<Int>, val episodes: List<Int>,
    val sources: List<Pair<String, String>>, val languages: List<String>,
    val hasHearingImpaired: Boolean, val hasForced: Boolean,
) {
    companion object {
        /** Episodes are listed for the chosen season only, so the menu stays short. */
        fun of(results: List<SubtitleResult>, f: ResultFilter): FilterOptions {
            val infos = results.map { it to it.info() }
            return FilterOptions(
                formats = results.map { (it.format ?: "?").uppercase() }.distinct().sorted(),
                seasons = infos.mapNotNull { it.second.season }.distinct().sorted(),
                episodes = infos.filter { f.season == null || it.second.season == f.season }.mapNotNull { it.second.episode }.distinct().sorted(),
                sources = results.map { it.sourceId to it.sourceName }.distinct().sortedBy { it.second },
                languages = results.map { it.language }.distinct().sorted(),
                hasHearingImpaired = infos.any { it.second.hearingImpaired },
                hasForced = infos.any { it.second.forced },
            )
        }
    }
}
