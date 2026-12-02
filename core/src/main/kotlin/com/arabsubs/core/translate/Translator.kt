package com.arabsubs.core.translate

import com.arabsubs.core.util.BROWSER_UA
import java.net.URLEncoder
import kotlinx.coroutines.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/** Items may contain line breaks (several lines in one cue); the result has exactly one item per input item. */
fun interface BatchTranslator { suspend fun translate(lines: List<String>, from: String, to: String): List<String> }

/** Free, keyless Google Translate web endpoints. Each text line is sent on its own line and the cue's line breaks are restored afterwards. */
class GoogleFreeTranslator(private val client: OkHttpClient = OkHttpClient()) : BatchTranslator {
    private fun post(url: String, q: String): String {
        val req = Request.Builder().url(url).header("User-Agent", BROWSER_UA).post(FormBody.Builder().add("q", q).build()).build()
        return client.newCall(req).execute().use { r -> if (!r.isSuccessful) error("translate HTTP ${r.code}"); r.body!!.string() }
    }
    private fun fix(parts: List<String>, n: Int) = if (parts.size == n + 1 && parts.last().isEmpty()) parts.dropLast(1) else parts

    override suspend fun translate(lines: List<String>, from: String, to: String): List<String> = withContext(Dispatchers.IO) {
        val sub = lines.map { it.split("\n") }
        val flat = sub.flatten()
        val q = flat.joinToString("\n")
        val enc = { x: String -> URLEncoder.encode(x, "UTF-8") }
        val out = runCatching {
            val txt = post("https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=${enc(from)}&tl=${enc(to)}", q)
            val first = JSONArray(txt).get(0)
            val o = if (first is String) first else (first as JSONArray).optString(0, "")
            fix(o.split("\n"), flat.size)
        }.getOrElse {
            val txt = post("https://translate.googleapis.com/translate_a/single?client=gtx&sl=${enc(from)}&tl=${enc(to)}&dt=t", q)
            val segs = JSONArray(txt).getJSONArray(0)
            val sb = StringBuilder(); for (i in 0 until segs.length()) sb.append(segs.getJSONArray(i).optString(0, ""))
            fix(sb.toString().split("\n"), flat.size)
        }
        if (out.size != flat.size) return@withContext out // caller sees a count mismatch and retries per cue
        var k = 0
        sub.map { parts -> parts.indices.joinToString("\n") { out[k++] } }
    }
}

/** Restores line breaks the translator dropped: a two-speaker cue ("- a" / "- b") stays two lines, a long single line is balanced into two. */
object Resplit {
    private val DASH = Regex("^[-–—]")
    fun fix(orig: String, tr0: String): String {
        val tr = tr0.trim()
        val origLines = orig.split("\n").filter { it.isNotBlank() }
        val trLines = tr.split("\n").filter { it.isNotBlank() }
        if (origLines.size < 2) return trLines.joinToString(" ")
        if (trLines.size == origLines.size) return trLines.joinToString("\n")
        val flat = trLines.joinToString(" ")
        if (origLines.all { DASH.containsMatchIn(it.trim()) }) {
            val parts = flat.split(Regex("\\s+(?=[-–—]\\s)")).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size == origLines.size) return parts.joinToString("\n")
        }
        if (flat.length > 30) {
            val mid = flat.length / 2
            val cut = (0 until flat.length).filter { flat[it] == ' ' }.minByOrNull { Math.abs(it - mid) }
            if (cut != null) return flat.substring(0, cut).trim() + "\n" + flat.substring(cut).trim()
        }
        return flat
    }
}

/** Translates cue texts in batches, several batches at once. A batch that fails or comes back with the wrong number of items is redone cue by cue. */
class CueTranslator(private val engine: BatchTranslator, private val batchChars: Int = 3500, private val parallel: Int = 4, private val maxCues: Int = Int.MAX_VALUE) {
    suspend fun translate(cues: List<TextCue>, from: String = "en", to: String = "ar", progress: (Int, Int) -> Unit = { _, _ -> }): List<TextCue> = coroutineScope {
        val batches = mutableListOf<List<Int>>(); var cur = mutableListOf<Int>(); var n = 0
        cues.forEachIndexed { i, c -> if ((n + c.text.length > batchChars || cur.size >= maxCues) && cur.isNotEmpty()) { batches += cur; cur = mutableListOf(); n = 0 }; cur += i; n += c.text.length + 1 }
        if (cur.isNotEmpty()) batches += cur
        val out = arrayOfNulls<String>(cues.size)
        var done = 0
        val sem = kotlinx.coroutines.sync.Semaphore(parallel)
        batches.map { b -> async { sem.acquire(); try {
            val src = b.map { cues[it].text }
            val res = runCatching { withRetry { engine.translate(src, from, to) } }.getOrNull()
            if (res != null && res.size == src.size) b.forEachIndexed { k, i -> out[i] = res[k] }
            else b.forEach { i -> out[i] = runCatching { withRetry { engine.translate(listOf(cues[i].text), from, to) }.joinToString(" ") }.getOrDefault(cues[i].text) }
            synchronized(out) { done += b.size; progress(done, cues.size) }
        } finally { sem.release() } } }.awaitAll()
        cues.mapIndexed { i, c -> c.copy(text = Resplit.fix(c.text, out[i] ?: c.text)) }
    }
    private suspend fun <T> withRetry(f: suspend () -> T): T { var last: Throwable? = null; repeat(3) { try { return f() } catch (e: CancellationException) { throw e } catch (e: Exception) { last = e; delay(600L * (it + 1)) } }; throw last!! }
}
