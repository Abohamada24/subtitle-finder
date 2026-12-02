package com.arabsubs.core.util

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

/** Removes API keys and tokens from anything that may be shown to the user or stored in a report. */
object Redact {
    private val QUERY = Regex("([?&][^=&\\s]{1,40}=)[^&\\s\"']*")
    private val GOOGLE_KEY = Regex("AIza[0-9A-Za-z_-]{20,}")
    private val LONG_TOKEN = Regex("(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{32,}(?![A-Za-z0-9_-])")
    fun url(u: String): String = u.substringBefore('?')
    fun text(t: String?): String? = t?.let { QUERY.replace(it) { m -> m.groupValues[1] + "***" }.let { x -> GOOGLE_KEY.replace(x, "***") }.let { x -> LONG_TOKEN.replace(x, "***") } }
}

class HttpException(val code: Int, rawUrl: String) : IOException("HTTP $code for ${Redact.url(rawUrl)}") { val url: String = Redact.url(rawUrl) }

class Http(val client: OkHttpClient = defaultClient()) {
    suspend fun getString(url: String, headers: Map<String, String> = emptyMap()): String =
        String(getBytes(url, headers), Charsets.UTF_8)

    suspend fun getBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray =
        execute(Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build())

    suspend fun postJson(url: String, json: String, headers: Map<String, String> = emptyMap()): String =
        String(execute(Request.Builder().url(url)
            .post(json.toRequestBody("application/json".toMediaType()))
            .apply { headers.forEach { (k, v) -> header(k, v) } }.build()), Charsets.UTF_8)

    /** Like getBytes but gives up (returns null) when the body is bigger than [maxBytes]. */
    suspend fun getBytesCapped(url: String, maxBytes: Long): ByteArray? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", BROWSER_UA).header("Referer", url.substringBefore("/download")).build()
        client.newCall(req).execute().use { r ->
            if (r.code == 404) return@use null
            if (!r.isSuccessful) throw HttpException(r.code, url)
            val len = r.body?.contentLength() ?: -1
            if (len > maxBytes) return@use null
            val src = r.body!!.source(); val buf = okio.Buffer()
            while (src.read(buf, 65536) != -1L) if (buf.size > maxBytes) return@use null
            buf.readByteArray()
        }
    }

    private suspend fun execute(req: Request): ByteArray = withContext(Dispatchers.IO) {
        val b = if (req.header("User-Agent") == null) req.newBuilder().header("User-Agent", BROWSER_UA).build() else req
        client.newCall(b).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, req.url.toString())
            r.body?.bytes() ?: ByteArray(0)
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true).build()
    }
}
