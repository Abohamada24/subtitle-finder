package com.arabsubs.core.translate

import com.arabsubs.core.model.Lang
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore

/** Result of the accuracy pass: the cues after corrections, and which cue indexes were changed. */
data class VerifyResult(val cues: List<TextCue>, val changed: List<Int>, val failedBatches: Int)

/**
 * Accuracy check for machine-translated subtitles. A second model pass reads the English line, the Arabic translation and the lines around them,
 * and returns the translation corrected where it is wrong (meaning, names, gender, tone, mistranslated idioms), and unchanged where it is fine.
 * [ask] sends a system prompt and a JSON array of strings and returns the model's JSON array of strings.
 */
class Verifier(private val ask: suspend (system: String, lines: List<String>) -> List<String>, private val egyptian: Boolean = false, private val glossary: () -> String = { "" }, private val title: String? = null, private val target: Lang = Lang.ARABIC, private val sourceName: String = "English") {
    fun system(): String {
        val style = Styles.short(target, egyptian)
        return "You review ${target.name} subtitle translations for accuracy${title?.let { " for \"$it\"" } ?: ""}. Input is a JSON array of strings; each item (it may contain line breaks) looks like \"<n>|<original line>|<current ${target.name} translation>\". Consecutive items are consecutive dialogue, so use them as context. " +
            "For each item output the final ${target.name} line: keep the current translation exactly if it is correct and natural; replace it only if it is a mistranslation, drops or adds meaning, has the wrong gender or tone, renders a name inconsistently, or sounds unnatural. Target style: $style. " +
            (glossary().let { if (it.isNotBlank()) "Names and terms must follow this glossary:\\n$it\\n" else "" }) +
            "Keep the same line breaks as the original item. Output ONLY a JSON array of strings with exactly the same number of items, each being the final ${target.name} line only, with no number prefix."
    }

    suspend fun verify(cues: List<TextCue>, original: List<TextCue>, batch: Int = 50, parallel: Int = 2, progress: (Int, Int) -> Unit = { _, _ -> }): VerifyResult = coroutineScope {
        val out = cues.map { it.text }.toMutableList(); val changed = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
        var failed = 0; var done = 0
        val sem = Semaphore(parallel)
        val ranges = cues.indices.chunked(batch)
        ranges.map { r -> async { sem.acquire(); try {
            val items = r.map { i -> "${i + 1}|${original[i].text}|${cues[i].text}" }
            val res = runCatching { ask(system(), items) }.getOrNull()
            if (res != null && res.size == r.size) r.forEachIndexed { k, i ->
                val fixed = res[k].trim().replace(Regex("^\\d+\\|"), "")
                val fixedLines = Resplit.fix(original[i].text, fixed)
                if (fixed.isNotBlank() && fixedLines != cues[i].text.trim()) { synchronized(out) { out[i] = fixedLines }; changed += i }
            } else synchronized(out) { failed++ }
            synchronized(out) { done += r.size; progress(done, cues.size) }
        } finally { sem.release() } } }.awaitAll()
        VerifyResult(cues.mapIndexed { i, c -> c.copy(text = out[i]) }, changed.sorted(), failed)
    }
}

/** Builds a short "Original = Target" glossary of character names, places and recurring terms from the dialogue. */
object Glossary {
    private fun sys(t: Lang) = "From these subtitle lines of one video, list recurring character names, place names, titles and special terms that need one consistent ${t.name} rendering. " +
        "Input is a JSON array of dialogue lines. Output ONLY a JSON array of strings, each item formatted exactly \"Original = ${t.name}\" (${t.name} as commonly written, names transliterated naturally). At most 40 items. Return an empty array if there are none."
    suspend fun build(lines: List<String>, ask: suspend (system: String, lines: List<String>) -> List<String>, maxLines: Int = 400, target: Lang = Lang.ARABIC): String {
        val sample = lines.filter { it.isNotBlank() }.let { l -> if (l.size <= maxLines) l else (0 until maxLines).map { l[it * l.size / maxLines] } }
        return ask(sys(target), sample).map { it.trim() }.filter { it.contains(" = ") }.take(40).joinToString("\n")
    }
}
