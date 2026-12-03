package com.arabsubs.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.arabsubs.core.model.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MainViewModel = hiltViewModel()) {
    var tab by remember { mutableIntStateOf(0) }
    val ui by vm.ui.collectAsState()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) { ui.message?.let { snack.showSnackbar(it); vm.dismissMessage() } }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Subtitle Finder") }, actions = { LanguageButton(vm) }) },
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Search, null) }, label = { Text("Search") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Star, null) }, label = { Text("Favorites") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Folder, null) }, label = { Text("Scan") })
                NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Sources") })
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) { 0 -> SearchScreen(vm); 1 -> FavoritesScreen(vm); 2 -> ScanScreen(); else -> SourcesScreen(vm) }
        }
    }
    ui.preview?.let { PreviewDialog(it, vm) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(vm: MainViewModel) {
    val ui by vm.ui.collectAsState()
    val favs by vm.favoriteKeys.collectAsState()
    val history by vm.history.collectAsState()
    val sugg by vm.suggestions.collectAsState()
    var title by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(MediaType.ANY) }
    var season by remember { mutableStateOf("") }
    var episode by remember { mutableStateOf("") }
    val go = { vm.search(title, type, season.toIntOrNull(), episode.toIntOrNull()) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        OutlinedTextField(title, { title = it; vm.onTyping(it) }, Modifier.fillMaxWidth(), label = { Text("Movie, series or anime title") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go() }),
            trailingIcon = { IconButton(onClick = { go() }) { Icon(Icons.Default.Search, "Search") } })
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MediaType.values().forEach { t -> FilterChip(type == t, { type = t }, { Text(t.name.lowercase().replaceFirstChar { it.uppercase() }) }) }
        }
        if (type == MediaType.SERIES || type == MediaType.ANIME) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(season, { season = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Season") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(episode, { episode = it.filter(Char::isDigit) }, Modifier.weight(1f), label = { Text("Episode") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        if (sugg.isNotEmpty()) LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(sugg, key = { it.imdbId }) { t ->
                ListItem(
                    leadingContent = { AsyncImage(t.poster, null, Modifier.size(width = 48.dp, height = 70.dp), contentScale = ContentScale.Crop) },
                    headlineContent = { Text(t.title + (t.year?.let { " ($it)" } ?: "")) },
                    supportingContent = { Text("${t.kind}  |  ${t.imdbId}" + (t.cast?.let { "\n$it" } ?: ""), maxLines = 3) },
                    modifier = Modifier.clickable { title = t.title; vm.searchImdb(t, type == MediaType.ANIME, season.toIntOrNull(), episode.toIntOrNull()) })
                HorizontalDivider()
            }
        } else {
        if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        if (!ui.searched && history.isNotEmpty()) {
            Text("Recent", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                history.take(6).forEach { h -> AssistChip({ title = h.query; type = MediaType.valueOf(h.type) }, { Text(h.query) }) }
            }
        }
        if (ui.reports.isNotEmpty()) SourceStatusRow(ui.reports)
        val filter by vm.filter.collectAsState()
        if (ui.results.isNotEmpty()) FilterBar(ui.results, filter, vm::setFilter)
        val shownResults = ui.results.filter { filter.matches(it) }
        if (ui.results.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ vm.selectAll() }) { Text("Select all") }
            if (ui.selected.isNotEmpty()) {
                TextButton({ vm.clearSelection() }) { Text("Clear") }
                Button({ vm.downloadSelected() }, enabled = ui.batch == null) { Text(ui.batch ?: "Download ${ui.selected.size} selected") }
            }
        }
        if (filter.active && ui.results.isNotEmpty()) Text("${shownResults.size} of ${ui.results.size} subtitles", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 4.dp))
        if (ui.searched && !ui.loading && ui.results.isNotEmpty() && shownResults.isEmpty()) Text("No subtitle matches these filters.", Modifier.padding(16.dp))
        if (ui.searched && !ui.loading && ui.results.isEmpty()) Text("No ${vm.lang.collectAsState().value.name} subtitles found.", Modifier.padding(16.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SourceCategory.values().forEach { cat ->
                val list = shownResults.filter { it.category == cat }
                if (list.isNotEmpty()) {
                    item { Text(if (cat == SourceCategory.ANIME) "Anime sites" else "Movies and series sites", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
                    items(list, key = { it.key }) { r -> ResultCard(r, favs.contains(r.key), ui.busyKey == r.key, vm, ui.selected.contains(r.key)) }
                }
            }
        }
        }
    }
}

/** Filter chips under the search box: type, season, episode, site, language, plus hearing-impaired and forced toggles. */
@Composable
fun FilterBar(results: List<SubtitleResult>, f: ResultFilter, onChange: (ResultFilter) -> Unit) {
    val o = remember(results, f.season) { FilterOptions.of(results, f) }
    Row(Modifier.horizontalScroll(rememberScrollState()).fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MenuChip("Type", f.format, o.formats.map { it to it }) { onChange(f.copy(format = it)) }
        if (o.seasons.isNotEmpty()) MenuChip("Season", f.season?.let { "S%02d".format(it) }, o.seasons.map { it.toString() to "Season $it" }) { onChange(f.copy(season = it?.toInt(), episode = null)) }
        if (o.episodes.isNotEmpty()) MenuChip("Episode", f.episode?.let { "E%02d".format(it) }, o.episodes.map { it.toString() to "Episode $it" }) { onChange(f.copy(episode = it?.toInt())) }
        MenuChip("Site", o.sources.firstOrNull { it.first == f.sourceId }?.second, o.sources) { onChange(f.copy(sourceId = it)) }
        MenuChip("Language", f.language?.let { Lang.get(it).name }, o.languages.map { it to Lang.get(it).label }) { onChange(f.copy(language = it)) }
        if (o.hasHearingImpaired || f.hearingImpaired) FilterChip(f.hearingImpaired, { onChange(f.copy(hearingImpaired = !f.hearingImpaired)) }, { Text("Hearing impaired") })
        if (o.hasForced || f.forced) FilterChip(f.forced, { onChange(f.copy(forced = !f.forced)) }, { Text("Forced") })
        if (f.active) AssistChip({ onChange(ResultFilter()) }, { Text("Clear filters") }, leadingIcon = { Icon(Icons.Default.Close, null, Modifier.size(16.dp)) })
    }
}

@Composable
private fun MenuChip(label: String, selected: String?, options: List<Pair<String, String>>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected != null, { open = true }, { Text(if (selected == null) label else "$label: $selected") },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) })
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Any") }, { onPick(null); open = false })
            options.forEach { (value, text) -> DropdownMenuItem({ Text(text) }, { onPick(value); open = false }) }
        }
    }
}

@Composable
fun SourceStatusRow(reports: List<SourceReport>) {
    Row(Modifier.horizontalScroll(rememberScrollState()).fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        reports.forEach { r ->
            val txt = when (r.state) { SourceState.OK -> "${r.sourceName}: ${r.count}"; SourceState.EMPTY -> "${r.sourceName}: 0"
                SourceState.NEEDS_KEY -> "${r.sourceName}: needs key"; SourceState.TIMEOUT -> "${r.sourceName}: timeout"; SourceState.ERROR -> "${r.sourceName}: down" }
            AssistChip({}, { Text(txt, style = MaterialTheme.typography.labelSmall) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultCard(r: SubtitleResult, fav: Boolean, busy: Boolean, vm: MainViewModel, selected: Boolean = false) {
    Card(onClick = { if (!busy) vm.download(r, saveNow = false) }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.Top) {
        Checkbox(selected, { vm.toggleSelect(r) })
        Column(Modifier.padding(12.dp).weight(1f)) {
            Text(r.mediaTitle, style = MaterialTheme.typography.titleMedium)
            // Release names are left-to-right Latin text, keep them LTR whatever the UI direction is.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(r.releaseName.ifBlank { "(no release name)" }, style = MaterialTheme.typography.bodySmall, maxLines = 3)
            }
            Text("${r.sourceName}  |  ${r.format?.uppercase() ?: "?"}  |  ${r.uploader ?: "unknown uploader"}", style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(Modifier.size(24.dp)) else {
                    TextButton({ vm.download(r, saveNow = true) }) { Icon(Icons.Default.Download, null); Spacer(Modifier.width(4.dp)); Text("Download") }
                    TextButton({ vm.download(r, saveNow = false) }) { Text("Preview") }
                }
                Spacer(Modifier.weight(1f))
                IconButton({ vm.toggleFavorite(r, fav) }) { Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, "Favorite") }
            }
        }
        }
    }
}

@Composable
fun PreviewDialog(p: PreviewUi, vm: MainViewModel) {
    val lines = remember(p) { p.file.text.lines().filter { it.isNotBlank() && !it.trim().all(Char::isDigit) }.take(14).joinToString("\n") }
    AlertDialog(onDismissRequest = { vm.closePreview() },
        title = { Text(p.file.fileName, maxLines = 2) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(lines, style = MaterialTheme.typography.bodySmall) } },
        confirmButton = { TextButton({ vm.saveFromPreview() }, enabled = p.savedTo == null) { Text(if (p.savedTo == null) "Save" else "Saved") } },
        dismissButton = { TextButton({ vm.closePreview() }) { Text("Close") } })
}

@Composable
fun FavoritesScreen(vm: MainViewModel) {
    val favs by vm.favorites.collectAsState()
    if (favs.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No favorites yet") }; return }
    val keys by vm.favoriteKeys.collectAsState()
    val busy by vm.ui.collectAsState()
    LazyColumn(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(favs, key = { it.key }) { f -> val r = vm.favoriteToResult(f); ResultCard(r, keys.contains(r.key), busy.busyKey == r.key, vm) }
    }
}

@Composable
fun SourcesScreen(vm: MainViewModel) {
    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Sources", style = MaterialTheme.typography.titleLarge)
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val upd by vm.update.collectAsState()
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            Text("Updates", style = MaterialTheme.typography.titleMedium)
            Text("Version ${com.arabsubs.app.BuildConfig.VERSION_NAME}. New versions are published as GitHub releases.", style = MaterialTheme.typography.bodySmall)
            upd.text?.let { Text(it, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button({ vm.checkForUpdates() }, enabled = !upd.checking) { Text(if (upd.checking) "Checking..." else "Check for updates") }
                TextButton({ ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(upd.url ?: com.arabsubs.core.source.UpdateChecker.RELEASES_PAGE))) }) { Text(if (upd.url != null && upd.text?.startsWith("New") == true) "Open release page" else "Releases") }
            }
        } }
        val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                vm.setFolder(uri.toString())
            }
        }
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            Text("Download folder", style = MaterialTheme.typography.titleMedium)
            Text(if (vm.folderSet()) "Custom folder selected" else "Default: Downloads/SubtitleFinder", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ picker.launch(null) }) { Text("Choose folder") }
                if (vm.folderSet()) TextButton({ vm.setFolder(null) }) { Text("Reset") }
            }
        } }
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            Text("Gemini (translation)", style = MaterialTheme.typography.titleMedium)
            Text("Free key from aistudio.google.com/apikey. Used by Scan > translate mode for natural translations into your chosen language. Without it, a lower quality Google endpoint is used.", style = MaterialTheme.typography.bodySmall)
            var gv by remember { mutableStateOf(vm.keys.get("gemini_api_key").orEmpty()) }
            OutlinedTextField(gv, { gv = it; vm.keys.set("gemini_api_key", it) }, Modifier.fillMaxWidth(), label = { Text("Gemini API key") }, singleLine = true)
        } }
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
            var on by remember { mutableStateOf(vm.keys.flag("src_animetosho")) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(on, { on = it; vm.keys.setFlag("src_animetosho", it) })
                Text("Search AnimeTosho (anime only)", style = MaterialTheme.typography.titleMedium)
            }
            Text("Off by default: it downloads big archive files per search and rarely has non-English tracks. Turn on when searching popular anime.", style = MaterialTheme.typography.bodySmall)
        } }
        Text("Sources that need a free API key stay off until you paste a key. Keys are stored only on this phone.", style = MaterialTheme.typography.bodySmall)
        vm.sources.forEach { s ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(s.name, style = MaterialTheme.typography.titleMedium)
                    Text(if (s.category == SourceCategory.ANIME) "Anime" else "Movies and series", style = MaterialTheme.typography.labelMedium)
                    s.apiKeyName?.let { k ->
                        var v by remember { mutableStateOf(vm.keys.get(k).orEmpty()) }
                        OutlinedTextField(v, { v = it; vm.keys.set(k, it) }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true)
                        if (k == "opensubtitles_api_key") {
                            var u by remember { mutableStateOf(vm.keys.get("opensubtitles_user").orEmpty()) }
                            var p by remember { mutableStateOf(vm.keys.get("opensubtitles_pass").orEmpty()) }
                            OutlinedTextField(u, { u = it; vm.keys.set("opensubtitles_user", it) }, Modifier.fillMaxWidth(), label = { Text("Username (more downloads per day)") }, singleLine = true)
                            OutlinedTextField(p, { p = it; vm.keys.set("opensubtitles_pass", it) }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                        }
                    } ?: Text("No key needed", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun ScanScreen(svm: ScanViewModel = hiltViewModel()) {
    val ui by svm.ui.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            svm.setFolder(uri)
        }
    }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Scan a folder of videos", style = MaterialTheme.typography.titleLarge)
        Text("Finds a subtitle in the language chosen at the top (the globe button) for each video, names it like the video (video.en.srt, video.fr.srt...) and saves it next to the video. Videos that already have a subtitle are skipped.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ picker.launch(null) }, enabled = !ui.running) { Text(if (ui.folder == null) "Choose folder" else "Change folder") }
            Button({ svm.start() }, enabled = ui.folder != null && !ui.running) { Text(if (ui.running) "Scanning..." else "Start scan") }
            if (ui.running) OutlinedButton({ svm.stop() }) { Text("Stop") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ScanMode.values().forEach { m -> FilterChip(ui.mode == m, { if (!ui.running) svm.setMode(m) }, { Text(m.label) }) }
        }
        if (ui.mode == ScanMode.ONLINE_THEN_MT || ui.mode == ScanMode.MT_ONLY) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(ui.verify, { svm.setVerify(it) }, enabled = !ui.running)
            Text("Check translation accuracy (names glossary + 2nd Gemini pass)", style = MaterialTheme.typography.labelLarge)
        }
        if (ui.mode == ScanMode.ONLINE || ui.mode == ScanMode.ONLINE_THEN_MT) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(ui.sync, { svm.setSync(it) }, enabled = !ui.running)
            Text("Fix timing of downloaded subtitles", style = MaterialTheme.typography.labelLarge)
        }
        if (ui.mode == ScanMode.SYNC_ONLY) Text("Fixes the timing of the subtitle that sits next to each video. It aligns to another subtitle file, else to a subtitle track inside the mkv, else to the video's audio. The original is kept; the fixed copy is saved as name.synced.srt.", style = MaterialTheme.typography.bodySmall)
        if (ui.mode == ScanMode.ONLINE_THEN_MT || ui.mode == ScanMode.MT_ONLY) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(ui.egyptian, { svm.setEgyptian(it) }, enabled = !ui.running)
            Text("Egyptian dialect (Arabic only, Gemini only)", style = MaterialTheme.typography.labelLarge)
        }
        if (ui.mode != ScanMode.ONLINE) Text("Translate mode reads the English (or first) text subtitle track inside .mkv videos and translates it to the chosen language with Gemini (free API key in Sources), falling back to a free Google endpoint if Gemini is over its limit or has no key. Result: video.<lang>.mt.srt (or .ass). Quality is machine quality.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Videos at once: ${ui.parallel}", style = MaterialTheme.typography.labelLarge)
            OutlinedButton({ svm.setParallel(ui.parallel - 1) }, enabled = !ui.running && ui.parallel > 1) { Text("-") }
            OutlinedButton({ svm.setParallel(ui.parallel + 1) }, enabled = !ui.running && ui.parallel < 6) { Text("+") }
        }
        ui.note?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
        if (ui.running) LinearProgressIndicator(Modifier.fillMaxWidth())
        val done = ui.items.count { it.status != ScanStatus.PENDING && it.status != ScanStatus.WORKING }
        if (ui.items.isNotEmpty()) Text("$done / ${ui.items.size}  |  found ${ui.items.count { it.status == ScanStatus.FOUND }}", style = MaterialTheme.typography.labelLarge)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ui.items) { it2 ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(10.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Text(it2.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2) }
                    val label = when (it2.status) { ScanStatus.FOUND -> "Found"; ScanStatus.NOT_FOUND -> "Not found"; ScanStatus.SKIPPED -> "Skipped"; ScanStatus.ERROR -> "Error"; ScanStatus.WORKING -> "Working"; else -> "Waiting" }
                    Text(label + if (it2.detail.isNotBlank()) ": " + it2.detail else "", style = MaterialTheme.typography.labelMedium)
                } }
            }
        }
    }
}

/** Globe button in the top bar: opens a searchable list of every language the app can search for and translate into. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageButton(vm: MainViewModel) {
    val lang by vm.lang.collectAsState()
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Icon(Icons.Default.Language, null); Spacer(Modifier.width(4.dp)); Text(lang.native) }
    if (open) {
        var q by remember { mutableStateOf("") }
        val shown = remember(q) { Lang.ALL.filter { q.isBlank() || it.name.contains(q, true) || it.native.contains(q, true) || it.code.equals(q, true) } }
        AlertDialog(onDismissRequest = { open = false },
            title = { Text("Subtitle language") },
            text = { Column {
                Text("Subtitles are searched in this language, and translations are made into it. ${Lang.ALL.size} languages.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 6.dp), label = { Text("Search language") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.code }) { l ->
                        ListItem(headlineContent = { Text(l.label) }, trailingContent = { if (l.code == lang.code) Icon(Icons.Default.Check, null) },
                            modifier = Modifier.clickable { vm.setLang(l); open = false })
                    }
                }
            } },
            confirmButton = { TextButton({ open = false }) { Text("Close") } })
    }
}
