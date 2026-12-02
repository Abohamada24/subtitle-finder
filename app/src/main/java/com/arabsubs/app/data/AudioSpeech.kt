package com.arabsubs.app.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.arabsubs.core.sync.SubSync

/** Decodes a window of a video's first audio track with the phone's hardware decoder and returns a speech-activity track (one value per 100 ms). */
object AudioSpeech {
    fun durationMs(ctx: Context, uri: Uri): Long? {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(ctx, uri, null)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?.takeIf { it.containsKey(MediaFormat.KEY_DURATION) }?.getLong(MediaFormat.KEY_DURATION)?.div(1000)
        } catch (e: Exception) { null } finally { ex.release() }
    }

    /** Returns null when the audio codec is not supported on this phone (e.g. some AC3/DTS tracks). */
    fun window(ctx: Context, uri: Uri, startMs: Long, lenMs: Long): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val idx = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            val fmt = ex.getTrackFormat(idx)
            ex.selectTrack(idx)
            if (startMs > 0) ex.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0); codec.start()
            val n = (lenMs / SubSync.FRAME_MS).toInt()
            val sumsq = DoubleArray(n); val cnt = IntArray(n)
            val startUs = startMs * 1000; val endUs = (startMs + lenMs) * 1000
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outDone = false; var guard = 0
            while (!outDone && guard++ < 2_000_000) {
                if (!inDone) {
                    val ii = codec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val sz = ex.readSampleData(buf, 0)
                        val t = ex.sampleTime
                        if (sz < 0 || t > endUs) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(ii, 0, sz, t, 0); ex.advance() }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    if (info.size > 0) {
                        val out = codec.getOutputBuffer(oi)!!.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                        val total = info.size / 2 / ch
                        for (s in 0 until total) {
                            val tUs = info.presentationTimeUs + s * 1_000_000L / rate
                            val f = ((tUs - startUs) / (SubSync.FRAME_MS * 1000L)).toInt()
                            if (f in 0 until n) { var v = 0.0; for (c in 0 until ch) v += out.get(s * ch + c); v /= ch; sumsq[f] += v * v; cnt[f]++ }
                        }
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || info.presentationTimeUs > endUs) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat; rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE); ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            val e = FloatArray(n) { if (cnt[it] > 0) Math.sqrt(sumsq[it] / cnt[it]).toFloat() else 0f }
            if (e.count { it > 0f } < n / 4) return null
            return SubSync.vad(e)
        } catch (e: Exception) { return null }
        finally { runCatching { codec?.stop() }; runCatching { codec?.release() }; ex.release() }
    }
}
