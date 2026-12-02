package com.arabsubs.core.source

import com.arabsubs.core.model.MediaType
import com.arabsubs.core.util.Http
import java.net.URLEncoder
import org.json.JSONObject

data class ImdbTitle(val imdbId: String, val title: String, val year: Int?, val kind: String, val type: MediaType, val poster: String?, val cast: String?)

/** Keyless IMDb autocomplete (v3.sg.media-imdb.com/suggestion). Lets the user pick the exact title. */
class ImdbSuggest(private val http: Http) {
    suspend fun suggest(text: String): List<ImdbTitle> {
        val q = text.trim().lowercase().filter { it.isLetterOrDigit() || it == ' ' }.trim()
        if (q.length < 2) return emptyList()
        val first = q.first().let { if (it.isLetter()) it else '_' }
        val j = JSONObject(http.getString("https://v3.sg.media-imdb.com/suggestion/$first/${URLEncoder.encode(q, "UTF-8").replace("+", "%20")}.json"))
        val d = j.optJSONArray("d") ?: return emptyList()
        val out = mutableListOf<ImdbTitle>()
        for (i in 0 until d.length()) {
            val o = d.getJSONObject(i)
            val id = o.optString("id"); if (!id.startsWith("tt")) continue
            val qid = o.optString("qid")
            val type = when (qid) { "movie", "tvMovie", "video" -> MediaType.MOVIE; "tvSeries", "tvMiniSeries" -> MediaType.SERIES; else -> continue }
            out += ImdbTitle(id, o.optString("l"), o.optInt("y").takeIf { it > 0 }, o.optString("q", qid), type,
                o.optJSONObject("i")?.optString("imageUrl")?.takeIf { it.isNotBlank() }, o.optString("s").takeIf { it.isNotBlank() })
        }
        return out
    }
}
