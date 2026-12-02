import com.arabsubs.core.model.*
import com.arabsubs.core.source.*
import com.arabsubs.core.util.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

/** Hits the real websites. Runs only when LIVE=1 is set. */
class LiveLanguagesTest {
    @Test fun subf2mAndYtsReturnTheRequestedLanguage() = runBlocking {
        if (System.getenv("LIVE") != "1") return@runBlocking
        val http = Http()
        for (l in listOf(Lang.ENGLISH, Lang.get("fr"), Lang.get("fa"))) {
            val q = SearchQuery("The Shawshank Redemption", MediaType.MOVIE, imdbId = "tt0111161", lang = l)
            val r = Subf2mSource(http).search(q)
            println("LIVE subf2m ${l.code}: ${r.size}")
            assertTrue(r.isEmpty() || r.all { it.language == l.code })
            val y = YtsSubsSource(http).search(q)
            println("LIVE yts ${l.code}: ${y.size}")
            assertTrue(y.isNotEmpty(), "yts ${l.code}")
            val d = Subf2mSource(http).let { s -> r.firstOrNull()?.let { s.download(it, q) } } ?: YtsSubsSource(http).download(y.first(), q)
            val ratio = SubtitleFiles.scriptRatio(d.text, l)
            println("LIVE download ${l.code}: ${d.fileName} cues=${SubtitleFiles.cueCount(d.text)} script=${"%.2f".format(ratio)}")
            assertTrue(SubtitleFiles.cueCount(d.text) > 50); assertTrue(ratio > 0.8)
        }
    }
}
