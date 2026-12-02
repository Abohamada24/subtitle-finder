package com.arabsubs.app.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arabsubs.app.data.KeyStore
import com.arabsubs.core.model.Lang
import com.arabsubs.app.data.AudioSpeech
import com.arabsubs.core.sync.SubSync
import com.arabsubs.core.sync.SubTimes
import com.arabsubs.core.sync.SyncResult
import com.arabsubs.core.translate.Glossary
import com.arabsubs.core.translate.Verifier
import com.arabsubs.core.embedded.EmbTrack
import com.arabsubs.core.embedded.MkvSubtitles
import com.arabsubs.core.translate.CueTranslator
import com.arabsubs.core.translate.GoogleFreeTranslator
import com.arabsubs.core.translate.GeminiTranslator
import com.arabsubs.core.translate.FallbackTranslator
import com.arabsubs.core.translate.SubtitleText
import com.arabsubs.core.scan.FilenameParser
import com.arabsubs.core.scan.Sidecar
import com.arabsubs.core.util.Redact
import com.arabsubs.core.util.SubtitleFiles
import com.arabsubs.core.scan.ScanEngine
import com.arabsubs.core.source.SubtitleAggregator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async

enum class ScanStatus { PENDING, WORKING, FOUND, NOT_FOUND, SKIPPED, ERROR }
data class ScanItem(val name: String, val status: ScanStatus, val detail: String = "")
enum class ScanMode(val label: String) { ONLINE("Online only"), ONLINE_THEN_MT("Online, else translate"), MT_ONLY("Translate embedded only"), SYNC_ONLY("Sync existing subtitles") }
data class ScanUi(val folder: String? = null, val running: Boolean = false, val items: List<ScanItem> = emptyList(), val note: String? = null, val mode: ScanMode = ScanMode.ONLINE_THEN_MT, val parallel: Int = 3, val egyptian: Boolean = false, val verify: Boolean = false, val sync: Boolean = false)

private class VideoRef(val dirDoc: Uri, val videoDoc: Uri, val name: String, val skip: Boolean, val sidecars: List<Pair<Uri, String>> = emptyList())

private class ChannelSource(val ch: java.nio.channels.FileChannel) : com.arabsubs.core.embedded.RandomSource {
    override val size get() = ch.size()
    override fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int = ch.read(java.nio.ByteBuffer.wrap(buf, off, len), pos)
}

object ScanScope { val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default) }

@HiltViewModel
class ScanViewModel @Inject constructor(
    @ApplicationContext private val ctx: Context,
    agg: SubtitleAggregator,
    private val keys: KeyStore,
) : ViewModel() {
    private val engine = ScanEngine(agg)
    private val _ui = MutableStateFlow(ScanUi(folder = keys.scanFolder(), egyptian = keys.egyptian(), verify = keys.flag("verify"), sync = keys.flag("sync")))
    val ui: StateFlow<ScanUi> = _ui
    /** The scan runs in an app-wide scope (plus a foreground service), so leaving the screen does not kill it. */
    private val scanScope get() = ScanScope.scope
    private val subExt = setOf("srt", "ass", "ssa", "vtt", "sub")

    fun setMode(m: ScanMode) = _ui.update { it.copy(mode = m) }
    fun setEgyptian(b: Boolean) { keys.setEgyptian(b); _ui.update { it.copy(egyptian = b) } }
    fun setVerify(b: Boolean) { keys.setFlag("verify", b); _ui.update { it.copy(verify = b) } }
    fun setSync(b: Boolean) { keys.setFlag("sync", b); _ui.update { it.copy(sync = b) } }
    fun setParallel(n: Int) = _ui.update { it.copy(parallel = n.coerceIn(1, 6)) }

    fun setFolder(uri: Uri) { keys.setScanFolder(uri.toString()); _ui.value = ScanUi(folder = uri.toString(), mode = _ui.value.mode, parallel = _ui.value.parallel, egyptian = _ui.value.egyptian, verify = _ui.value.verify, sync = _ui.value.sync) }

    private fun listDir(tree: Uri, docId: String): List<Triple<String, String, Boolean>> {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val out = mutableListOf<Triple<String, String, Boolean>>()
        ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
            while (c.moveToNext()) out += Triple(c.getString(0), c.getString(1), c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
        }
        return out
    }

    private fun collect(tree: Uri, docId: String, depth: Int, acc: MutableList<VideoRef>) {
        val kids = listDir(tree, docId)
        val subFiles = kids.filter { !it.third && it.second.substringAfterLast('.', "").lowercase() in subExt }
        val subs = subFiles.map { it.second.lowercase() }
        val dirDoc = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        for ((id, name, isDir) in kids) {
            if (isDir) { if (depth < 4) collect(tree, id, depth + 1, acc); continue }
            if (!FilenameParser.isVideo(name)) continue
            val mine = subFiles.filter { Sidecar.isFor(name, it.second) }
            acc += VideoRef(dirDoc, DocumentsContract.buildDocumentUriUsingTree(tree, id), name, mine.isNotEmpty(), mine.map { DocumentsContract.buildDocumentUriUsingTree(tree, it.first) to it.second })
        }
    }

    private var job: kotlinx.coroutines.Job? = null
    fun stop() { job?.cancel() }

    fun start() {
        val f = _ui.value.folder ?: return
        if (_ui.value.running) return
        val tree = Uri.parse(f)
        job = scanScope.launch {
            com.arabsubs.app.ScanService.start(ctx)
            try {
            _ui.update { it.copy(running = true, items = emptyList(), note = "Reading folder...") }
            val videos = mutableListOf<VideoRef>()
            runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { collect(tree, DocumentsContract.getTreeDocumentId(tree), 0, videos) } }
                .onFailure { e -> _ui.update { it.copy(running = false, note = "Cannot read folder: ${e.message}. Choose it again.") }; return@launch }
            val syncOnly = _ui.value.mode == ScanMode.SYNC_ONLY
            val skipFor = { v: VideoRef -> if (syncOnly) v.sidecars.isEmpty() else v.skip }
            _ui.update { it.copy(items = videos.map { v -> ScanItem(v.name, if (skipFor(v)) ScanStatus.SKIPPED else ScanStatus.PENDING, if (skipFor(v)) (if (syncOnly) "no subtitle next to it to sync" else "already has a subtitle") else "") }, note = if (videos.isEmpty()) "No video files found" else null) }
            val mode = _ui.value.mode
            val sem = kotlinx.coroutines.sync.Semaphore(_ui.value.parallel)
            kotlinx.coroutines.coroutineScope {
                videos.mapIndexed { i, v -> async(kotlinx.coroutines.Dispatchers.IO) {
                    if (skipFor(v)) return@async
                    sem.acquire()
                    try {
                        setItem(i, ScanStatus.WORKING, "starting...")
                        val res = runCatching { process(i, v, mode) }.getOrElse { ScanStatus.ERROR to (Redact.text(it.message) ?: "error") }
                        setItem(i, res.first, res.second)
                    } finally { sem.release() }
                } }.forEach { it.await() }
            }
            _ui.update { it.copy(running = false, note = "Done") }
            } catch (e: kotlinx.coroutines.CancellationException) { _ui.update { it.copy(running = false, note = "Stopped") }; throw e }
            finally { com.arabsubs.app.ScanService.stop(ctx) }
        }
    }

    private fun setItem(i: Int, s: ScanStatus, d: String) = _ui.update { u -> u.copy(items = u.items.mapIndexed { j, it -> if (j == i) it.copy(status = s, detail = d) else it }) }

    private fun createOut(v: VideoRef, outName: String, bytes: ByteArray) {
        val doc = DocumentsContract.createDocument(ctx.contentResolver, v.dirDoc, "application/octet-stream", outName) ?: error("cannot create $outName")
        ctx.contentResolver.openOutputStream(doc)!!.use { it.write(bytes) }
    }

    private suspend fun process(i: Int, v: VideoRef, mode: ScanMode): Pair<ScanStatus, String> {
        val base = v.name.substringBeforeLast('.')
        val tl = keys.targetLang()
        if (mode == ScanMode.SYNC_ONLY) {
            val target = v.sidecars.firstOrNull { val n = it.second.lowercase(); n.contains(".${tl.fileTag}.") || tl.iso3.any { c -> n.contains(".$c.") } || n.contains(tl.name.lowercase()) } ?: v.sidecars.first()
            val cs0 = ctx.contentResolver.openInputStream(target.first)!!.use { it.readBytes() }
            val (nt, note) = syncText(i, v, SubtitleFiles.decode(cs0, tl), target.second)
            if (nt == null) return ScanStatus.NOT_FOUND to "${target.second}: $note"
            val tb = target.second.substringBeforeLast('.'); val te = target.second.substringAfterLast('.', "srt")
            val outName = "$tb.synced.$te"
            createOut(v, outName, nt.toByteArray(Charsets.UTF_8))
            return ScanStatus.FOUND to "synced ($note): $outName"
        }
        var onlineNote = ""
        if (mode != ScanMode.MT_ONLY) {
            setItem(i, ScanStatus.WORKING, "searching online...")
            val parsed = FilenameParser.parse(v.name)
            val hit = if (parsed.title.isBlank()) null else engine.find(parsed, tl)
            if (hit != null) {
                val ext = hit.file.fileName.substringAfterLast('.', "srt").lowercase().takeIf { it in subExt } ?: "srt"
                val outName = "$base.${tl.fileTag}.$ext"
                var bytes = hit.file.bytes; var syncNote = ""
                if (_ui.value.sync && ext in setOf("srt", "ass", "ssa", "vtt")) {
                    val (nt, note) = syncText(i, v, SubtitleFiles.decode(bytes, tl), null)
                    bytes = (nt ?: SubtitleFiles.decode(bytes, tl)).toByteArray(Charsets.UTF_8); syncNote = " | sync: $note"
                }
                createOut(v, outName, bytes)
                return ScanStatus.FOUND to "${hit.result.sourceName}: $outName$syncNote"
            }
            if (mode == ScanMode.ONLINE) return ScanStatus.NOT_FOUND to (if (parsed.title.isBlank()) "could not read the title" else "no ${tl.name} subtitle found")
            onlineNote = "not found online; "
        }
        setItem(i, ScanStatus.WORKING, onlineNote + "reading embedded subtitles...")
        val tracks = ctx.contentResolver.openFileDescriptor(v.videoDoc, "r")!!.use { pfd ->
            java.io.FileInputStream(pfd.fileDescriptor).use { fis -> MkvSubtitles(ChannelSource(fis.channel)).extract() }
        }
        if (tracks.isEmpty()) return ScanStatus.NOT_FOUND to (onlineNote + "no embedded text subtitle (only .mkv is supported)")
        val isTarget = { t: EmbTrack -> t.lang.lowercase().let { l -> l in tl.iso3 || l.substringBefore('-') in tl.iso3 } }
        tracks.firstOrNull { isTarget(it) && it.cues.isNotEmpty() }?.let { t ->
            val cues = SubtitleText.fromTrack(t)
            val out = if (t.isAss) SubtitleText.toAss(t.header, cues, rtl = tl.rtl) else SubtitleText.toSrt(cues, rtl = tl.rtl)
            val name = "$base.${tl.fileTag}." + if (t.isAss) "ass" else "srt"
            createOut(v, name, out.toByteArray()); return ScanStatus.FOUND to "embedded ${tl.name} track extracted: $name"
        }
        val src = tracks.filter { it.cues.isNotEmpty() }.let { l -> l.firstOrNull { Lang.find(it.lang)?.code == "en" && tl.code != "en" && !it.name.contains("sign", true) } ?: l.firstOrNull { Lang.find(it.lang)?.code == "en" && tl.code != "en" } ?: l.firstOrNull { Lang.find(it.lang)?.code != tl.code && !it.name.contains("sign", true) } ?: l.firstOrNull() }
            ?: return ScanStatus.NOT_FOUND to "embedded subtitle track is empty"
        val cues = SubtitleText.fromTrack(src)
        val from = if (src.lang.length >= 2 && src.lang != "und") (Lang.find(src.lang)?.code ?: "auto") else "auto"
        val gKey = keys.get("gemini_api_key")
        val google = GoogleFreeTranslator(http)
        val gemini = gKey?.let { GeminiTranslator(it, egyptian = keys.egyptian(), target = tl, client = http, title = FilenameParser.parse(v.name).title.takeIf { t -> t.isNotBlank() }) }
        val chain = FallbackTranslator(listOfNotNull(gemini, google))
        val engineName = if (gemini != null) "Gemini" else "Google"
        val verifyOn = _ui.value.verify && gemini != null
        val series = FilenameParser.parse(v.name).title.let { if (it.isBlank()) it else "$it [${tl.code}]" }
        var glossary = ""
        if (verifyOn && series.isNotBlank()) {
            glossary = keys.glossary(series)
            if (glossary.isBlank()) {
                setItem(i, ScanStatus.WORKING, onlineNote + "building names glossary...")
                glossary = runCatching { Glossary.build(cues.map { it.text }, gemini!!::ask, target = tl) }.getOrDefault("")
                if (glossary.isNotBlank()) keys.setGlossary(series, glossary)
            }
            gemini!!.glossary = glossary
        }
        val cueTr = if (gemini != null) CueTranslator(chain, batchChars = 12000, parallel = 2, maxCues = 60) else CueTranslator(chain, parallel = 3)
        val tr = cueTr.translate(cues, from, tl.code) { d, n -> setItem(i, ScanStatus.WORKING, onlineNote + "translating ${d * 100 / n}% ($engineName, ${src.lang} track)") }
        var finalCues = tr; var verifyNote = ""
        if (verifyOn) {
            val vr = runCatching { Verifier(gemini!!::ask, egyptian = keys.egyptian(), glossary = { glossary }, title = FilenameParser.parse(v.name).title.takeIf { it.isNotBlank() }, target = tl).verify(tr, cues) { d, n -> setItem(i, ScanStatus.WORKING, onlineNote + "checking accuracy ${d * 100 / n}%") } }.getOrNull()
            if (vr != null) { finalCues = vr.cues; verifyNote = " | checked: ${vr.changed.size} of ${tr.size} lines corrected" + (if (vr.failedBatches > 0) ", ${vr.failedBatches} batches not checked" else "") }
            else verifyNote = " | accuracy check failed (quota?), unchecked"
        }
        val out = if (src.isAss) SubtitleText.toAss(src.header, finalCues, rtl = tl.rtl) else SubtitleText.toSrt(finalCues, rtl = tl.rtl)
        val name = "$base.${tl.fileTag}.mt." + if (src.isAss) "ass" else "srt"
        createOut(v, name, out.toByteArray())
        return ScanStatus.FOUND to "machine-translated from ${src.lang} (" + (if (gemini == null) "Google" else if (chain.usedFallback) "Gemini, partly Google fallback" else "Gemini" + if (keys.egyptian() && tl.code == "ar") ", Egyptian" else "") + "): $name$verifyNote"
    }
    private val http = okhttp3.OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(90)).build()


    /** Returns (new text or null if unchanged, note). Reference order: another subtitle next to the video, a subtitle track inside the mkv, then the audio. */
    private suspend fun syncText(i: Int, v: VideoRef, text: String, excludeName: String?): Pair<String?, String> {
        val sub = SubTimes.intervals(text)
        if (sub.size < 20) return null to "too few cues to sync"
        fun finish(r: SyncResult?, what: String, minScore: Double): Pair<String?, String> {
            if (r == null) return null to "could not sync ($what)"
            if (r.score < minScore) return null to "no confident match with $what (score ${"%.2f".format(r.score)}), left as is"
            if (r.map.scale == 1.0 && kotlin.math.abs(r.map.offsetMs) < 150) return null to "already in sync with $what"
            return SubTimes.remap(text, r.map) to "$what: ${r.note}"
        }
        // 1) another subtitle file next to the video (not the one being fixed, not already a fixed/translated copy)
        setItem(i, ScanStatus.WORKING, "syncing: looking for a reference subtitle...")
        val other = v.sidecars.filter { it.second != excludeName && !it.second.lowercase().let { n -> n.contains(".synced.") || n.contains(".mt.") || n.contains(".${keys.targetLang().fileTag}.") } }
        for ((uri, name) in other) {
            val iv = runCatching { SubTimes.intervals(SubtitleFiles.decode(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }, keys.targetLang())) }.getOrDefault(emptyList())
            if (iv.size >= 20) return finish(SubSync.alignSubs(iv, sub), "subtitle $name", 0.2)
        }
        // 2) subtitle track embedded in the mkv (its timing is the video's own)
        val emb = runCatching { ctx.contentResolver.openFileDescriptor(v.videoDoc, "r")!!.use { pfd -> java.io.FileInputStream(pfd.fileDescriptor).use { MkvSubtitles(ChannelSource(it.channel)).extract() } } }.getOrDefault(emptyList())
            .filter { it.cues.size >= 20 }.maxByOrNull { it.cues.size }
        if (emb != null) return finish(SubSync.alignSubs(emb.cues.map { longArrayOf(it.startMs, it.endMs) }, sub), "embedded ${emb.lang} subtitle", 0.2)
        // 3) the audio itself
        setItem(i, ScanStatus.WORKING, "syncing: listening to the audio...")
        val dur = AudioSpeech.durationMs(ctx, v.videoDoc) ?: return null to "no readable audio track, not synced"
        val wins = mutableListOf<Pair<Long, FloatArray>>()
        if (dur <= 25 * 60_000L) AudioSpeech.window(ctx, v.videoDoc, 0, minOf(dur, 20 * 60_000L))?.let { wins += 0L to it }
        else {
            AudioSpeech.window(ctx, v.videoDoc, 3 * 60_000L, 12 * 60_000L)?.let { wins += 3 * 60_000L to it }
            setItem(i, ScanStatus.WORKING, "syncing: listening to the audio (2/2)...")
            val b = minOf((dur * 0.6).toLong(), dur - 13 * 60_000L)
            AudioSpeech.window(ctx, v.videoDoc, b, 12 * 60_000L)?.let { wins += b to it }
        }
        if (wins.isEmpty()) return null to "could not decode the audio on this phone, not synced"
        return finish(SubSync.alignAudio(sub, wins), "video audio", 0.1)
    }
}
