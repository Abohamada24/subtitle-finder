package com.arabsubs.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arabsubs.app.data.*
import com.arabsubs.core.model.*
import com.arabsubs.core.source.SubtitleAggregator
import com.arabsubs.core.source.SubtitleSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SearchUi(
    val loading: Boolean = false,
    val results: List<SubtitleResult> = emptyList(),
    val reports: List<SourceReport> = emptyList(),
    val searched: Boolean = false,
    val message: String? = null,
    val preview: PreviewUi? = null,
    val busyKey: String? = null,
    val selected: Set<String> = emptySet(),
    val batch: String? = null,
)
data class PreviewUi(val result: SubtitleResult, val file: DownloadedSubtitle, val savedTo: String?)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val agg: SubtitleAggregator,
    val sources: List<@JvmSuppressWildcards SubtitleSource>,
    private val dao: AppDao,
    private val saver: SubtitleSaver,
    private val imdb: com.arabsubs.core.source.ImdbSuggest,
    private val updates: com.arabsubs.core.source.UpdateChecker,
    val keys: KeyStore,
) : ViewModel() {
    private val _ui = MutableStateFlow(SearchUi())
    val ui: StateFlow<SearchUi> = _ui
    val history = dao.history().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val favorites = dao.favorites().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val favoriteKeys = dao.favoriteKeys().map { it.toSet() }.stateIn(viewModelScope, SharingStarted.Lazily, emptySet())
    private var lastQuery: SearchQuery? = null
    private val _lang = MutableStateFlow(keys.targetLang())
    val lang: StateFlow<Lang> = _lang
    fun setLang(l: Lang) { keys.setTargetLang(l); _lang.value = l; _ui.value = SearchUi() }
    private val _sugg = MutableStateFlow<List<com.arabsubs.core.source.ImdbTitle>>(emptyList())
    val suggestions: StateFlow<List<com.arabsubs.core.source.ImdbTitle>> = _sugg
    private var suggJob: kotlinx.coroutines.Job? = null
    private var searchJob: kotlinx.coroutines.Job? = null

    fun onTyping(text: String) {
        suggJob?.cancel()
        if (text.trim().length < 2) { _sugg.value = emptyList(); return }
        suggJob = viewModelScope.launch {
            kotlinx.coroutines.delay(350)
            _sugg.value = runCatching { imdb.suggest(text) }.getOrDefault(emptyList())
        }
    }

    /** Search by an exact IMDb title picked from the suggestions. */
    fun searchImdb(t: com.arabsubs.core.source.ImdbTitle, animeHint: Boolean, season: Int?, episode: Int?) {
        _sugg.value = emptyList()
        val type = if (animeHint && t.type == MediaType.SERIES) MediaType.ANIME else t.type
        val isMovie = t.type == MediaType.MOVIE
        val q = SearchQuery(t.title, type, season.takeIf { !isMovie }, episode.takeIf { !isMovie }, t.year, t.imdbId)
        runSearch(q)
    }

    fun search(title: String, type: MediaType, season: Int?, episode: Int?) {
        if (title.isBlank()) return
        val q = SearchQuery(title.trim(), type, season.takeIf { type != MediaType.MOVIE }, episode.takeIf { type != MediaType.MOVIE })
        _sugg.value = emptyList()
        runSearch(q)
    }

    private fun enabledSources(): Set<String> = sources.filter { it.enabledByDefault || keys.flag("src_" + it.id) }.map { it.id }.toSet()

    private fun runSearch(q0: SearchQuery) {
        val q = q0.copy(lang = _lang.value)
        _filter.value = ResultFilter()
        suggJob?.cancel(); _sugg.value = emptyList()
        searchJob?.cancel()
        lastQuery = q
        val type = q.type
        searchJob = viewModelScope.launch {
            _ui.value = SearchUi(loading = true)
            dao.upsert(HistoryEntity(q.title, type.name, q.season, q.episode, System.currentTimeMillis()))
            val out = runCatching { agg.search(q, enabledSources()) { res, rep -> _ui.update { u -> if (u.loading) u.copy(results = res, reports = rep) else u } } }
            _ui.value = out.fold(
                { SearchUi(results = it.results, reports = it.reports, searched = true) },
                { SearchUi(searched = true, message = com.arabsubs.core.util.Redact.text(it.message)) },
            )
        }
    }

    fun download(r: SubtitleResult, saveNow: Boolean) {
        viewModelScope.launch {
            _ui.update { it.copy(busyKey = r.key, message = null) }
            runCatching {
                val f = agg.download(r, dlQuery(r))
                val where = if (saveNow) saver.save(f) else null
                PreviewUi(r, f, where)
            }.onSuccess { p -> _ui.update { it.copy(busyKey = null, preview = p, message = p.savedTo?.let { s -> "Saved: $s" }) } }
                .onFailure { e -> _ui.update { it.copy(busyKey = null, message = "Download failed: ${com.arabsubs.core.util.Redact.text(e.message)}") } }
        }
    }

    /** Query for downloading [r]: results covering several episodes are saved as the original zip/rar pack. */
    private fun dlQuery(r: SubtitleResult): SearchQuery? {
        val q = queryFor(r)
        if (!com.arabsubs.core.util.TitleMatch.isMultiEpisode(r.releaseName)) return q
        return (q ?: SearchQuery(r.mediaTitle, lang = Lang.get(r.language))).copy(keepPack = true)
    }

    /** The current search's query only applies to results of that search; a favorite (or older result) gets season/episode from its own release name. */
    private fun queryFor(r: SubtitleResult): SearchQuery? {
        if (_ui.value.results.any { it.key == r.key }) return lastQuery
        val p = com.arabsubs.core.scan.FilenameParser.parse(r.releaseName.ifBlank { r.mediaTitle })
        return if (p.episode != null) SearchQuery(p.title.ifBlank { r.mediaTitle }, MediaType.SERIES, p.season ?: 1, p.episode, lang = Lang.get(r.language)) else null
    }

    fun toggleSelect(r: SubtitleResult) = _ui.update { it.copy(selected = if (r.key in it.selected) it.selected - r.key else it.selected + r.key) }
    fun clearSelection() = _ui.update { it.copy(selected = emptySet()) }
    /** Result of "Check for updates": text to show and the release page to open (null until checked). */
    data class UpdateUi(val checking: Boolean = false, val text: String? = null, val url: String? = null)
    private val _update = MutableStateFlow(UpdateUi())
    val update: StateFlow<UpdateUi> = _update
    fun checkForUpdates() {
        if (_update.value.checking) return
        _update.value = UpdateUi(checking = true)
        viewModelScope.launch {
            val installed = com.arabsubs.app.BuildConfig.VERSION_CODE
            _update.value = runCatching { updates.latest() }.fold(
                { r -> when {
                    r == null -> UpdateUi(text = "No release found yet.", url = com.arabsubs.core.source.UpdateChecker.RELEASES_PAGE)
                    com.arabsubs.core.source.UpdateChecker.isNewer(r, installed) -> UpdateUi(text = "New version ${r.tag} is available (you have v$installed).", url = r.url)
                    else -> UpdateUi(text = "You have the latest version (v$installed).", url = r.url)
                } },
                { UpdateUi(text = "Could not check: ${com.arabsubs.core.util.Redact.text(it.message) ?: "no connection"}", url = com.arabsubs.core.source.UpdateChecker.RELEASES_PAGE) },
            )
        }
    }
    private val _filter = MutableStateFlow(ResultFilter())
    val filter: StateFlow<ResultFilter> = _filter
    fun setFilter(f: ResultFilter) { _filter.value = f }
    fun selectAll() = _ui.update { u -> u.copy(selected = u.results.filter { _filter.value.matches(it) }.map { it.key }.toSet()) }
    fun setFolder(uri: String?) { keys.setFolder(uri); _ui.update { it.copy(message = if (uri == null) "Folder reset: Downloads/SubtitleFinder" else "Download folder saved") } }
    fun folderSet() = keys.folder() != null

    fun downloadSelected() {
        val picks = _ui.value.results.filter { it.key in _ui.value.selected }
        if (picks.isEmpty()) return
        viewModelScope.launch {
            var ok = 0; var fail = 0
            picks.forEachIndexed { i, r ->
                _ui.update { it.copy(batch = "Downloading ${i + 1}/${picks.size}") }
                runCatching { saver.save(agg.download(r, dlQuery(r))) }.onSuccess { ok++ }.onFailure { fail++ }
            }
            _ui.update { it.copy(batch = null, selected = emptySet(), message = "Saved $ok of ${picks.size}" + if (fail > 0) " ($fail failed)" else "") }
        }
    }

    fun saveFromPreview() {
        val p = _ui.value.preview ?: return
        viewModelScope.launch {
            runCatching { saver.save(p.file) }
                .onSuccess { s -> _ui.update { it.copy(preview = p.copy(savedTo = s), message = "Saved: $s") } }
                .onFailure { e -> _ui.update { it.copy(message = "Save failed: ${com.arabsubs.core.util.Redact.text(e.message)}") } }
        }
    }

    fun closePreview() = _ui.update { it.copy(preview = null) }
    fun dismissMessage() = _ui.update { it.copy(message = null) }

    fun toggleFavorite(r: SubtitleResult, isFav: Boolean) = viewModelScope.launch {
        if (isFav) dao.removeFavorite(r.key) else
            dao.upsert(FavoriteEntity(r.key, r.sourceId, r.sourceName, r.mediaTitle, r.releaseName, r.uploader, r.format, r.downloadRef, System.currentTimeMillis(), r.language))
    }

    fun favoriteToResult(f: FavoriteEntity) = SubtitleResult(f.sourceId, f.sourceName,
        sources.firstOrNull { it.id == f.sourceId }?.category ?: SourceCategory.GENERAL, f.mediaTitle, f.releaseName, f.uploader, f.format, f.downloadRef, language = f.language)
}
