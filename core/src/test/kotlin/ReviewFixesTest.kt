import com.arabsubs.core.model.*
import com.arabsubs.core.scan.Sidecar
import com.arabsubs.core.source.*
import com.arabsubs.core.translate.*
import com.arabsubs.core.util.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class ReviewFixesTest {
    @Test fun arabicRatioIgnoresAssHeadersAndStyles() {
        val ass = "[Script Info]\nTitle: Some English Title\n[V4+ Styles]\nStyle: Default,Arial,20,&H00FFFFFF\n[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,{\\an8}مرحبا بك يا صديقي\\Nكيف حالك اليوم\n"
        assertTrue(SubtitleFiles.arabicRatio(ass) > 0.95, "ratio ${SubtitleFiles.arabicRatio(ass)}")
        val srt = "1\n00:00:01,000 --> 00:00:02,000\n<i>أهلا وسهلا</i>\n"
        assertTrue(SubtitleFiles.arabicRatio(srt) > 0.95)
    }
    @Test fun sidecarDoesNotMatchLongerEpisodeNumber() {
        assertFalse(Sidecar.isFor("Show.S01E1.mkv", "Show.S01E10.srt"))
        assertTrue(Sidecar.isFor("Show.S01E1.mkv", "Show.S01E1.ar.srt"))
        assertTrue(Sidecar.isFor("Show.S01E1.mkv", "show.s01e1.srt"))
    }
    @Test fun httpExceptionNeverShowsKeys() {
        val e = HttpException(403, "https://api.subdl.com/api/v1/subtitles?api_key=SECRETKEY123456&film_name=x")
        assertFalse(e.message!!.contains("SECRETKEY")); assertFalse(e.url.contains("SECRETKEY"))
        assertFalse(Redact.text("GET https://x.y/z?key=abcdef&a=b failed AIzaSyA1234567890123456789012345")!!.contains("abcdef"))
        assertFalse(Redact.text("AIzaSyA1234567890123456789012345 bad")!!.contains("AIza"))
    }
    private fun zip(vararg f: Pair<String, String>): ByteArray { val b = ByteArrayOutputStream(); ZipOutputStream(b).use { z -> f.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }; return b.toByteArray() }
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nhello\n"
    @Test fun unpackPicksRequestedEpisodeAndRefusesWrongPack() {
        val pack = zip("Show.S01E01.srt" to srt, "Show.S01E02.srt" to srt, "Show.S01E03.srt" to srt)
        assertEquals("Show.S01E02.srt", SubtitleFiles.unpack(pack, "x.srt", 1, 2).fileName)
        assertFailsWith<IllegalStateException> { SubtitleFiles.unpack(pack, "x.srt", 1, 9) }
        assertEquals("Show.S01E01.srt", SubtitleFiles.unpack(zip("Show.S01E01.srt" to srt), "x.srt", 1, 7).fileName) // single file: nothing else to pick
    }
    @Test fun unpackDecodesUtf16() {
        val b = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "1\n00:00:01,000 --> 00:00:02,000\nمرحبا\n".toByteArray(Charsets.UTF_16LE)
        assertTrue(SubtitleFiles.unpack(b, "a.srt").text.contains("مرحبا"))
    }
    @Test fun resplitKeepsTwoSpeakers() {
        assertEquals("- مرحبا\n- أهلا", Resplit.fix("- Hi\n- Hello", "- مرحبا - أهلا"))
        assertEquals("a\nb", Resplit.fix("x\ny", "a\nb"))
        assertEquals("single line", Resplit.fix("one", "single\nline".replace("\n", " ")))
    }
    @Test fun multilineCuesSurviveTheGoogleStyleFlatTranslator() = runBlocking {
        val cues = listOf(TextCue(0, 1000, "", "- Hi\n- Hello", ""), TextCue(2000, 3000, "", "Bye", ""))
        val eng = BatchTranslator { l, _, _ -> l.map { s -> s.split("\n").joinToString("\n") { "ar($it)" } } }
        val out = CueTranslator(eng).translate(cues)
        assertEquals("ar(- Hi)\nar(- Hello)", out[0].text)
    }
    @Test fun rtlPunctuation() {
        val t = SubtitleText.rtl("كيف حالك?")
        assertTrue(t.startsWith("\u200F") && t.endsWith("\u061F"))
        assertEquals("hello?", SubtitleText.rtl("hello?"))
    }

    // ---- Gemini against a mock server ----
    private fun gem(server: MockWebServer) = GeminiTranslator("KEY", models = listOf("m1", "m2"), baseUrl = server.url("/v1beta").toString().trimEnd('/'))
    private fun ok(vararg t: String): MockResponse {
        val part = org.json.JSONObject().put("text", org.json.JSONArray(t.toList()).toString())
        val root = org.json.JSONObject().put("candidates", org.json.JSONArray().put(org.json.JSONObject().put("content", org.json.JSONObject().put("parts", org.json.JSONArray().put(part)))))
        return MockResponse().setBody(root.toString())
    }
    @Test fun geminiSendsSafetySettingsAndKeyInHeaderOnly() = runBlocking {
        MockWebServer().use { s ->
            s.enqueue(ok("أ", "ب")); s.start()
            assertEquals(listOf("أ", "ب"), gem(s).translate(listOf("a", "b"), "en", "ar"))
            val r = s.takeRequest()
            assertEquals("KEY", r.getHeader("x-goog-api-key")); assertFalse(r.path!!.contains("KEY"))
            assertTrue(r.body.readUtf8().contains("BLOCK_NONE"))
        }
    }
    @Test fun geminiBadJsonOrSafetyBlockDoesNotDisableTheEngine() = runBlocking {
        MockWebServer().use { s ->
            s.start()
            val g = gem(s)
            s.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"not json"}]}}]}""")); s.enqueue(MockResponse().setBody("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
            val e = assertFailsWith<Exception> { g.translate(listOf("a"), "en", "ar") }
            assertFalse(e is EngineUnavailable, "bad reply must not mark engine unavailable: $e")
            s.enqueue(ok("x")) // next request works at once, model m1 not disabled
            assertEquals(listOf("x"), g.translate(listOf("a"), "en", "ar"))
            val reqs = (1..3).map { s.takeRequest().path }
            assertEquals("/v1beta/models/m1:generateContent", reqs.last())
        }
    }
    @Test fun gemini400IsPerRequestAnd429DisablesOnlyBriefly() = runBlocking {
        MockWebServer().use { s ->
            s.start(); val g = gem(s)
            s.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"bad schema"}}""")); s.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"bad schema"}}"""))
            assertFalse(assertFailsWith<Exception> { g.translate(listOf("a"), "en", "ar") } is EngineUnavailable)
            s.enqueue(ok("y")); assertEquals(listOf("y"), g.translate(listOf("a"), "en", "ar"))
            s.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"quota"}}""")); s.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"quota"}}"""))
            val e = assertFailsWith<EngineUnavailable> { g.translate(listOf("a"), "en", "ar") }
            assertTrue(e.retryAfterMs <= 60_000L)
        }
    }
    @Test fun fallbackUsesGoogleOnlyForFailedBatch() = runBlocking {
        var n = 0
        val flaky = BatchTranslator { l, _, _ -> n++; if (n <= 2) throw EngineRequestFailed("bad reply") else l.map { "g$it" } }
        val google = BatchTranslator { l, _, _ -> l.map { "G$it" } }
        val f = FallbackTranslator(listOf(flaky, google))
        assertEquals(listOf("Ga"), f.translate(listOf("a"), "en", "ar"))   // gemini failed twice -> google
        assertEquals(listOf("gb"), f.translate(listOf("b"), "en", "ar"))   // gemini is back, not disabled
    }

    // ---- Aggregator isolation ----
    private class Fake(override val id: String, val r: () -> List<SubtitleResult>, override val enabledByDefault: Boolean = true) : SubtitleSource {
        override val name = id; override val category = SourceCategory.GENERAL
        override suspend fun search(query: SearchQuery) = r()
        override suspend fun download(result: SubtitleResult, query: SearchQuery?) = error("n/a")
    }
    private fun res(src: String, k: String) = SubtitleResult(src, src, SourceCategory.GENERAL, "t", k, null, "srt", k)
    @Test fun aggregatorIsolatesFailuresRedactsAndSkipsOffByDefault() = runBlocking {
        val cin = Cinemeta(Http())
        val agg = SubtitleAggregator(listOf(Fake("a", { listOf(res("a", "1")) }), Fake("b", { throw HttpException(500, "https://x/y?api_key=TOPSECRETKEY1") }), Fake("slow", { listOf(res("slow", "9")) }, enabledByDefault = false)), cin)
        val partials = mutableListOf<Int>()
        val out = agg.search(SearchQuery("t", MediaType.MOVIE, null, null, null, "tt1")) { l, _ -> partials += l.size }
        assertEquals(1, out.results.size)
        assertTrue(out.reports.none { it.sourceId == "slow" })
        assertFalse(out.reports.first { it.sourceId == "b" }.message!!.contains("TOPSECRET"))
        assertTrue(partials.isNotEmpty())
        assertEquals(2, agg.search(SearchQuery("t", MediaType.MOVIE, null, null, null, "tt1"), setOf("a", "slow")).results.size)
    }
}
