package com.arabsubs.core.model

enum class MediaType { ANY, MOVIE, SERIES, ANIME }

/** Where a source sits in the UI: general movie/series sites vs anime-specific sites. */
enum class SourceCategory { GENERAL, ANIME }

data class SearchQuery(
    val title: String,
    val type: MediaType = MediaType.ANY,
    val season: Int? = null,
    val episode: Int? = null,
    val year: Int? = null,
    val imdbId: String? = null,
    /** Language of the subtitles wanted. */
    val lang: Lang = Lang.ARABIC,
    /** Save the original zip/rar pack instead of one extracted file (used for results covering several episodes). */
    val keepPack: Boolean = false,
)

/** One subtitle offered by one source. */
data class SubtitleResult(
    val sourceId: String,
    val sourceName: String,
    val category: SourceCategory,
    val mediaTitle: String,
    val releaseName: String,
    val uploader: String?,
    val format: String?,
    /** Opaque, source-specific reference used by [com.arabsubs.core.source.SubtitleSource.download]. */
    val downloadRef: String,
    val pageUrl: String? = null,
    val language: String = "ar",
) {
    val key: String get() = "$sourceId|$downloadRef"
}

/** A subtitle file (already unzipped and decoded to UTF-8 bytes). */
data class DownloadedSubtitle(val fileName: String, val bytes: ByteArray, val text: String, val isArchive: Boolean = false)

enum class SourceState { OK, EMPTY, NEEDS_KEY, ERROR, TIMEOUT }

data class SourceReport(
    val sourceId: String,
    val sourceName: String,
    val state: SourceState,
    val count: Int,
    val millis: Long,
    val message: String? = null,
)

data class SearchOutcome(val results: List<SubtitleResult>, val reports: List<SourceReport>)

/** Movie/series identity resolved from a free-text title. */
data class MediaMatch(val imdbId: String, val name: String, val year: Int?, val type: MediaType)
