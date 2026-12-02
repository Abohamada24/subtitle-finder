import com.arabsubs.core.model.*
import com.arabsubs.core.scan.*
import kotlin.test.*

class FilenameParserTest {
    @Test fun movieWithYear() {
        val p = FilenameParser.parse("The.Man.from.Earth.2007.1080p.BluRay.x264-YIFY.mkv")
        assertEquals("The Man from Earth", p.title); assertEquals(2007, p.year); assertNull(p.episode)
        assertEquals("1080p", p.resolution); assertEquals("bluray", p.source); assertEquals("x264", p.codec); assertEquals("YIFY", p.group)
    }
    @Test fun seriesSxxExx() {
        val p = FilenameParser.parse("Counterpart.S01E01.The.Crossing.1080p.WEB-DL.DD5.1.H.264-NTb.mkv")
        assertEquals("Counterpart", p.title); assertEquals(1, p.season); assertEquals(1, p.episode); assertEquals("web", p.source); assertEquals("NTb", p.group)
    }
    @Test fun seriesWithSpacesAndYear() {
        val p = FilenameParser.parse("The Leftovers (2014) - S02E10 - I Live Here Now [720p].mp4")
        assertEquals("The Leftovers", p.title); assertEquals(2014, p.year); assertEquals(2, p.season); assertEquals(10, p.episode); assertEquals("720p", p.resolution)
    }
    @Test fun animeFansub() {
        val p = FilenameParser.parse("[Erai-raws] Dungeon Meshi - 05 [1080p][Multiple Subtitle].mkv")
        assertEquals("Dungeon Meshi", p.title); assertEquals(5, p.episode); assertEquals("Erai-raws", p.group); assertEquals("1080p", p.resolution)
    }
    @Test fun nxmFormat() {
        val p = FilenameParser.parse("utopia 1x03 hdtv xvid.avi")
        assertEquals("utopia", p.title); assertEquals(1, p.season); assertEquals(3, p.episode)
    }
    @Test fun plainMovieName() {
        val p = FilenameParser.parse("Cube (1997).mkv")
        assertEquals("Cube", p.title); assertEquals(1997, p.year)
    }
    @Test fun matcherPrefersRightEpisodeAndRelease() {
        val v = FilenameParser.parse("Counterpart.S01E02.1080p.WEB-DL.x265-GRP.mkv")
        fun r(n: String) = SubtitleResult("s", "S", SourceCategory.GENERAL, "Counterpart", n, null, "srt", n)
        val ranked = Matcher.rank(v, listOf(r("Counterpart.S01E01.1080p.WEB-DL"), r("Counterpart.S01E02.720p.HDTV"), r("Counterpart.S01E02.1080p.WEB-DL.x265-GRP")))
        assertEquals("Counterpart.S01E02.1080p.WEB-DL.x265-GRP", ranked.first().releaseName)
        assertEquals(2, ranked.size)
    }
}
