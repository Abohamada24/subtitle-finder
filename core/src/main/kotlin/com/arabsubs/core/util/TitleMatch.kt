package com.arabsubs.core.util

object TitleMatch {
    fun tokens(s: String): List<String> =
        s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(' ').filter { it.isNotEmpty() }

    /** True when every token of [query] appears in [candidate]. */
    fun containsAll(candidate: String, query: String): Boolean {
        val c = tokens(candidate).toSet()
        return tokens(query).all { it in c }
    }

    private val SE = Regex("(?i)s(\\d{1,2})[ ._-]*e(\\d{1,3})")
    private val X = Regex("(?i)(?<!\\d)(\\d{1,2})x(\\d{2,3})(?!\\d)")
    private val EP = Regex("(?i)(?:season[ ._-]*(\\d{1,2})[ ._-]+)?episode[ ._-]*(\\d{1,3})")
    fun seasonEpisode(release: String): Pair<Int, Int>? {
        SE.find(release)?.let { return it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        X.find(release)?.let { return it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        EP.find(release)?.let { return (it.groupValues[1].toIntOrNull() ?: 0) to it.groupValues[2].toInt() }
        return null
    }

    /** Keep a release unless it names a different episode (season packs and unlabeled releases are kept). */
    fun episodeOk(release: String, season: Int?, episode: Int?): Boolean {
        if (episode == null) return true
        val se = seasonEpisode(release) ?: return true
        return (season == null || se.first == 0 || se.first == season) && se.second == episode
    }

    fun ext(name: String): String? = name.substringAfterLast('.', "").lowercase().takeIf { it in setOf("srt", "ass", "ssa", "vtt", "sub") }

    /** True when a release name covers several episodes ("S2 - 09 | S2 - 10", "E01-E10", season packs, batches). */
    fun isMultiEpisode(release: String): Boolean {
        val parts = release.split("|").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 2 && parts.count { Regex("\\d").containsMatchIn(it) } >= 2) return true
        if (Regex("(?i)e0*\\d{1,3}\\s*[-~]\\s*e?0*\\d{1,3}").containsMatchIn(release)) return true
        if (Regex("(?i)(?<![a-z])(batch|complete|season pack|full season|all episodes)(?![a-z])").containsMatchIn(release)) return true
        return false
    }
}
