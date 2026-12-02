import com.arabsubs.core.sync.*
import com.arabsubs.core.embedded.*
import com.arabsubs.core.translate.*
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class EmbeddedTest {
    private val sample = File(System.getProperty("user.dir"), "src/test/resources/t.mkv")

    @Test fun extractsSrtAndAssTracksFromMkv() {
        val tracks = MkvSubtitles(FileSource(sample)).extract()
        assertEquals(2, tracks.size, tracks.joinToString { it.codec + it.cues.size })
        val srt = tracks.first { !it.isAss }; val ass = tracks.first { it.isAss }
        assertEquals("eng", srt.lang); assertEquals(2, srt.cues.size)
        assertTrue(kotlin.math.abs(srt.cues[0].startMs - 1000L) < 60); assertTrue(srt.cues[0].text.contains("Hello"))
        assertEquals(2000L, srt.cues[0].endMs - srt.cues[0].startMs)
        assertEquals(1, ass.cues.size); assertNotNull(ass.header); assertTrue(ass.header!!.contains("[V4+ Styles]"))
    }

    @Test fun translationKeepsTimingAndTagsWithFakeEngine() = runBlocking {
        val t = MkvSubtitles(FileSource(sample)).extract()
        val srt = t.first { !it.isAss }
        val cues = SubtitleText.fromTrack(srt)
        val tr = CueTranslator(BatchTranslator { l, _, _ -> l.map { "AR:$it" } }).translate(cues)
        val out = SubtitleText.toSrt(tr)
        assertTrue(Regex("00:00:01,0\\d\\d --> 00:00:03,0\\d\\d").containsMatchIn(out), out); assertTrue(out.contains("AR:Hello, how are you?"))
        assertTrue(out.contains("<i>AR:"), out)
        val ass = t.first { it.isAss }
        val a = SubtitleText.toAss(ass.header, CueTranslator(BatchTranslator { l, _, _ -> l.map { "AR:$it" } }).translate(SubtitleText.fromTrack(ass)))
        assertTrue(a.contains("{\\an8}"), a); assertTrue(Regex("Dialogue: 0,0:00:0[89]\\.\\d\\d,0:00:1\\d\\.\\d\\d,Default,").containsMatchIn(a), a)
        assertTrue(a.contains("[V4+ Styles]"))
    }

    @Test fun wrongLineCountFallsBackPerLine() = runBlocking {
        val cues = (1..5).map { TextCue(it * 1000L, it * 1000L + 500, "", "line $it", "") }
        var calls = 0
        val eng = BatchTranslator { l, _, _ -> calls++; if (l.size > 1) listOf("merged") else l.map { "x" + it } }
        val out = CueTranslator(eng).translate(cues)
        assertEquals(listOf("xline 1", "xline 2", "xline 3", "xline 4", "xline 5"), out.map { it.text })
    }
}



class GeminiTest {
    @Test fun fallbackChain() = runBlocking {
        val bad = BatchTranslator { _, _, _ -> throw EngineUnavailable("quota") }
        var n = 0
        val good = BatchTranslator { l, _, _ -> n++; l.map { "ok$it" } }
        val f = FallbackTranslator(listOf(bad, good))
        assertEquals(listOf("oka"), f.translate(listOf("a"), "en", "ar"))
        assertEquals(listOf("okb"), f.translate(listOf("b"), "en", "ar"))
        assertTrue(f.usedFallback)
    }
    @Test fun wrongCountFallsToNextEngine() = runBlocking {
        val short = BatchTranslator { l, _, _ -> l.drop(1) }
        val good = BatchTranslator { l, _, _ -> l.map { "z$it" } }
        assertEquals(listOf("za", "zb"), FallbackTranslator(listOf(short, good)).translate(listOf("a", "b"), "en", "ar"))
    }
    @Test fun promptSwitchesDialect() {
        assertTrue(GeminiTranslator("k", egyptian = true).prompt().contains("Egyptian"))
        assertFalse(GeminiTranslator("k", egyptian = false).prompt().contains("Masri"))
    }
}


class VerifyTest {
    private fun cue(i: Int, t: String) = TextCue(i * 1000L, i * 1000L + 800, "", t, "")
    @Test fun appliesOnlyChangedLinesAndKeepsTiming() = runBlocking {
        val orig = (0 until 5).map { cue(it, "en$it") }
        val tr = (0 until 5).map { cue(it, "ar$it") }
        val v = Verifier({ _, l -> l.map { s -> val p = s.split("|"); if (p[0] == "3") "fixed3" else p[2] } })
        val r = v.verify(tr, orig, batch = 2)
        assertEquals(listOf(2), r.changed); assertEquals("fixed3", r.cues[2].text); assertEquals("ar4", r.cues[4].text)
        assertEquals(tr.map { it.startMs }, r.cues.map { it.startMs })
    }
    @Test fun badBatchKeepsOriginalTranslation() = runBlocking {
        val orig = (0 until 4).map { cue(it, "en$it") }; val tr = (0 until 4).map { cue(it, "ar$it") }
        val r = Verifier({ _, l -> l.drop(1).map { "x" } }).verify(tr, orig, batch = 4)
        assertEquals(1, r.failedBatches); assertTrue(r.changed.isEmpty()); assertEquals("ar0", r.cues[0].text)
    }
    @Test fun glossaryParsesAndPromptUsesIt() = runBlocking {
        val g = Glossary.build(listOf("Sarah ran.", "Ask John"), { _, _ -> listOf("Sarah = سارة", "junk", "John = جون") })
        assertEquals("Sarah = سارة\nJohn = جون", g)
        assertTrue(Verifier({ _, l -> l }, glossary = { g }).system().contains("سارة"))
        val gem = GeminiTranslator("k"); gem.glossary = g; assertTrue(gem.prompt().contains("جون"))
    }
}


class SyncTest {
    private fun cues(seed: Long, n: Int): List<LongArray> {
        val r = java.util.Random(seed); var t = 20_000L; val out = mutableListOf<LongArray>()
        repeat(n) { val d = 1000L + r.nextInt(3500); out += longArrayOf(t, t + d); t += d + 300L + (r.nextDouble().let { it * it * 9000 }).toLong() }
        return out
    }
    private fun srt(iv: List<LongArray>) = iv.mapIndexed { i, c -> "${i + 1}\n${f(c[0])} --> ${f(c[1])}\nline $i\n" }.joinToString("\n")
    private fun f(t: Long) = "%02d:%02d:%02d,%03d".format(t / 3600000, t / 60000 % 60, t / 1000 % 60, t % 1000)

    @Test fun findsConstantOffsetBetweenSubtitles() {
        val ref = cues(1, 1200)
        // other-language sub: same speech, different segmentation (some cues dropped, edges jittered), 3.7s late
        val r = java.util.Random(5)
        val sub = ref.filter { r.nextInt(10) > 0 }.map { longArrayOf(it[0] + 3700 + r.nextInt(300) - 150, it[1] + 3700 + r.nextInt(300) - 150) }
        val res = SubSync.alignSubs(ref, sub)!!
        assertTrue(abs(res.map.offsetMs + 3700) < 200, "offset ${res.map}")
        assertEquals(1.0, res.map.scale, 1e-9); assertTrue(res.score > 0.5, "score ${res.score}")
    }
    @Test fun detectsFrameRateRatio() {
        val ref = cues(2, 1500)
        val sub = ref.map { longArrayOf((it[0] * 25.0 / 23.976).toLong() + 1500, (it[1] * 25.0 / 23.976).toLong() + 1500) } // sub authored for 25fps, video 23.976
        val res = SubSync.alignSubs(ref, sub)!!
        assertEquals(23.976 / 25.0, res.map.scale, 1e-6, res.note)
        val fixed = sub.map { longArrayOf(res.map.apply(it[0]), res.map.apply(it[1])) }
        val err = fixed.indices.maxOf { abs(fixed[it][0] - ref[it][0]) }
        assertTrue(err < 400, "max err $err")
    }
    @Test fun remapKeepsTextAndShiftsSrtAndAss() {
        val s = srt(listOf(longArrayOf(61_000, 63_500)))
        val out = SubTimes.remap(s, TimeMap(1.0, -1000.0))
        assertTrue(out.contains("00:01:00,000 --> 00:01:02,500")); assertTrue(out.contains("line 0"))
        val ass = "[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\nDialogue: 0,0:01:01.00,0:01:03.50,Default,,0,0,0,,{\\an8}Hi, there\n"
        val o2 = SubTimes.remap(ass, TimeMap(1.0, 2000.0))
        assertTrue(o2.contains("Dialogue: 0,0:01:03.00,0:01:05.50,Default,,0,0,0,,{\\an8}Hi, there"), o2)
        assertEquals(2, SubTimes.intervals(srt(cues(3, 2))).size)
    }
    @Test fun alignsToAudioActivityWithDrift() {
        val sub = cues(4, 1800)
        val total = sub.last()[1] + 60_000
        fun audioWindow(start: Long, lenMs: Long, offset: Double): Pair<Long, FloatArray> {
            val n = (lenMs / 100).toInt(); val a = FloatArray(n)
            val rnd = java.util.Random(start)
            for (iv in sub) { val s = ((iv[0] + offset - start) / 100).toInt(); val e = ((iv[1] + offset - start) / 100).toInt(); for (k in max(0, s)..min(n - 1, e)) a[k] = 1f }
            for (k in 0 until n) if (rnd.nextInt(25) == 0) a[k] = 1f - a[k] // noise: 4% flipped frames
            return start to a
        }
        val one = SubSync.alignAudio(sub, listOf(audioWindow(0, 20 * 60_000L, 2500.0)))!!
        assertTrue(abs(one.map.offsetMs - 2500) < 200, one.note)
        val two = SubSync.alignAudio(sub, listOf(audioWindow(0, 15 * 60_000L, 2000.0), audioWindow(60 * 60_000L, 15 * 60_000L, 5000.0)))!!
        val mid = 60 * 60_000L + 7 * 60_000L
        assertTrue(abs(two.map.apply(mid) - (mid + 5000 - 0) ) < 1500 || two.map.scale != 1.0, two.note)
        assertTrue(abs(two.map.apply(5 * 60_000L) - (5 * 60_000L + 2000)) < 400, two.note)
    }
    @Test fun vadFindsLoudRuns() {
        val e = FloatArray(200) { if (it % 40 in 10..25) 1000f else 20f }
        val v = SubSync.vad(e)
        assertEquals(1f, v[15]); assertEquals(0f, v[35])
    }
    private fun abs(d: Double) = kotlin.math.abs(d); private fun abs(d: Long) = kotlin.math.abs(d)
    private fun max(a: Int, b: Int) = kotlin.math.max(a, b); private fun min(a: Int, b: Int) = kotlin.math.min(a, b)
}
