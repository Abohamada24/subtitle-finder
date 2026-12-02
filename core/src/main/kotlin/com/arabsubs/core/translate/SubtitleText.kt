package com.arabsubs.core.translate

import com.arabsubs.core.embedded.EmbCue
import com.arabsubs.core.embedded.EmbTrack

data class TextCue(val startMs: Long, val endMs: Long, val prefix: String, val text: String, val suffix: String, val assPrefixFields: String? = null)

/** Turns embedded cues into translatable cues (formatting tags kept at the start and end) and writes SRT/ASS back. */
object SubtitleText {
    private val TAGS = Regex("<[^>]+>|\\{[^}]*\\}")

    private fun split(raw: String): Triple<String, String, String> {
        var s = raw.trim()
        val prefix = StringBuilder(); val suffix = StringBuilder()
        while (true) { val m = Regex("^(<[^>]+>|\\{[^}]*\\})").find(s) ?: break; prefix.append(m.value); s = s.substring(m.value.length) }
        while (true) { val m = Regex("(<[^>]+>|\\{[^}]*\\})$").find(s) ?: break; suffix.insert(0, m.value); s = s.substring(0, m.range.first) }
        val plain = s.replace(TAGS, "").replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ").trim()
        return Triple(prefix.toString(), plain, suffix.toString())
    }

    fun fromTrack(t: EmbTrack): List<TextCue> = t.cues.mapNotNull { c ->
        if (t.isAss) {
            // block: ReadOrder,Layer,Style,Name,MarginL,MarginR,MarginV,Effect,Text
            val parts = c.text.split(",", limit = 9)
            if (parts.size < 9) return@mapNotNull null
            val (pre, plain, suf) = split(parts[8])
            if (plain.isBlank()) null else TextCue(c.startMs, c.endMs, pre, plain, suf, parts[1] + "," + parts[2] + "," + parts[3] + "," + parts[4] + "," + parts[5] + "," + parts[6] + "," + parts[7])
        } else {
            val (pre, plain, suf) = split(c.text)
            if (plain.isBlank()) null else TextCue(c.startMs, c.endMs, pre, plain, suf)
        }
    }

    private fun srtTime(ms: Long) = "%02d:%02d:%02d,%03d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
    private fun assTime(ms: Long) = "%d:%02d:%02d.%02d".format(ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000 / 10)

    private fun balanced(t: String): String {
        var r = t
        for (tag in listOf("i", "b", "u")) { val o = Regex("<$tag>", RegexOption.IGNORE_CASE).findAll(t).count(); val c = Regex("</$tag>", RegexOption.IGNORE_CASE).findAll(t).count(); if (o > c) r += "</$tag>" }
        return r
    }
    /** For right-to-left languages (Arabic, Hebrew, Persian, Urdu...): Arabic punctuation where it applies and an RLM at the start of every line so "?" and "-" do not jump to the wrong side in players. */
    fun rtl(text: String): String = text.split("\n").joinToString("\n") { l ->
        val arabicScript = l.any { it.code in 0x0600..0x06FF }
        val hebrew = l.any { it.code in 0x0590..0x05FF }
        if (!arabicScript && !hebrew) l
        else if (arabicScript) "\u200F" + l.replace('?', '\u061F').replace(',', '\u060C').replace(';', '\u061B')
        else "\u200F" + l
    }

    fun toSrt(cues: List<TextCue>, rtl: Boolean = false): String = cues.mapIndexed { i, c ->
        val body = c.prefix.replace(Regex("\\{[^}]*\\}"), "") + (if (rtl) rtl(c.text) else c.text) + c.suffix.replace(Regex("\\{[^}]*\\}"), "")
        "${i + 1}\n${srtTime(c.startMs)} --> ${srtTime(c.endMs)}\n${balanced(body)}\n"
    }.joinToString("\n")

    /** ASS output keeps the original header (styles) and the cue overrides such as {\an8}. */
    fun toAss(header: String?, cues: List<TextCue>, rtl: Boolean = false): String {
        val head = (header ?: "[Script Info]\nScriptType: v4.00+\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text").trimEnd()
        val withEvents = if (head.contains("[Events]")) head else "$head\n\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text"
        val sb = StringBuilder(withEvents).append('\n')
        for (c in cues) {
            val f = (c.assPrefixFields ?: "0,Default,,0,0,0,").split(",")
            val layer = f.getOrElse(0) { "0" }; val rest = f.drop(1).joinToString(",")
            sb.append("Dialogue: $layer,${assTime(c.startMs)},${assTime(c.endMs)},$rest,${c.prefix}${(if (rtl) rtl(c.text) else c.text).replace("\n", "\\N")}${c.suffix}\n")
        }
        return sb.toString()
    }
}
