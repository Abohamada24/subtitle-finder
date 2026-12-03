package com.arabsubs.core.util

import com.arabsubs.core.model.DownloadedSubtitle
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.tukaani.xz.XZInputStream

/** Unzipping, charset repair and Arabic verification for downloaded subtitle files. */
object SubtitleFiles {
    private val SUB_EXT = setOf("srt", "ass", "ssa", "vtt", "sub")

    /** Pick one subtitle from raw download bytes (zip / gz / xz / plain). */
    fun unpack(raw: ByteArray, nameHint: String, season: Int? = null, episode: Int? = null, lang: com.arabsubs.core.model.Lang = com.arabsubs.core.model.Lang.ARABIC, keepPack: Boolean = false): DownloadedSubtitle {
        packOf(raw, nameHint, keepPack)?.let { return it }
        val files = mutableListOf<Pair<String, ByteArray>>()
        when {
            raw.size > 4 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte() -> {
                ZipInputStream(ByteArrayInputStream(raw)).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (!e.isDirectory && e.name.substringAfterLast('.').lowercase() in SUB_EXT)
                            files += e.name.substringAfterLast('/') to z.readBytes()
                    }
                }
            }
            raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte() ->
                files += nameHint.removeSuffix(".gz") to GZIPInputStream(ByteArrayInputStream(raw)).readBytes()
            raw.size > 6 && raw[0] == 0xFD.toByte() && raw[1] == '7'.code.toByte() ->
                files += nameHint.removeSuffix(".xz") to XZInputStream(ByteArrayInputStream(raw)).readBytes()
            else -> files += nameHint to raw
        }
        require(files.isNotEmpty()) { "No subtitle file inside the download" }
        val pick = if (episode != null) {
            files.firstOrNull { matchesEpisode(it.first, season, episode) }
                ?: if (files.size == 1) files.first() else throw IllegalStateException("This pack does not contain episode $episode")
        } else files.first()
        val text = decode(pick.second, lang)
        return DownloadedSubtitle(pick.first, text.toByteArray(Charsets.UTF_8), text)
    }

    private fun isRar(raw: ByteArray) = raw.size > 7 && raw[0] == 'R'.code.toByte() && raw[1] == 'a'.code.toByte() && raw[2] == 'r'.code.toByte() && raw[3] == '!'.code.toByte()

    /** Subtitle file names inside a zip (empty when not a zip). */
    fun zipEntries(raw: ByteArray): List<String> {
        if (!(raw.size > 4 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte())) return emptyList()
        val out = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(raw)).use { z ->
            while (true) { val e = z.nextEntry ?: break
                if (!e.isDirectory && e.name.substringAfterLast('.').lowercase() in SUB_EXT) out += e.name.substringAfterLast('/') }
        }
        return out
    }

    /** For a multi-episode result: hand back the original archive (a rar cannot be opened here, so it is always kept whole). */
    private fun packOf(raw: ByteArray, nameHint: String, keepPack: Boolean): DownloadedSubtitle? {
        val base = nameHint.substringBeforeLast('.', nameHint).ifBlank { "subtitles" }
        if (isRar(raw)) return DownloadedSubtitle("$base.rar", raw, "RAR pack: save it and extract it on the phone or PC (the app cannot open .rar).", true)
        if (!keepPack) return null
        val names = zipEntries(raw)
        if (names.size < 2) return null
        return DownloadedSubtitle("$base.zip", raw, "Zip pack with ${names.size} subtitle files:\n" + names.joinToString("\n"), true)
    }

    private fun matchesEpisode(name: String, season: Int?, ep: Int): Boolean {
        TitleMatch.seasonEpisode(name)?.let { se -> return se.second == ep && (season == null || se.first == 0 || se.first == season) }
        val n = name.lowercase()
        val e2 = "%02d".format(ep)
        val pats = listOfNotNull(
            season?.let { Regex("s0*$it[ ._-]*e0*$ep(?!\\d)") },
            Regex("(?<![a-z0-9])e0*$ep(?!\\d)"), Regex("[ ._-]0*$ep[ ._\\[-]"), Regex("x$e2"),
        )
        return pats.any { it.containsMatchIn(n) }
    }

    /** UTF-8 (with/without BOM) else UTF-16 BOM else windows-1256 (the usual legacy Arabic encoding). */
    fun decode(b: ByteArray, lang: com.arabsubs.core.model.Lang = com.arabsubs.core.model.Lang.ARABIC): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, Charsets.UTF_16LE).removePrefix("\uFEFF")
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, Charsets.UTF_16BE).removePrefix("\uFEFF")
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
        } catch (e: CharacterCodingException) {
            String(b, Charset.forName(legacyCharset(lang)))
        }
    }

    /** Typical pre-Unicode encoding for subtitles in each language (used only when a file is not valid UTF-8). */
    fun legacyCharset(l: com.arabsubs.core.model.Lang): String = when (l.base) {
        "ar", "fa", "ur", "ps", "sd", "ug" -> "windows-1256"
        "he", "yi" -> "windows-1255"
        "ru", "uk", "be", "bg", "mk", "sr", "kk", "ky", "mn", "tg", "tt" -> "windows-1251"
        "el" -> "windows-1253"
        "tr", "az", "tk", "uz" -> "windows-1254"
        "pl", "cs", "sk", "sl", "hr", "bs", "hu", "ro", "sq" -> "windows-1250"
        "th" -> "windows-874"
        "vi" -> "windows-1258"
        "lv", "lt", "et" -> "windows-1257"
        "ja" -> "Shift_JIS"
        "ko" -> "EUC-KR"
        "zh" -> if (l.code == "zh-TW") "Big5" else "GBK"
        else -> "windows-1252"
    }

    /** Only the spoken text: ASS Dialogue text fields, or SRT/VTT cue text, without headers, styles, timings, numbers or tags. */
    fun dialogueText(text: String): String {
        val tags = Regex("\\{[^}]*\\}|<[^>]+>")
        val ass = Regex("(?m)^Dialogue:[^\\n]*").findAll(text).map { it.value.split(",", limit = 10).getOrElse(9) { "" } }.toList()
        if (ass.isNotEmpty()) return ass.joinToString("\n") { it.replace("\\N", " ").replace(tags, "") }
        val timing = Regex("\\d\\d:\\d\\d:\\d\\d[,.]\\d+\\s*-->")
        if (!timing.containsMatchIn(text)) return text
        return text.lines().filter { l -> l.isNotBlank() && !timing.containsMatchIn(l) && !l.trim().all { it.isDigit() } && !l.startsWith("WEBVTT") }.joinToString("\n") { it.replace(tags, "") }
    }

    /** Share of letters that are Arabic script, measured on the dialogue only. */
    fun arabicRatio(full: String): Double {
        val text = dialogueText(full)
        var letters = 0; var arabic = 0
        for (c in text) if (c.isLetter()) { letters++; if (c.code in 0x0600..0x06FF || c.code in 0x0750..0x077F || c.code in 0xFB50..0xFEFF) arabic++ }
        return if (letters == 0) 0.0 else arabic.toDouble() / letters
    }

    /** Share of letters that are in the script of [lang] (1.0 for languages written in Latin letters: no check possible). */
    fun scriptRatio(full: String, lang: com.arabsubs.core.model.Lang): Double {
        val ranges: List<IntRange> = when (lang.base) {
            "ar", "fa", "ur", "ps", "sd", "ug" -> listOf(0x0600..0x06FF, 0x0750..0x077F, 0xFB50..0xFEFF)
            "he", "yi" -> listOf(0x0590..0x05FF)
            "ru", "uk", "be", "bg", "mk", "sr", "kk", "ky", "mn", "tg", "tt" -> listOf(0x0400..0x04FF)
            "el" -> listOf(0x0370..0x03FF, 0x1F00..0x1FFF)
            "th" -> listOf(0x0E00..0x0E7F)
            "ja" -> listOf(0x3040..0x30FF, 0x4E00..0x9FFF)
            "zh" -> listOf(0x4E00..0x9FFF)
            "ko" -> listOf(0xAC00..0xD7AF, 0x1100..0x11FF)
            "hi", "mr", "ne" -> listOf(0x0900..0x097F)
            "bn" -> listOf(0x0980..0x09FF)
            "ta" -> listOf(0x0B80..0x0BFF)
            "te" -> listOf(0x0C00..0x0C7F)
            "ka" -> listOf(0x10A0..0x10FF)
            "hy" -> listOf(0x0530..0x058F)
            else -> return 1.0
        }
        val text = dialogueText(full)
        var letters = 0; var hit = 0
        for (c in text) if (c.isLetter()) { letters++; if (ranges.any { c.code in it }) hit++ }
        return if (letters == 0) 0.0 else hit.toDouble() / letters
    }

    /** Count of subtitle cues (SRT blocks with a timing line, or ASS Dialogue lines). */
    fun cueCount(text: String): Int =
        Regex("\\d\\d:\\d\\d:\\d\\d[,.]\\d+\\s*-->").findAll(text).count() + Regex("(?m)^Dialogue:").findAll(text).count()
}
