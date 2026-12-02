package com.arabsubs.core.embedded

import java.io.File
import java.io.RandomAccessFile

/** Random access to a file; Android wraps a ParcelFileDescriptor, tests wrap a File. */
interface RandomSource { val size: Long; fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int }

class FileSource(f: File) : RandomSource {
    private val raf = RandomAccessFile(f, "r")
    override val size get() = raf.length()
    override fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int { raf.seek(pos); return raf.read(buf, off, len) }
}

data class EmbCue(val startMs: Long, val endMs: Long, val text: String)
data class EmbTrack(val number: Int, val codec: String, val lang: String, val name: String, val header: String?, val cues: List<EmbCue>) {
    val isAss get() = codec.contains("ASS") || codec.contains("SSA")
}

/**
 * Minimal Matroska reader that extracts TEXT subtitle tracks (S_TEXT/UTF8, S_TEXT/ASS, S_TEXT/SSA) without touching
 * video/audio data: block headers are read, bodies of other tracks are skipped. No re-encoding, no ffmpeg.
 */
class MkvSubtitles(src0: RandomSource) {
    private val src = Cached(src0)

    private class Cached(val s: RandomSource) {
        private val win = ByteArray(1 shl 13); private var start = -1L; private var len = 0
        val size get() = s.size
        fun byte(pos: Long): Int { ensure(pos); return if (pos - start < len) win[(pos - start).toInt()].toInt() and 0xFF else -1 }
        private fun ensure(pos: Long) { if (start >= 0 && pos >= start && pos < start + len) return; start = pos; len = maxOf(0, s.read(pos, win, 0, win.size)) }
        fun bytes(pos: Long, n: Int): ByteArray { val out = ByteArray(n); var got = 0; while (got < n) { val r = s.read(pos + got, out, got, n - got); if (r <= 0) break; got += r }; return out }
    }

    private class Hdr(val id: Long, val size: Long, val dataPos: Long) // size -1 = unknown

    private fun hdr(pos: Long): Hdr? {
        val b0 = src.byte(pos); if (b0 < 0) return null
        var idLen = 1; var m = 0x80; while (idLen <= 4 && (b0 and m) == 0) { idLen++; m = m shr 1 }
        if (idLen > 4) return null
        var id = 0L; for (i in 0 until idLen) id = (id shl 8) or src.byte(pos + i).toLong()
        val sp = pos + idLen; val s0 = src.byte(sp); if (s0 < 0) return null
        var sLen = 1; m = 0x80; while (sLen <= 8 && (s0 and m) == 0) { sLen++; m = m shr 1 }
        if (sLen > 8) return null
        var size = (s0 and (m - 1)).toLong(); var allOnes = size == (m - 1).toLong()
        for (i in 1 until sLen) { val b = src.byte(sp + i); size = (size shl 8) or b.toLong(); if (b != 0xFF) allOnes = false }
        return Hdr(id, if (allOnes) -1 else size, sp + sLen)
    }

    private fun uint(pos: Long, n: Int): Long { var v = 0L; for (i in 0 until n) v = (v shl 8) or src.byte(pos + i).toLong(); return v }

    private class TInfo(val number: Int, val type: Int, val codec: String, val lang: String, val name: String, val priv: ByteArray?)

    fun extract(): List<EmbTrack> {
        var scale = 1_000_000L
        val tracks = mutableListOf<TInfo>()
        val subs = mutableMapOf<Int, MutableList<EmbCue>>()
        var pos = 0L; val end = src.size
        // top level: EBML header then Segment
        while (pos < end) {
            val h = hdr(pos) ?: break
            if (h.id == 0x18538067L) { parseSegment(h.dataPos, if (h.size < 0) end else minOf(end, h.dataPos + h.size), { scale = it }, tracks, subs, { scale }); break }
            if (h.size < 0) break
            pos = h.dataPos + h.size
        }
        return tracks.filter { it.type == 17 && it.codec.startsWith("S_TEXT") }.map { t ->
            EmbTrack(t.number, t.codec, t.lang, t.name, t.priv?.toString(Charsets.UTF_8), (subs[t.number] ?: emptyList()).sortedBy { it.startMs })
        }
    }

    private fun parseSegment(from: Long, to: Long, setScale: (Long) -> Unit, tracks: MutableList<TInfo>, subs: MutableMap<Int, MutableList<EmbCue>>, scale: () -> Long) {
        var pos = from
        while (pos < to) {
            val h = hdr(pos) ?: return
            val dEnd = if (h.size < 0) to else minOf(to, h.dataPos + h.size)
            when (h.id) {
                0x1549A966L -> forEach(h.dataPos, dEnd) { c -> if (c.id == 0x2AD7B1L) setScale(uint(c.dataPos, c.size.toInt())) }
                0x1654AE6BL -> forEach(h.dataPos, dEnd) { c -> if (c.id == 0xAEL) tracks += trackEntry(c.dataPos, c.dataPos + c.size) }
                0x1F43B675L -> cluster(h.dataPos, dEnd, tracks.filter { it.type == 17 }.associateBy { it.number }, subs, scale())
            }
            if (h.size < 0) return
            pos = dEnd
        }
    }

    private fun forEach(from: Long, to: Long, f: (Hdr) -> Unit) { var p = from; while (p < to) { val h = hdr(p) ?: return; if (h.size < 0) return; f(h); p = h.dataPos + h.size } }

    private fun trackEntry(from: Long, to: Long): TInfo {
        var num = 0; var type = 0; var codec = ""; var lang = "eng"; var name = ""; var priv: ByteArray? = null
        forEach(from, to) { c ->
            val n = c.size.toInt()
            when (c.id) {
                0xD7L -> num = uint(c.dataPos, n).toInt()
                0x83L -> type = uint(c.dataPos, n).toInt()
                0x86L -> codec = String(src.bytes(c.dataPos, n), Charsets.US_ASCII)
                0x22B59CL -> lang = String(src.bytes(c.dataPos, n), Charsets.US_ASCII).trimEnd('\u0000')
                0x536EL -> name = String(src.bytes(c.dataPos, n), Charsets.UTF_8)
                0x63A2L -> if (n < 1_000_000) priv = src.bytes(c.dataPos, n)
            }
        }
        return TInfo(num, type, codec, lang, name, priv)
    }

    private fun cluster(from: Long, to: Long, subTracks: Map<Int, TInfo>, subs: MutableMap<Int, MutableList<EmbCue>>, scale: Long) {
        var base = 0L
        fun block(dataPos: Long, size: Long, duration: Long?) {
            val b0 = src.byte(dataPos); var l = 1; var m = 0x80; while (l <= 8 && (b0 and m) == 0) { l++; m = m shr 1 }
            val track = (b0 and (m - 1)); // track numbers < 127 are single byte; larger handled below
            var tn = track.toLong(); for (i in 1 until l) tn = (tn shl 8) or src.byte(dataPos + i).toLong()
            if (!subTracks.containsKey(tn.toInt())) return
            val rel = ((src.byte(dataPos + l) shl 8) or src.byte(dataPos + l + 1)).toShort().toInt()
            val flags = src.byte(dataPos + l + 2)
            if ((flags and 0x06) != 0) return // lacing: not used for subtitles
            val payload = src.bytes(dataPos + l + 3, (size - l - 3).toInt())
            val startMs = (base + rel) * scale / 1_000_000
            val endMs = startMs + (duration ?: 3000L) * scale / 1_000_000
            subs.getOrPut(tn.toInt()) { mutableListOf() } += EmbCue(startMs, endMs, String(payload, Charsets.UTF_8))
        }
        var p = from
        while (p < to) {
            val h = hdr(p) ?: return; if (h.size < 0) return
            when (h.id) {
                0xE7L -> base = uint(h.dataPos, h.size.toInt())
                0xA3L -> block(h.dataPos, h.size, null)
                0xA0L -> { var bp: Long? = null; var bs = 0L; var dur: Long? = null
                    forEach(h.dataPos, h.dataPos + h.size) { c -> when (c.id) { 0xA1L -> { bp = c.dataPos; bs = c.size }; 0x9BL -> dur = uint(c.dataPos, c.size.toInt()) } }
                    bp?.let { block(it, bs, dur) } }
            }
            p = h.dataPos + h.size
        }
    }
}
