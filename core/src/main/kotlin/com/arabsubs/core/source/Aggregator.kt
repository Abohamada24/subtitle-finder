package com.arabsubs.core.source

import com.arabsubs.core.model.*
import com.arabsubs.core.util.Http
import com.arabsubs.core.util.Redact
import kotlinx.coroutines.*

object SourceRegistry {
    fun all(http: Http, keys: KeyProvider): List<SubtitleSource> = listOf(
        Subf2mSource(http), YtsSubsSource(http), OpenSubtitlesSource(http, keys), SubdlSource(http, keys),
        SubsourceSource(http, keys), WyzieSource(http, keys), AnimeToshoSource(http),
    )
}

/** Runs every enabled source concurrently; one source failing or timing out never affects the others. */
class SubtitleAggregator(
    private val sources: List<SubtitleSource>,
    private val cinemeta: Cinemeta,
    private val perSourceTimeoutMs: Long = 45_000,
) {
    /** Source ids that are off unless the user turns them on (slow, rarely useful). */
    val offByDefault: Set<String> get() = sources.filter { !it.enabledByDefault }.map { it.id }.toSet()

    /** [onPartial] is called after each source finishes with everything found so far, so the UI can show results as they arrive. */
    suspend fun search(query: SearchQuery, enabled: Set<String>? = null, onPartial: (List<SubtitleResult>, List<SourceReport>) -> Unit = { _, _ -> }): SearchOutcome = coroutineScope {
        val q = if (query.imdbId == null) {
            val m = runCatching { cinemeta.resolve(query.title, query.type) }.getOrNull()
            if (m != null) query.copy(imdbId = m.imdbId, year = query.year ?: m.year) else query
        } else query
        val partial = mutableListOf<Pair<List<SubtitleResult>, SourceReport>>()
        val jobs = sources.filter { if (enabled == null) it.enabledByDefault else it.id in enabled }.map { s ->
            async {
                val t0 = System.currentTimeMillis()
                fun ms() = System.currentTimeMillis() - t0
                val res = try {
                    val r = withTimeout(perSourceTimeoutMs) { s.search(q) }
                    r to SourceReport(s.id, s.name, if (r.isEmpty()) SourceState.EMPTY else SourceState.OK, r.size, ms())
                } catch (e: MissingApiKeyException) {
                    emptyList<SubtitleResult>() to SourceReport(s.id, s.name, SourceState.NEEDS_KEY, 0, ms(), e.message)
                } catch (e: TimeoutCancellationException) {
                    emptyList<SubtitleResult>() to SourceReport(s.id, s.name, SourceState.TIMEOUT, 0, ms(), "timeout")
                } catch (e: CancellationException) { throw e
                } catch (e: Throwable) {
                    emptyList<SubtitleResult>() to SourceReport(s.id, s.name, SourceState.ERROR, 0, ms(), Redact.text(e.message) ?: e.javaClass.simpleName)
                }
                synchronized(partial) { partial += res; onPartial(partial.flatMap { it.first }.distinctBy { it.key }, partial.map { it.second }) }
                res
            }
        }
        val done = jobs.awaitAll()
        SearchOutcome(done.flatMap { it.first }.distinctBy { it.key }, done.map { it.second })
    }

    suspend fun download(r: SubtitleResult, query: SearchQuery? = null): DownloadedSubtitle =
        (sources.firstOrNull { it.id == r.sourceId } ?: error("Unknown source ${r.sourceId}")).download(r, query)
}
