package com.arabsubs.core.sync

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/** Linear time map t' = scale * t + offset (milliseconds). */
data class TimeMap(val scale: Double, val offsetMs: Double) {
    fun apply(ms: Long): Long = max(0L, round(ms * scale + offsetMs).toLong())
    val isIdentity get() = abs(scale - 1.0) < 1e-6 && abs(offsetMs) < 1.0
}

data class SyncResult(val map: TimeMap, val score: Double, val baseScore: Double, val note: String)

/** Reads cue intervals from SRT / ASS / SSA / VTT text and rewrites their timestamps, keeping everything else byte for byte. */
object SubTimes {
    private val SRT = Regex("(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})(\\s*-->\\s*)(\\d{1,2}):(\\d{2}):(\\d{2})[,.](\\d{1,3})")
    private val ASS = Regex("^((?:Dialogue|Comment):\\s*[^,]*,)(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2}),(\\d+):(\\d{2}):(\\d{2})\\.(\\d{2})(,)", RegexOption.MULTILINE)

    private fun ms(h: String, m: String, s: String, f: String, fracDigits: Int): Long {
        val frac = when (fracDigits) { 2 -> f.toLong() * 10; 1 -> f.toLong() * 100; else -> f.padEnd(3, '0').take(3).toLong() }
        return ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + frac
    }

    fun intervals(text: String): List<LongArray> {
        val out = mutableListOf<LongArray>()
        for (m in SRT.findAll(text)) {
            val g = m.groupValues
            out += longArrayOf(ms(g[1], g[2], g[3], g[4], g[4].length), ms(g[6], g[7], g[8], g[9], g[9].length))
        }
        if (out.isEmpty()) for (m in ASS.findAll(text)) {
            if (m.groupValues[1].startsWith("Comment")) continue
            val g = m.groupValues
            out += longArrayOf(ms(g[2], g[3], g[4], g[5], 2), ms(g[6], g[7], g[8], g[9], 2))
        }
        return out.sortedBy { it[0] }
    }

    private fun srtT(t: Long) = "%02d:%02d:%02d,%03d".format(t / 3600000, t / 60000 % 60, t / 1000 % 60, t % 1000)
    private fun assT(t: Long) = "%d:%02d:%02d.%02d".format(t / 3600000, t / 60000 % 60, t / 1000 % 60, t % 1000 / 10)

    fun remap(text: String, map: TimeMap): String {
        val isSrt = SRT.containsMatchIn(text)
        if (isSrt) return SRT.replace(text) { m ->
            val g = m.groupValues
            val a = map.apply(ms(g[1], g[2], g[3], g[4], g[4].length)); val b = map.apply(ms(g[6], g[7], g[8], g[9], g[9].length))
            val vtt = m.value.contains('.')
            val f = { t: Long -> if (vtt) srtT(t).replace(',', '.') else srtT(t) }
            f(a) + g[5] + f(max(a, b))
        }
        return ASS.replace(text) { m ->
            val g = m.groupValues
            val a = map.apply(ms(g[2], g[3], g[4], g[5], 2)); val b = map.apply(ms(g[6], g[7], g[8], g[9], 2))
            g[1] + assT(a) + "," + assT(max(a, b)) + g[10]
        }
    }
}

/** Subtitle-vs-subtitle and subtitle-vs-audio alignment by cross-correlating "someone is speaking" signals, like ffsubsync does. */
object SubSync {
    const val FRAME_MS = 100

    /** 1.0 while any cue is on screen, else 0.0, sampled every [FRAME_MS] ms for [lenFrames] frames starting at [startMs]. */
    fun activity(intervals: List<LongArray>, startMs: Long, lenFrames: Int, scale: Double = 1.0): FloatArray {
        val a = FloatArray(lenFrames)
        for (iv in intervals) {
            val s = ((iv[0] * scale - startMs) / FRAME_MS).toInt(); val e = ((iv[1] * scale - startMs) / FRAME_MS).toInt()
            for (f in max(0, s)..min(lenFrames - 1, e)) a[f] = 1f
        }
        return a
    }

    private fun center(x: FloatArray): FloatArray { val m = x.average().toFloat(); return FloatArray(x.size) { x[it] - m } }

    /**
     * Finds the shift (in frames) of [sub] relative to [ref] that maximises the normalised correlation. Positive = sub must move LATER.
     * Returns (shiftFrames, score in -1..1).
     */
    private fun correlate(r: FloatArray, s: FloatArray, from: Int, to: Int, rn: Double, sn: Double): Pair<Int, Double> {
        var best = from; var bestScore = -2.0
        for (shift in from..to) {
            var acc = 0.0
            val lo = max(0, -shift); val hi = min(s.size, r.size - shift)
            var i = lo
            while (i < hi) { acc += s[i] * r[i + shift]; i++ }
            val sc = acc / (rn * sn)
            if (sc > bestScore) { bestScore = sc; best = shift }
        }
        return best to bestScore
    }

    private fun norm(x: FloatArray) = sqrt(x.sumOf { (it * it).toDouble() })
    private fun pool(x: FloatArray, f: Int) = FloatArray(x.size / f) { k -> var a = 0f; for (j in 0 until f) a += x[k * f + j]; a / f }

    /**
     * Finds the shift (in frames) of [sub] relative to [ref] that maximises the normalised correlation. Positive = sub must move LATER.
     * Coarse-to-fine: a 5x downsampled search over the whole range, then an exact search around the best coarse shift (about 25x fewer operations).
     * Returns (shiftFrames, score in -1..1).
     */
    fun bestShift(ref: FloatArray, sub: FloatArray, maxShiftFrames: Int): Pair<Int, Double> {
        val r = center(ref); val s = center(sub)
        val rn = norm(r); val sn = norm(s)
        if (rn < 1e-9 || sn < 1e-9) return 0 to 0.0
        val f = 5
        if (maxShiftFrames < 4 * f || r.size < 50 * f) return correlate(r, s, -maxShiftFrames, maxShiftFrames, rn, sn)
        val rc = center(pool(r, f)); val sc = center(pool(s, f))
        val rcn = norm(rc); val scn = norm(sc)
        if (rcn < 1e-9 || scn < 1e-9) return 0 to 0.0
        val coarse = correlate(rc, sc, -maxShiftFrames / f, maxShiftFrames / f, rcn, scn).first
        return correlate(r, s, max(-maxShiftFrames, coarse * f - f - 1), min(maxShiftFrames, coarse * f + f + 1), rn, sn)
    }

    private val RATIOS = listOf(1.0, 25.0 / 23.976, 23.976 / 25.0, 24.0 / 23.976, 23.976 / 24.0, 25.0 / 24.0, 24.0 / 25.0, 30.0 / 29.97, 29.97 / 30.0)

    /** Aligns [sub] (cue intervals) to [ref] (cue intervals, e.g. an embedded or sidecar subtitle that is in sync with the video). Tries common frame rate ratios. */
    fun alignSubs(ref: List<LongArray>, sub: List<LongArray>, maxShiftMs: Long = 120_000): SyncResult? {
        if (ref.size < 20 || sub.size < 20) return null
        val end = max(ref.maxOf { it[1] }, sub.maxOf { it[1] } * 2) + maxShiftMs
        val frames = (min(end, 4L * 3600_000) / FRAME_MS).toInt() + 1
        val refA = activity(ref, 0, frames)
        var best: Triple<Double, Int, Double>? = null; var base = 0.0
        for (ratio in RATIOS) {
            val subA = activity(sub, 0, frames, ratio)
            val (shift, score) = bestShift(refA, subA, (maxShiftMs / FRAME_MS).toInt())
            if (ratio == 1.0) base = score
            if (best == null || score > best.third) best = Triple(ratio, shift, score)
        }
        val (ratio, shift, score) = best!!
        // Prefer the plain offset unless a frame-rate ratio is clearly better.
        val useRatio = if (ratio != 1.0 && score < base + 0.05) 1.0 else ratio
        val finalShift: Int; val finalScore: Double
        if (useRatio == ratio) { finalShift = shift; finalScore = score } else { val (s2, sc2) = bestShift(refA, activity(sub, 0, frames), (maxShiftMs / FRAME_MS).toInt()); finalShift = s2; finalScore = sc2 }
        val map = TimeMap(useRatio, finalShift.toDouble() * FRAME_MS)
        return SyncResult(map, finalScore, base, "offset ${"%.1f".format(map.offsetMs / 1000)}s" + if (useRatio != 1.0) ", speed x${"%.4f".format(useRatio)}" else "")
    }

    /**
     * Aligns subtitle intervals to an audio speech-activity track. [audioWindows] are (startMs, activity-per-frame) pieces decoded from the video
     * (one near the start, optionally one later); two windows give offset + drift.
     */
    fun alignAudio(sub: List<LongArray>, audioWindows: List<Pair<Long, FloatArray>>, maxShiftMs: Long = 90_000): SyncResult? {
        if (sub.size < 20 || audioWindows.isEmpty()) return null
        val results = audioWindows.mapNotNull { (startMs, audio) ->
            val padFrames = (maxShiftMs / FRAME_MS).toInt()
            // The sub signal covers the window plus padding, so a shifted sub still overlaps; we compare in window coordinates.
            val subA = activity(sub, startMs - maxShiftMs, audio.size + 2 * padFrames)
            val audioPadded = FloatArray(audio.size + 2 * padFrames).also { System.arraycopy(audio, 0, it, padFrames, audio.size) }
            val (shift, score) = bestShift(audioPadded, subA, padFrames)
            // shift is how far (frames) sub moves later to match audio
            Triple(startMs + audio.size * FRAME_MS / 2, shift * FRAME_MS.toDouble(), score)
        }
        if (results.isEmpty()) return null
        val good = results.filter { it.third > 0.05 }.ifEmpty { return SyncResult(TimeMap(1.0, 0.0), results.maxOf { it.third }, 0.0, "no clear match") }
        val first = good.first()
        if (good.size >= 2) {
            val last = good.last()
            val dt = (last.first - first.first).toDouble()
            val drift = (last.second - first.second)
            // t' = t + off(t), off linear in t. Only use drift if it is real (> 0.4 s over the span) and sane (< 0.5 %).
            if (dt > 10 * 60_000 && abs(drift) > 400 && abs(drift / dt) < 0.005) {
                val slope = drift / dt
                val scale = 1.0 + slope
                val offset = first.second - slope * first.first
                return SyncResult(TimeMap(scale, offset), good.minOf { it.third }, 0.0, "offset ${"%.1f".format(first.second / 1000)}s then drift ${"%.1f".format(drift / 1000)}s")
            }
            val avg = good.map { it.second }.average()
            return SyncResult(TimeMap(1.0, avg), good.minOf { it.third }, 0.0, "offset ${"%.1f".format(avg / 1000)}s")
        }
        return SyncResult(TimeMap(1.0, first.second), first.third, 0.0, "offset ${"%.1f".format(first.second / 1000)}s")
    }

    /** Converts per-100ms RMS energies to a 0..1 speech-likelihood track: adaptive threshold between the noise floor and the loud speech level. */
    fun vad(energies: FloatArray): FloatArray {
        if (energies.isEmpty()) return energies
        val sorted = energies.sortedArray()
        val floor = sorted[(sorted.size * 0.2).toInt()]; val loud = sorted[(sorted.size * 0.9).toInt().coerceAtMost(sorted.size - 1)]
        val thr = floor + (loud - floor) * 0.3
        val bin = FloatArray(energies.size) { if (energies[it] > thr) 1f else 0f }
        // smooth: close gaps shorter than 300 ms, drop blips shorter than 200 ms
        val out = bin.copyOf()
        var i = 0
        while (i < out.size) {
            if (out[i] == 0f) { var j = i; while (j < out.size && out[j] == 0f) j++; if (j - i <= 3 && i > 0 && j < out.size) for (k in i until j) out[k] = 1f; i = j } else i++
        }
        return out
    }

    /** Per-frame RMS energy from mono 16-bit PCM. */
    fun energies(pcm: ShortArray, sampleRate: Int): FloatArray {
        val per = sampleRate * FRAME_MS / 1000
        val n = pcm.size / per
        return FloatArray(n) { f -> var a = 0.0; for (i in f * per until (f + 1) * per) { val v = pcm[i].toDouble(); a += v * v }; sqrt(a / per).toFloat() }
    }
}
