package com.arabsubs.core.source

import com.arabsubs.core.model.*

/**
 * Strategy interface. To add a website: implement this, register it in [SourceRegistry].
 * A broken site must only ever break its own module: throw, never swallow, and the aggregator isolates it.
 */
interface SubtitleSource {
    val id: String
    val name: String
    val category: SourceCategory
    /** Name of the setting holding the API key, or null when the source needs no key. */
    val apiKeyName: String? get() = null
    /** False for slow or rarely useful sources: they only run when the user turns them on. */
    val enabledByDefault: Boolean get() = true
    /** Search; implementations must return ONLY subtitles in [SearchQuery.lang]. */
    suspend fun search(query: SearchQuery): List<SubtitleResult>
    /** Download and unpack one result into a single subtitle file. */
    suspend fun download(result: SubtitleResult, query: SearchQuery? = null): DownloadedSubtitle
}

class MissingApiKeyException(val keyName: String) : Exception("API key '$keyName' is not set")

/** Key store; Android implements it with DataStore, the harness with env vars. */
fun interface KeyProvider { fun get(name: String): String? }
