package com.arabsubs.core.translate

import com.arabsubs.core.model.Lang
import com.arabsubs.core.util.BROWSER_UA
import com.arabsubs.core.util.Redact
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** The engine (or model) should be skipped for [retryAfterMs]: quota used up, key rejected, model retired. Never thrown for one bad reply. */
class EngineUnavailable(msg: String, val retryAfterMs: Long = 60_000L) : Exception(msg)

/** A single request failed (bad JSON, safety block, timeout, 5xx). The engine itself is fine, so it is retried on the next request. */
class EngineRequestFailed(msg: String) : Exception(msg)

/**
 * Gemini through Google's free API (Google AI Studio key). Sends subtitle lines in one request and asks for a JSON array of the same length back,
 * so cues stay aligned. [models] are tried in order; "-latest" aliases keep working when Google retires model names.
 */
class GeminiTranslator(
    private val apiKey: String,
    private val egyptian: Boolean = false,
    /** Language to translate into. [egyptian] only applies when this is Arabic. */
    private val target: Lang = Lang.ARABIC,
    private val models: List<String> = listOf("gemini-flash-lite-latest", "gemini-flash-latest"),
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(90)).build(),
    private val baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
    private val title: String? = null,
) : BatchTranslator {
    private val dead = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun isDead(m: String) = (dead[m] ?: 0L) > System.currentTimeMillis()
    @Volatile var lastModelUsed: String? = null
    /** Optional "English = Arabic" lines for names/terms; keeps them consistent across the whole video. */
    @Volatile var glossary: String = ""

    fun prompt(): String {
        val style = Styles.describe(target, egyptian)
        return "You are a professional subtitle translator. Translate each subtitle line into ${target.name}. $style " +
            "Lines are consecutive dialogue from one video${title?.let { " (\"$it\")" } ?: ""}, so use the surrounding lines for context, gender, tone and who is speaking. " +
            "The text is fiction dialogue and may contain violence, crime or adult language: translate it faithfully, never refuse and never omit anything. " +
            "Keep names of people and places as they are commonly written in ${target.name}. Keep each line short. Do not merge, split, add, skip or reorder items. " +
            "If an item has several lines (line breaks, for example two speakers each starting with a dash), keep the same number of lines in the output item, separated by a line break. Do not add notes. " +
            (if (glossary.isNotBlank()) "Use exactly these renderings for names and terms:\n$glossary\n" else "") + "Input is a JSON array of strings. Output ONLY a JSON array of strings with exactly the same number of items, item i being the translation of input item i."
    }

    override suspend fun translate(lines: List<String>, from: String, to: String): List<String> = ask(prompt(), lines).also { }

    /** JSON-string-array call with a custom system prompt (also used by the glossary builder and the verifier). */
    suspend fun ask(system: String, lines: List<String>): List<String> = withContext(Dispatchers.IO) {
        var unavailable: EngineUnavailable? = null; var failed: Exception? = null
        for (m in models) {
            if (isDead(m)) continue
            try { return@withContext call(m, lines, system).also { lastModelUsed = m } }
            catch (e: EngineUnavailable) { dead[m] = System.currentTimeMillis() + e.retryAfterMs; unavailable = e }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = e }
        }
        // Only report "unavailable" when no model could even be tried; one bad reply must not switch the engine off.
        throw failed?.let { EngineRequestFailed(Redact.text(it.message) ?: it.javaClass.simpleName) } ?: unavailable ?: EngineUnavailable("no Gemini model available")
    }

    private val safety = JSONArray(listOf("HARM_CATEGORY_HARASSMENT", "HARM_CATEGORY_HATE_SPEECH", "HARM_CATEGORY_SEXUALLY_EXPLICIT", "HARM_CATEGORY_DANGEROUS_CONTENT", "HARM_CATEGORY_CIVIC_INTEGRITY")
        .map { JSONObject().put("category", it).put("threshold", "BLOCK_NONE") })

    private fun call(model: String, lines: List<String>, system: String): List<String> {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", JSONArray(lines).toString())))))
            .put("safetySettings", safety)
            .put("generationConfig", JSONObject().put("temperature", 0.3).put("responseMimeType", "application/json")
                .put("responseSchema", JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING"))))
        val req = Request.Builder().url("$baseUrl/models/$model:generateContent").header("x-goog-api-key", apiKey).header("User-Agent", BROWSER_UA)
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(req).execute().use { r ->
            val txt = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val msg = Redact.text(runCatching { JSONObject(txt).getJSONObject("error").getString("message") }.getOrDefault("HTTP ${r.code}"))!!.take(140)
                when (r.code) {
                    429 -> throw EngineUnavailable("Gemini quota/rate limit: $msg", if (txt.contains("PerDay", true) || msg.contains("per day", true)) 30 * 60_000L else 60_000L)
                    401, 403 -> throw EngineUnavailable("Gemini key rejected (${r.code}): $msg", 10 * 60_000L)
                    404 -> throw EngineUnavailable("Gemini model unavailable: $msg", 10 * 60_000L)
                    else -> throw EngineRequestFailed("Gemini ${r.code}: $msg") // 400 and 5xx: this request only
                }
            }
            val root = JSONObject(txt)
            root.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotBlank() }?.let { throw EngineRequestFailed("Gemini blocked the request ($it)") }
            val cand = root.optJSONArray("candidates")?.optJSONObject(0) ?: throw EngineRequestFailed("Gemini returned no answer")
            val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: throw EngineRequestFailed("Gemini returned no text (${cand.optString("finishReason")})")
            val sb = StringBuilder(); for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text", ""))
            val arr = try { JSONArray(sb.toString().trim().removePrefix("```json").removeSuffix("```").trim()) } catch (e: Exception) { throw EngineRequestFailed("Gemini returned invalid JSON") }
            return (0 until arr.length()).map { arr.optString(it, "") }
        }
    }
}

/** Tries engines in order. EngineUnavailable (quota, bad key) skips an engine for its retry time; a failed single request is retried once, then falls to the next engine for that batch only. */
class FallbackTranslator(private val engines: List<BatchTranslator>, private val onFallback: (String) -> Unit = {}) : BatchTranslator {
    private val dead = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    @Volatile var usedFallback = false
    override suspend fun translate(lines: List<String>, from: String, to: String): List<String> {
        var last: Exception? = null
        engines.forEachIndexed { i, e ->
            if ((dead[i] ?: 0L) > System.currentTimeMillis()) return@forEachIndexed
            var attempt = 0
            while (attempt < 2) {
                attempt++
                try {
                    val r = e.translate(lines, from, to)
                    if (r.size == lines.size && r.none { it.isBlank() }) { if (i > 0) usedFallback = true; return r }
                    last = IllegalStateException("engine $i returned ${r.size} lines for ${lines.size}"); break
                } catch (ex: EngineUnavailable) { dead[i] = System.currentTimeMillis() + ex.retryAfterMs; last = ex; onFallback(ex.message ?: "unavailable"); break }
                catch (ex: CancellationException) { throw ex }
                catch (ex: Exception) { last = ex; if (attempt < 2) delay(800) else onFallback(ex.message ?: "error") }
            }
        }
        throw last ?: IllegalStateException("no translation engine")
    }
}

/** Target-language style hints shared by the translator and the verifier. */
object Styles {
    fun describe(t: Lang, egyptian: Boolean): String = when {
        t.code == "ar" && egyptian -> "Write in natural Egyptian colloquial Arabic (Masri), the way Egyptians actually talk in films and series. Keep it short and easy to read on screen. Use Arabic script only."
        t.code == "ar" -> "Write in natural, simple, easy Arabic that a general Arab audience speaks and understands (light Modern Standard, no stiff or bookish wording). Use Arabic script only."
        else -> "Write in natural, simple, easy ${t.name} that people actually speak in films and series, with no stiff or bookish wording. Keep it short and easy to read on screen. Use the normal ${t.name} writing system."
    }
    fun short(t: Lang, egyptian: Boolean): String = if (t.code == "ar") (if (egyptian) "Egyptian colloquial Arabic (Masri)" else "natural, simple Arabic") else "natural, simple ${t.name}"
}
