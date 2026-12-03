import com.arabsubs.core.model.*
import kotlin.test.*

class ResultFilterTest {
    private fun r(src: String, rel: String, fmt: String? = "srt", lang: String = "en") =
        SubtitleResult(src, src.uppercase(), SourceCategory.GENERAL, "Show", rel, null, fmt, rel, language = lang)

    private val all = listOf(
        r("a", "Show.S01E02.1080p.WEB-DL"), r("a", "Show.S01E03.720p.SDH", "ass"), r("b", "Show.S02E02.HDTV.forced"),
        r("b", "Show.S01.Complete.BluRay"), r("c", "Show 1x02 HI", "sub", "fr"), r("c", "Show.2160p"),
    )

    @Test fun infoParsesSeasonEpisodeAndFlags() {
        val i = all[1].info(); assertEquals(1, i.season); assertEquals(3, i.episode); assertTrue(i.hearingImpaired)
        assertTrue(all[2].info().forced); assertEquals(1, all[3].info().season); assertNull(all[3].info().episode)
        assertEquals(1, all[4].info().season); assertEquals(2, all[4].info().episode); assertTrue(all[4].info().hearingImpaired)
        assertNull(all[5].info().season)
    }
    @Test fun eachFilterNarrowsResults() {
        assertEquals(6, all.filter(ResultFilter()::matches).size)
        assertEquals(setOf(0, 4), all.indices.filter { ResultFilter(season = 1, episode = 2).matches(all[it]) }.toSet())
        assertEquals(listOf(1), all.indices.filter { ResultFilter(format = "ASS").matches(all[it]) })
        assertEquals(listOf(2, 3), all.indices.filter { ResultFilter(sourceId = "b").matches(all[it]) })
        assertEquals(listOf(4), all.indices.filter { ResultFilter(language = "fr").matches(all[it]) })
        assertEquals(listOf(1, 4), all.indices.filter { ResultFilter(hearingImpaired = true).matches(all[it]) })
        assertEquals(listOf(2), all.indices.filter { ResultFilter(forced = true).matches(all[it]) })
        assertEquals(listOf(1), all.indices.filter { ResultFilter(season = 1, format = "ass", hearingImpaired = true).matches(all[it]) })
    }
    @Test fun optionsListEpisodesOfChosenSeasonOnly() {
        val o = FilterOptions.of(all, ResultFilter(season = 2))
        assertEquals(listOf(1, 2), o.seasons); assertEquals(listOf(2), o.episodes)
        assertEquals(listOf("ASS", "SRT", "SUB"), o.formats); assertEquals(3, o.sources.size)
        assertTrue(o.hasForced && o.hasHearingImpaired); assertEquals(listOf("en", "fr"), o.languages)
    }
}

class UpdateCheckerTest {
    @Test fun parsesLatestRelease() {
        val r = com.arabsubs.core.source.UpdateChecker.parse("""{"tag_name":"v12","html_url":"https://github.com/x/y/releases/tag/v12","body":"notes"}""")!!
        assertEquals(12, r.number); assertEquals("https://github.com/x/y/releases/tag/v12", r.url)
        assertTrue(com.arabsubs.core.source.UpdateChecker.isNewer(r, 11)); assertFalse(com.arabsubs.core.source.UpdateChecker.isNewer(r, 12))
        assertNull(com.arabsubs.core.source.UpdateChecker.parse("{\"message\":\"Not Found\"}")); assertNull(com.arabsubs.core.source.UpdateChecker.parse("nope"))
    }
}
