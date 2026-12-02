import com.arabsubs.core.model.*
import com.arabsubs.core.source.*
import com.arabsubs.core.translate.*
import com.arabsubs.core.util.*
import kotlin.test.*

class LanguagesTest {
    @Test fun findsByCodeIsoTagAndName() {
        assertEquals("fr", Lang.find("fre")?.code); assertEquals("fr", Lang.find("fra")?.code)
        assertEquals("de", Lang.find("GER")?.code); assertEquals("pt-BR", Lang.find("pt-BR")?.code)
        assertEquals("ar", Lang.find("Arabic")?.code); assertEquals("en", Lang.find("eng")?.code)
        assertNull(Lang.find("xx-nothing")); assertNull(Lang.find(""))
    }
    @Test fun listIsLargeAndUnique() {
        assertTrue(Lang.ALL.size >= 100)
        assertEquals(Lang.ALL.size, Lang.ALL.map { it.code }.toSet().size)
    }
    @Test fun ytsKeepsOnlyTheWantedLanguage() {
        val html = this::class.java.getResource("/yts_movie.html")!!.readText()
        val s = YtsSubsSource(Http())
        for (l in listOf(Lang.ENGLISH, Lang.ARABIC, Lang.get("fr"), Lang.get("es"))) {
            val r = s.parse(html, "Shawshank", l)
            assertTrue(r.isNotEmpty(), l.name); assertTrue(r.all { it.language == l.code })
        }
    }
    @Test fun subdlFiltersByLanguage() {
        val j = """{"status":true,"results":[{"name":"X"}],"subtitles":[{"release_name":"a","language":"FR","url":"/subtitle/1.zip"},{"release_name":"b","language":"EN","url":"/subtitle/2.zip"}]}"""
        val r = SubdlSource(Http()) { null }.parse(j, Lang.get("fr"))
        assertEquals(1, r.size); assertEquals("fr", r[0].language)
    }
    @Test fun promptNamesTheTargetLanguage() {
        val p = GeminiTranslator("k", target = Lang.get("fr")).prompt()
        assertTrue(p.contains("into French")); assertFalse(p.contains("Arabic"))
        assertTrue(GeminiTranslator("k", egyptian = true).prompt().contains("Egyptian"))
        assertFalse(GeminiTranslator("k", egyptian = true, target = Lang.get("de")).prompt().contains("Egyptian"))
    }
    @Test fun scriptCheckAndCharsets() {
        assertTrue(SubtitleFiles.scriptRatio("1\n00:00:01,000 --> 00:00:02,000\nпривет мир\n", Lang.get("ru")) > 0.9)
        assertTrue(SubtitleFiles.scriptRatio("1\n00:00:01,000 --> 00:00:02,000\nhello world\n", Lang.get("ru")) < 0.1)
        assertEquals("windows-1251", SubtitleFiles.legacyCharset(Lang.get("ru")))
        val bytes = "привет".toByteArray(java.nio.charset.Charset.forName("windows-1251"))
        assertEquals("привет", SubtitleFiles.decode(bytes, Lang.get("ru")))
    }
    @Test fun rtlOnlyForRtlText() {
        assertEquals("hello", SubtitleText.rtl("hello"))
        assertTrue(SubtitleText.rtl("שלום").startsWith("\u200F"))
    }
}
