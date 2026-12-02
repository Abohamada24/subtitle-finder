package com.arabsubs.core.scan

data class ParsedVideo(
    val title: String, val year: Int?, val season: Int?, val episode: Int?,
    val resolution: String?, val source: String?, val codec: String?, val group: String?,
) { val isSeries get() = episode != null }

/** Small guessit-like parser for video file names (movies, series, fansub anime). */
object FilenameParser {
    private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "mov", "wmv", "m4v", "ts", "webm", "flv", "mpg", "mpeg")
    fun isVideo(name: String) = name.substringAfterLast('.', "").lowercase() in VIDEO_EXT

    private val RES = Regex("(?i)\\b(480p|576p|720p|1080p|1080i|2160p|4k)\\b")
    private val SRC = Regex("(?i)\\b(web[ -]?dl|webrip|web|blu[ -]?ray|bdrip|brrip|bd|hdtv|dvdrip|hdrip|remux|amzn|nf)\\b")
    private val CODEC = Regex("(?i)\\b(x264|x265|h[ .]?264|h[ .]?265|hevc|av1|xvid|10bit)\\b")
    private val SE = Regex("(?i)\\bs(\\d{1,2})[ ._-]*e(\\d{1,3})(?:[ ._-]*e?\\d{1,3})?\\b")
    private val X = Regex("(?i)(?<![\\d])(\\d{1,2})x(\\d{2,3})(?![\\dpi])")
    private val ANIME_EP = Regex("(?i)(?:\\s-\\s|\\s#|\\se|\\sep)(\\d{1,3})(?:v\\d)?(?=\\s|$|\\[|\\()")
    private val YEAR = Regex("[\\[(. ]((?:19|20)\\d{2})(?=[\\])\\. ]|$)")
    private val NOISE = Regex("(?i)\\b(multi|dual[ -]audio|proper|repack|extended|unrated|internal|remastered|aac\\d?|ac3|dts|ddp?\\d?|flac|opus|atmos|hdr10?|sdr|10bit|8bit)\\b")

    fun parse(fileName: String): ParsedVideo {
        var s = fileName.substringBeforeLast('.', fileName).let { if (isVideo(fileName)) it else fileName }
        var group: String? = null
        Regex("^\\s*\\[([^\\]]+)\\]").find(s)?.let { group = it.groupValues[1]; s = s.removeRange(it.range) }
        val hasSpaces = s.trim().contains(' ')
        if (!hasSpaces) s = s.replace('.', ' ').replace('_', ' ')
        else s = s.replace('_', ' ')
        // release group suffix "-GROUP"
        if (group == null) Regex("-([A-Za-z0-9]{2,12})\\s*$").find(s)?.let { m ->
            if (!RES.containsMatchIn(m.groupValues[1])) { group = m.groupValues[1]; s = s.removeRange(m.range) }
        }
        val res = RES.find(s)?.value?.lowercase()
        val src = SRC.find(s)?.value?.lowercase()?.replace(Regex("[ -]"), "")?.let { normSource(it) }
        val codec = CODEC.find(s)?.value?.lowercase()?.replace(" ", "")?.replace(".", "")
        var season: Int? = null; var episode: Int? = null
        var cut = s.length
        SE.find(s)?.let { season = it.groupValues[1].toInt(); episode = it.groupValues[2].toInt(); cut = minOf(cut, it.range.first) }
            ?: X.find(s)?.let { season = it.groupValues[1].toInt(); episode = it.groupValues[2].toInt(); cut = minOf(cut, it.range.first) }
            ?: ANIME_EP.find(s)?.let { episode = it.groupValues[1].toInt(); cut = minOf(cut, it.range.first) }
        val yearM = YEAR.find(s)
        val year = yearM?.groupValues?.get(1)?.toInt()
        if (yearM != null && yearM.range.first > 0) cut = minOf(cut, yearM.range.first)
        for (r in listOf(RES, SRC, CODEC, NOISE)) r.find(s)?.let { if (it.range.first > 0) cut = minOf(cut, it.range.first) }
        s.indexOf('[', 1).takeIf { it > 0 }?.let { cut = minOf(cut, it) }
        s.indexOf('(', 1).takeIf { it > 0 }?.let { cut = minOf(cut, it) }
        val title = s.substring(0, cut).replace(Regex("[\\[\\](){}]"), " ").replace(Regex("\\s*-\\s*$"), "").replace(Regex("\\s+"), " ").trim()
        return ParsedVideo(title, year, season, episode, res, src, codec, group)
    }

    private fun normSource(x: String) = when {
        x.startsWith("web") -> if (x == "webrip") "webrip" else "web"
        x.contains("bluray") || x == "bd" || x == "bdrip" || x == "brrip" || x == "remux" -> "bluray"
        else -> x
    }
}
