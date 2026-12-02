import com.arabsubs.core.model.*
import com.arabsubs.core.source.*
import com.arabsubs.core.util.*
import kotlin.test.*

/** Offline tests: parsers run against saved real pages, so CI stays green when a website is down. */
class ParsersTest {
    private fun res(n: String) = this::class.java.getResource("/$n")!!.readText()

    @Test fun subf2mParsesSearchAndArabicList() {
        val s = Subf2mSource(Http())
        assertTrue(s.parseSearch(res("subf2m_search.html")).isNotEmpty())
        val r = s.parseLanguageList(res("subf2m_arabic.html"), "Dark Victory", "https://subf2m.co")
        assertEquals(2, r.size)
        assertTrue(r.all { it.downloadRef.startsWith("/subtitles/dark-victory/arabic/") })
    }

    @Test fun ytsKeepsOnlyArabic() {
        val r = YtsSubsSource(Http()).parse(res("yts_movie.html"), "Shawshank")
        assertTrue(r.isNotEmpty())
        assertTrue(r.all { it.language == "ar" })
    }

    @Test fun subdlFiltersArabicOnly() {
        val j = """{"status":true,"results":[{"name":"X"}],"subtitles":[{"release_name":"a","language":"AR","url":"/subtitle/1.zip","author":"u"},{"release_name":"b","language":"EN","url":"/subtitle/2.zip"}]}"""
        val r = SubdlSource(Http()) { null }.parse(j)
        assertEquals(1, r.size); assertEquals("/subtitle/1.zip", r[0].downloadRef)
    }

    @Test fun openSubtitlesFiltersArabicOnly() {
        val j = """{"data":[{"attributes":{"language":"ar","release":"r","files":[{"file_id":7}],"feature_details":{"title":"T"}}},{"attributes":{"language":"en","files":[{"file_id":8}]}}]}"""
        val r = OpenSubtitlesSource(Http()) { null }.parse(j)
        assertEquals(1, r.size); assertEquals("7", r[0].downloadRef)
    }

    @Test fun episodeMatching() {
        assertTrue(TitleMatch.episodeOk("Show.S01E02.720p", 1, 2))
        assertFalse(TitleMatch.episodeOk("Show.S01E03.720p", 1, 2))
        assertFalse(TitleMatch.episodeOk("Kaiba_-_Season_1___Episode_10", 1, 1))
        assertTrue(TitleMatch.episodeOk("Season pack", 1, 2))
    }

    @Test fun decodesWindows1256AndMeasuresArabic() {
        val text = "مرحبا بالعالم هذا اختبار"
        val bytes = text.toByteArray(java.nio.charset.Charset.forName("windows-1256"))
        assertEquals(text, SubtitleFiles.decode(bytes))
        assertTrue(SubtitleFiles.arabicRatio(text) > 0.9)
        assertTrue(SubtitleFiles.arabicRatio("hello world") < 0.1)
    }

    @Test fun missingKeyIsReportedNotThrown() = kotlinx.coroutines.test.runTest {
        val agg = SubtitleAggregator(listOf(SubdlSource(Http()) { null }), Cinemeta(Http()))
        val out = agg.search(SearchQuery("x", imdbId = "tt1"))
        assertEquals(SourceState.NEEDS_KEY, out.reports.single().state)
    }
}
