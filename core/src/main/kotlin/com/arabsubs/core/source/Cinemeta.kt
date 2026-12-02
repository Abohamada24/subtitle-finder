package com.arabsubs.core.source

import com.arabsubs.core.model.MediaMatch
import com.arabsubs.core.model.MediaType
import com.arabsubs.core.util.Http
import com.arabsubs.core.util.TitleMatch
import java.net.URLEncoder
import org.json.JSONObject

/** Title -> IMDb id via the public Cinemeta catalog (no key). Anime appear as series/movies there. */
class Cinemeta(private val http: Http) {
    suspend fun resolve(title: String, type: MediaType): MediaMatch? {
        val kinds = when (type) { MediaType.MOVIE -> listOf("movie"); MediaType.SERIES -> listOf("series"); else -> listOf("series", "movie") }
        val all = mutableListOf<MediaMatch>()
        for (k in kinds) {
            runCatching {
                val j = JSONObject(http.getString("https://v3-cinemeta.strem.io/catalog/$k/top/search=${URLEncoder.encode(title, "UTF-8")}.json"))
                val metas = j.optJSONArray("metas") ?: return@runCatching
                for (i in 0 until metas.length()) {
                    val m = metas.getJSONObject(i)
                    val id = m.optString("imdb_id", m.optString("id"))
                    if (!id.startsWith("tt")) continue
                    val year = Regex("\\d{4}").find(m.optString("releaseInfo"))?.value?.toIntOrNull()
                    all += MediaMatch(id, m.optString("name"), year, if (k == "movie") MediaType.MOVIE else MediaType.SERIES)
                }
            }
        }
        return all.firstOrNull { TitleMatch.tokens(it.name) == TitleMatch.tokens(title) }
            ?: all.firstOrNull { TitleMatch.containsAll(it.name, title) } ?: all.firstOrNull()
    }
}
