package com.arabsubs.core.scan

/** Decides whether a subtitle file belongs to a video: same name, followed by a separator (so S01E1 never matches S01E10). */
object Sidecar {
    fun isFor(videoName: String, subName: String): Boolean {
        val base = videoName.substringBeforeLast('.').lowercase()
        val s = subName.lowercase()
        if (!s.startsWith(base)) return false
        val rest = s.substring(base.length)
        return rest.isEmpty() || !rest[0].isLetterOrDigit()
    }
}
