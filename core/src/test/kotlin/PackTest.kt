import com.arabsubs.core.util.SubtitleFiles
import com.arabsubs.core.util.TitleMatch
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class PackTest {
    private fun zip(vararg n: String): ByteArray { val b = ByteArrayOutputStream(); ZipOutputStream(b).use { z -> n.forEach { z.putNextEntry(ZipEntry(it)); z.write("1\n00:00:01,000 --> 00:00:02,000\nhello\n".toByteArray()); z.closeEntry() } }; return b.toByteArray() }
    @Test fun multiDetect() {
        assertTrue(TitleMatch.isMultiEpisode("Grand Blue S2 - 09 [Shiori] | Grand Blue S2 - 10 [Shiori] | Grand Blue S2 - 11 [Shiori]"))
        assertTrue(TitleMatch.isMultiEpisode("Show S01E01-E10 BluRay"))
        assertTrue(TitleMatch.isMultiEpisode("Show Season 1 Complete"))
        assertFalse(TitleMatch.isMultiEpisode("[Crunchyroll] Grand Blue Season 2 - 03"))
        assertFalse(TitleMatch.isMultiEpisode("Movie.2020.1080p.WEB-DL"))
    }
    @Test fun zipPackKept() {
        val z = zip("S01E01.srt", "S01E02.srt", "S01E03.srt")
        val d = SubtitleFiles.unpack(z, "Show.srt", 1, 2, keepPack = true)
        assertTrue(d.isArchive); assertEquals("Show.zip", d.fileName); assertContentEquals(z, d.bytes)
        val one = SubtitleFiles.unpack(z, "Show.srt", 1, 2)
        assertFalse(one.isArchive); assertEquals("S01E02.srt", one.fileName)
    }
    @Test fun rarKept() {
        val r = byteArrayOf('R'.code.toByte(),'a'.code.toByte(),'r'.code.toByte(),'!'.code.toByte(),0x1a,7,0,1,2,3)
        val d = SubtitleFiles.unpack(r, "Pack.srt"); assertTrue(d.isArchive); assertEquals("Pack.rar", d.fileName)
    }
}
