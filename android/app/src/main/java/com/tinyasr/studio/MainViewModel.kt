package com.tinyasr.studio

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class UiState(
    val prefs: AppPrefs = AppPrefs(),
    val inputMode: String = "url", // "url" or "file"
    val urlText: String = "",
    val selectedUri: Uri? = null,
    val selectedName: String = "",
    val mediaUri: Uri? = null,
    val mediaTitle: String = "",
    val languages: List<LangStatus> = emptyList(),
    val translateLanguages: List<TranslateLangItem> = emptyList(),
    val cues: List<Cue> = emptyList(),
    val stats: TranscribeStats? = null,
    val busy: Boolean = false,
    val progressPct: Float = 0f,
    val statusMsg: String = "",
    val isError: Boolean = false,
    val trStatus: String = "",
    val trIsError: Boolean = false,
    val exportVariant: String = "original",
    val searchQuery: String = "",
    val subDisplayMode: SubDisplayMode = SubDisplayMode.BOTH,
    val subFontSp: Float = 17f,
    val isFullscreen: Boolean = false,
    val aiPanelOpen: Boolean = false,
    val editingCue: Cue? = null,
    val toast: String? = null,
    val appVersion: String = "0.3.0",
    val availableUpdate: AppUpdateInfo? = null,
    val updateDismissed: Boolean = false,
    val checkingUpdate: Boolean = false,
    val updatingApp: Boolean = false,
    val updateProgressPct: Float = 0f,
    val updateStatusText: String = "",
    val downloadedApkPath: String? = null,
    val waitingInstallPermission: Boolean = false,
    val projects: List<ProjectSummary> = emptyList(),
    val activeProjectId: String? = null,
    val availableFonts: List<SubFontOption> = emptyList()
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefsStore = PrefsStore(app)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val modelsDir: File = File(app.filesDir, "models").apply { mkdirs() }
    private val trModelsDir: File = File(app.filesDir, "translate_models").apply { mkdirs() }

    private val _state = MutableStateFlow(
        UiState(
            prefs = prefsStore.load(),
            appVersion = AppUpdater.currentVersionName(app)
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    private val updateCancelled = AtomicBoolean(false)
    private var userCancelledUpdate = false
    private var pendingAutoUpdate = false

    init {
        viewModelScope.launch(Dispatchers.IO) {
            AppUpdater.cleanupOldApks(app)
            val fonts = ProjectStore.listFonts(app)
            val summaries = ProjectStore.listSummaries(app)
            _state.update { it.copy(availableFonts = fonts, projects = summaries) }
            val lastId = _state.value.prefs.lastProjectId
            if (lastId.isNotBlank()) {
                val restored = ProjectStore.load(app, lastId)
                if (restored != null) applyRestoredProject(restored, silent = true)
            }
            loadCatalogs()
        }
        viewModelScope.launch(Dispatchers.IO) {
            delay(1800L)
            checkForAppUpdate(manual = false)
        }
    }

    private fun normalizeMediaPath(uri: Uri): String =
        if (uri.scheme == "file") (uri.path ?: uri.toString()) else uri.toString()

    private fun resolveMediaUri(mp: String?): Uri? {
        val raw = mp?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return when {
            raw.startsWith("content://") -> Uri.parse(raw)
            raw.startsWith("file://") -> Uri.parse(raw).path?.let { File(it) }?.takeIf { it.isFile }?.let { Uri.fromFile(it) }
            else -> File(raw).takeIf { it.isFile }?.let { Uri.fromFile(it) }
        }
    }

    private fun applyRestoredProject(proj: ProjectData, silent: Boolean) {
        val str = stringsFor(_state.value.prefs.uiLang)
        val uri = resolveMediaUri(proj.mediaPath)
        val hasTr = proj.cues.any { !it.translation.isNullOrBlank() }
        updatePrefs {
            it.copy(
                lastProjectId = proj.id,
                subFontKey = proj.subFontKey,
                subBold = proj.subBold,
                subColorHex = proj.subColorHex,
                subBgOpacity = proj.subBgOpacity
            )
        }
        _state.update {
            it.copy(
                activeProjectId = proj.id,
                inputMode = proj.inputMode.ifBlank { "url" },
                urlText = proj.urlText,
                selectedUri = uri,
                selectedName = proj.mediaTitle,
                mediaUri = uri,
                mediaTitle = proj.mediaTitle,
                cues = proj.cues,
                stats = proj.stats,
                exportVariant = if (hasTr) "translated" else "original",
                trStatus = proj.trStatus,
                trIsError = false,
                progressPct = if (proj.cues.isNotEmpty()) 100f else 0f,
                statusMsg = if (proj.cues.isNotEmpty()) "${str.projectRestored}: ${proj.name}" else it.statusMsg,
                toast = if (!silent) "${str.projectRestored}: ${proj.name}" else it.toast
            )
        }
    }

    private fun persistActiveProject(
        forceId: String? = null,
        nameOverride: String? = null,
        mediaPathOverride: String? = null,
        cuesOverride: List<Cue>? = null,
        statsOverride: TranscribeStats? = null,
        trStatusOverride: String? = null
    ) {
        val ctx = getApplication<Application>()
        val st = _state.value
        val pid = forceId ?: st.activeProjectId ?: ProjectStore.newProjectId()
        val mediaStr = mediaPathOverride ?: st.mediaUri?.let { normalizeMediaPath(it) }
        val proj = ProjectData(
            id = pid,
            name = nameOverride ?: st.stats?.title ?: st.mediaTitle.ifBlank { st.urlText },
            inputMode = st.inputMode,
            urlText = st.urlText,
            mediaPath = mediaStr,
            mediaTitle = st.mediaTitle,
            stats = statsOverride ?: st.stats,
            cues = cuesOverride ?: st.cues,
            translateLang = st.prefs.translateLang,
            trStatus = trStatusOverride ?: st.trStatus,
            subFontKey = st.prefs.subFontKey,
            subBold = st.prefs.subBold,
            subColorHex = st.prefs.subColorHex,
            subBgOpacity = st.prefs.subBgOpacity
        )
        val summary = ProjectStore.save(ctx, proj) ?: return
        val list = ProjectStore.listSummaries(ctx)
        updatePrefs { it.copy(lastProjectId = summary.id) }
        _state.update { it.copy(activeProjectId = summary.id, projects = list) }
    }

    fun newProject() {
        val str = stringsFor(_state.value.prefs.uiLang)
        updatePrefs { it.copy(lastProjectId = "") }
        _state.update {
            it.copy(
                activeProjectId = null,
                inputMode = "url",
                urlText = "",
                selectedUri = null,
                selectedName = "",
                mediaUri = null,
                mediaTitle = "",
                cues = emptyList(),
                stats = null,
                trStatus = "",
                trIsError = false,
                progressPct = 0f,
                statusMsg = str.ready,
                isError = false,
                searchQuery = "",
                exportVariant = "original"
            )
        }
    }

    fun openProject(id: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = ProjectStore.load(ctx, id) ?: return@launch
            applyRestoredProject(loaded, silent = false)
        }
    }

    fun deleteProject(id: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            ProjectStore.delete(ctx, id)
            val list = ProjectStore.listSummaries(ctx)
            val wasActive = _state.value.activeProjectId == id
            if (wasActive) {
                newProject()
            }
            _state.update { it.copy(projects = list) }
        }
    }

    fun renameProject(id: String, newName: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            ProjectStore.rename(ctx, id, newName)
            val list = ProjectStore.listSummaries(ctx)
            _state.update { it.copy(projects = list) }
        }
    }

    fun importFont(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val opt = ProjectStore.importFontFromUri(ctx, uri)
            if (opt != null) {
                val fonts = ProjectStore.listFonts(ctx)
                updatePrefs { it.copy(subFontKey = opt.key) }
                _state.update { it.copy(availableFonts = fonts, toast = "Font: ${opt.label}") }
                if (_state.value.activeProjectId != null) {
                    persistActiveProject()
                }
            } else {
                _state.update { it.copy(toast = "Unsupported font (use .ttf/.otf)") }
            }
        }
    }

    fun checkForAppUpdate(manual: Boolean) {
        if (_state.value.checkingUpdate || _state.value.updatingApp) return
        val ctx = getApplication<Application>()
        val str = stringsFor(_state.value.prefs.uiLang)
        _state.update {
            it.copy(
                checkingUpdate = true,
                toast = if (manual) str.checkingUpdates else it.toast
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val info = AppUpdater.checkForUpdate(ctx)
                _state.update { st ->
                    if (info != null) {
                        st.copy(
                            checkingUpdate = false,
                            availableUpdate = info,
                            updateDismissed = false,
                            downloadedApkPath = null,
                            waitingInstallPermission = false,
                            toast = "${str.updateAvailable}: ${info.tagName}"
                        )
                    } else {
                        st.copy(
                            checkingUpdate = false,
                            toast = if (manual) "${str.upToDate} (v${st.appVersion})" else st.toast
                        )
                    }
                }
                if (info != null && _state.value.prefs.autoUpdate && !userCancelledUpdate) {
                    if (!_state.value.busy) {
                        _state.update { it.copy(toast = "${str.autoUpdating} (${info.tagName})") }
                        startAppUpdate(fromAuto = true)
                    } else {
                        pendingAutoUpdate = true
                    }
                }
            } catch (e: Throwable) {
                Log.w("TinyAsrVM", "Update check failed", e)
                _state.update {
                    it.copy(
                        checkingUpdate = false,
                        toast = if (manual) (e.message ?: "Update check failed") else it.toast
                    )
                }
            }
        }
    }

    fun dismissUpdateBanner() {
        _state.update { it.copy(updateDismissed = true) }
    }

    fun cancelAppUpdate() {
        userCancelledUpdate = true
        pendingAutoUpdate = false
        updateCancelled.set(true)
        _state.update { it.copy(updatingApp = false, updateStatusText = "", updateProgressPct = 0f) }
    }

    private fun maybeTriggerPendingAutoUpdate() {
        val st = _state.value
        if (pendingAutoUpdate && !st.busy && !st.updatingApp && !userCancelledUpdate && st.prefs.autoUpdate && st.availableUpdate != null) {
            pendingAutoUpdate = false
            startAppUpdate(fromAuto = true)
        }
    }

    fun startAppUpdate(fromAuto: Boolean = false) {
        if (!fromAuto) userCancelledUpdate = false
        val st = _state.value
        val info = st.availableUpdate ?: return
        if (st.updatingApp) return
        val ctx = getApplication<Application>()
        val str = stringsFor(st.prefs.uiLang)

        val existing = st.downloadedApkPath?.let { File(it) }
        if (existing != null && existing.isFile && existing.length() > 10_000_000L) {
            triggerInstall(existing)
            return
        }

        updateCancelled.set(false)
        _state.update {
            it.copy(
                updatingApp = true,
                updateProgressPct = 0f,
                updateStatusText = str.downloadingUpdate
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val apkFile = AppUpdater.downloadApk(
                    ctx,
                    info,
                    isCancelled = { updateCancelled.get() }
                ) { pct, downloaded, total ->
                    val dlMb = "%.1f".format(downloaded / (1024f * 1024f))
                    val totMb = if (total > 0) "%.1f".format(total / (1024f * 1024f)) else "?"
                    _state.update {
                        it.copy(
                            updateProgressPct = pct,
                            updateStatusText = "$dlMb / $totMb MB (${pct.toInt()}%)"
                        )
                    }
                }
                _state.update {
                    it.copy(
                        updatingApp = false,
                        updateProgressPct = 100f,
                        downloadedApkPath = apkFile.absolutePath,
                        updateStatusText = str.installUpdate
                    )
                }
                triggerInstall(apkFile)
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(updatingApp = false, updateProgressPct = 0f, updateStatusText = "")
                }
            } catch (e: Throwable) {
                Log.e("TinyAsrVM", "APK download failed", e)
                _state.update {
                    it.copy(
                        updatingApp = false,
                        updateProgressPct = 0f,
                        updateStatusText = "",
                        toast = e.message ?: "Update download failed"
                    )
                }
            }
        }
    }

    private fun triggerInstall(apkFile: File) {
        val ctx = getApplication<Application>()
        val str = stringsFor(_state.value.prefs.uiLang)
        try {
            if (AppUpdater.canInstallApks(ctx)) {
                _state.update { it.copy(waitingInstallPermission = false) }
                AppUpdater.launchApkInstaller(ctx, apkFile)
            } else {
                _state.update {
                    it.copy(
                        waitingInstallPermission = true,
                        toast = str.allowInstallHint
                    )
                }
                AppUpdater.openInstallPermissionSettings(ctx)
            }
        } catch (e: Throwable) {
            Log.e("TinyAsrVM", "launchApkInstaller failed", e)
            _state.update { it.copy(toast = e.message ?: "Failed to open installer") }
        }
    }

    fun onAppResumed() {
        val st = _state.value
        if (!st.waitingInstallPermission) return
        val path = st.downloadedApkPath ?: return
        val file = File(path)
        if (file.isFile && AppUpdater.canInstallApks(getApplication())) {
            triggerInstall(file)
        }
    }

    private fun loadCatalogs() {
        try {
            val langRaw = NativeBridge.nativeLanguageCatalog(modelsDir.absolutePath)
            val langEnv = json.decodeFromString<Envelope<List<LangStatus>>>(langRaw)
            val trRaw = NativeBridge.nativeTranslateCatalog()
            val trEnv = json.decodeFromString<Envelope<List<TranslateLangItem>>>(trRaw)
            _state.update {
                it.copy(
                    languages = langEnv.data.orEmpty(),
                    translateLanguages = trEnv.data.orEmpty(),
                    statusMsg = stringsFor(it.prefs.uiLang).ready
                )
            }
        } catch (e: Throwable) {
            _state.update {
                it.copy(
                    statusMsg = "Native library error: ${e.message}",
                    isError = true
                )
            }
        }
    }

    fun updatePrefs(transform: (AppPrefs) -> AppPrefs) {
        val updated = transform(_state.value.prefs)
        prefsStore.save(updated)
        _state.update { it.copy(prefs = updated) }
    }

    fun updateSubStyle(transform: (AppPrefs) -> AppPrefs) {
        updatePrefs(transform)
        if (_state.value.activeProjectId != null) {
            viewModelScope.launch(Dispatchers.IO) { persistActiveProject() }
        }
    }

    fun setInputMode(mode: String) = _state.update { it.copy(inputMode = mode) }
    fun setUrlText(url: String) = _state.update { it.copy(urlText = url) }
    fun setSearchQuery(q: String) = _state.update { it.copy(searchQuery = q) }
    fun setExportVariant(v: String) = _state.update { it.copy(exportVariant = v) }
    fun setSubDisplayMode(m: SubDisplayMode) = _state.update { it.copy(subDisplayMode = m) }
    fun adjustSubFont(delta: Float) = _state.update { it.copy(subFontSp = (it.subFontSp + delta).coerceIn(11f, 34f)) }
    fun setFullscreen(fs: Boolean) = _state.update { it.copy(isFullscreen = fs) }
    fun toggleAiPanel() = _state.update { it.copy(aiPanelOpen = !it.aiPanelOpen) }
    fun openCueEditor(cue: Cue?) = _state.update { it.copy(editingCue = cue) }
    fun clearToast() = _state.update { it.copy(toast = null) }

    fun saveEditedCue(id: Int, newText: String, newTr: String) {
        var updatedList: List<Cue> = emptyList()
        _state.update { st ->
            val updated = st.cues.map { c ->
                if (c.id == id) c.copy(
                    text = newText.trim(),
                    translation = newTr.trim().ifEmpty { null }
                ) else c
            }
            updatedList = updated
            st.copy(cues = updated, editingCue = null)
        }
        if (updatedList.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) { persistActiveProject(cuesOverride = updatedList) }
        }
    }

    fun onMediaPicked(uri: Uri) {
        val ctx = getApplication<Application>()
        try {
            ctx.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {}
        val name = queryDisplayName(uri) ?: "media"
        _state.update {
            it.copy(
                inputMode = "file",
                selectedUri = uri,
                selectedName = name,
                mediaUri = uri,
                mediaTitle = name,
                isError = false,
                statusMsg = name
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            persistActiveProject(nameOverride = name, mediaPathOverride = normalizeMediaPath(uri))
        }
    }

    fun onSubtitlePicked(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val name = queryDisplayName(uri) ?: "subtitle.srt"
                val content = ctx.contentResolver.openInputStream(uri)?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                } ?: error("Failed to read subtitle file.")
                val stem = name.substringBeforeLast('.')
                val raw = NativeBridge.nativeParseSubtitle(content, stem)
                val env = json.decodeFromString<Envelope<TranscribeOutput>>(raw)
                if (!env.ok || env.data == null) {
                    error(env.error ?: "Invalid subtitle file.")
                }
                val parsed = env.data
                _state.update {
                    it.copy(
                        cues = parsed.cues,
                        stats = parsed.stats,
                        exportVariant = "original",
                        trStatus = "",
                        trIsError = false,
                        progressPct = 100f,
                        isError = false,
                        statusMsg = "${parsed.cues.size} cues • ${parsed.stats.detectedLang.uppercase()}",
                        toast = "$name (${parsed.cues.size})"
                    )
                }
                persistActiveProject(
                    nameOverride = parsed.stats.title.ifBlank { stem },
                    cuesOverride = parsed.cues,
                    statsOverride = parsed.stats,
                    trStatusOverride = ""
                )
            } catch (e: Throwable) {
                _state.update {
                    it.copy(statusMsg = e.message ?: "Subtitle import failed", isError = true, toast = e.message)
                }
            }
        }
    }

    fun handleSendIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val type = intent.type ?: return
        if (type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            val urlRegex = Regex("https?://\\S+")
            val match = urlRegex.find(shared)?.value
            if (match != null) {
                _state.update { it.copy(inputMode = "url", urlText = match) }
            }
        } else if (type.startsWith("video/") || type.startsWith("audio/")) {
            @Suppress("DEPRECATION")
            val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            if (uri != null) onMediaPicked(uri)
        }
    }

    fun cancel() {
        NativeBridge.nativeCancel()
        UrlDownloader.cancelActive()
        _state.update { it.copy(busy = false, statusMsg = "Cancelled.", isError = false) }
    }

    fun startTranscription() {
        val st = _state.value
        if (st.busy) return
        val str = stringsFor(st.prefs.uiLang)
        if (st.inputMode == "url" && st.urlText.trim().isEmpty()) {
            _state.update { it.copy(toast = str.needUrl) }
            return
        }
        if (st.inputMode == "file" && st.selectedUri == null) {
            _state.update { it.copy(toast = str.needFile) }
            return
        }

        val ctx = getApplication<Application>()
        _state.update {
            it.copy(
                busy = true,
                progressPct = 2f,
                statusMsg = "...",
                isError = false,
                trStatus = "",
                trIsError = false,
                cues = emptyList(),
                stats = null
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val (pcm, mediaUri, title, mediaPathStr) = if (st.inputMode == "url") {
                    val (file, dlTitle) = UrlDownloader.download(
                        ctx, st.urlText.trim(), st.prefs.downloadVideo
                    ) { pct, msg ->
                        _state.update { it.copy(progressPct = pct * 0.25f, statusMsg = msg) }
                    }
                    _state.update {
                        it.copy(
                            progressPct = 28f,
                            statusMsg = "Decoding audio...",
                            mediaUri = if (st.prefs.downloadVideo) Uri.fromFile(file) else null,
                            mediaTitle = dlTitle
                        )
                    }
                    val samples = AudioDecoder.decodeFileTo16kMono(
                        ctx, file, { !_state.value.busy }
                    ) { frac ->
                        _state.update { it.copy(progressPct = 28f + frac * 12f) }
                    }
                    if (!st.prefs.downloadVideo) file.delete()
                    Quad(
                        samples,
                        if (st.prefs.downloadVideo) Uri.fromFile(file) else null,
                        dlTitle,
                        if (st.prefs.downloadVideo) file.absolutePath else ""
                    )
                } else {
                    val uri = st.selectedUri!!
                    _state.update { it.copy(progressPct = 5f, statusMsg = "Decoding audio...") }
                    val samples = AudioDecoder.decodeTo16kMono(
                        ctx, uri, { !_state.value.busy }
                    ) { frac ->
                        _state.update { it.copy(progressPct = 5f + frac * 25f) }
                    }
                    Quad(samples, uri, st.selectedName.ifBlank { "media" }, normalizeMediaPath(uri))
                }

                val callback = object : NativeBridge.ProgressCallback {
                    override fun onProgress(percent: Float, message: String) {
                        val mapped = if (st.inputMode == "url") 40f + percent * 0.6f else 30f + percent * 0.7f
                        _state.update { it.copy(progressPct = mapped.coerceIn(0f, 100f), statusMsg = message) }
                    }
                }

                val raw = NativeBridge.nativeTranscribePcm(
                    pcm,
                    st.prefs.asrLang,
                    st.prefs.beam,
                    st.prefs.threads,
                    st.prefs.hotwords,
                    st.prefs.smartMerge,
                    modelsDir.absolutePath,
                    title,
                    mediaPathStr,
                    callback
                )
                val env = json.decodeFromString<Envelope<TranscribeOutput>>(raw)
                if (!env.ok || env.data == null) {
                    error(env.error ?: "Transcription failed.")
                }
                val result = env.data
                val langRaw = NativeBridge.nativeLanguageCatalog(modelsDir.absolutePath)
                val langEnv = json.decodeFromString<Envelope<List<LangStatus>>>(langRaw)

                val newProjId = ProjectStore.newProjectId()
                var finalMediaUri = mediaUri
                var finalMediaPath = mediaPathStr
                if (st.inputMode == "url" && st.prefs.downloadVideo && mediaPathStr.isNotBlank()) {
                    val srcFile = File(mediaPathStr)
                    if (srcFile.isFile) {
                        val permFile = ProjectStore.copyTempMediaToProject(ctx, newProjId, srcFile)
                        finalMediaPath = permFile.absolutePath
                        finalMediaUri = Uri.fromFile(permFile)
                    }
                }

                _state.update {
                    it.copy(
                        busy = false,
                        progressPct = 100f,
                        isError = false,
                        statusMsg = "${result.stats.detectedLang.uppercase()} • ${"%.2f".format(result.stats.decodeTimeS)}s • ${"%.1f".format(result.stats.realtimeFactor)}×",
                        cues = result.cues,
                        stats = result.stats,
                        mediaUri = finalMediaUri ?: it.mediaUri,
                        mediaTitle = title,
                        languages = langEnv.data ?: it.languages,
                        exportVariant = "original",
                        toast = "${result.cues.size} cues (${result.stats.wordsCount} words)"
                    )
                }

                persistActiveProject(
                    forceId = newProjId,
                    nameOverride = result.stats.title.ifBlank { title },
                    mediaPathOverride = finalMediaPath.ifBlank { null },
                    cuesOverride = result.cues,
                    statsOverride = result.stats,
                    trStatusOverride = ""
                )

                if (st.prefs.autoTranslate && result.cues.isNotEmpty() &&
                    !result.stats.detectedLang.equals(st.prefs.translateLang, ignoreCase = true)
                ) {
                    startTranslation()
                } else {
                    maybeTriggerPendingAutoUpdate()
                }
            } catch (e: Throwable) {
                Log.e("TinyAsrVM", "Transcription failed", e)
                _state.update {
                    it.copy(
                        busy = false,
                        isError = true,
                        statusMsg = e.message ?: "Error",
                        toast = e.message
                    )
                }
                maybeTriggerPendingAutoUpdate()
            }
        }
    }

    fun startTranslation() {
        val st = _state.value
        if (st.cues.isEmpty() || st.busy) return
        val srcLang = st.stats?.detectedLang?.takeIf { it.isNotBlank() && it != "auto" }
            ?: st.prefs.asrLang.takeIf { it != "auto" }
            ?: "tr"
        val opts = TranslateOptions(
            engine = st.prefs.translateEngine,
            targetLang = st.prefs.translateLang,
            aiProvider = st.prefs.aiProvider,
            aiBaseUrl = st.prefs.aiBaseUrl,
            aiModel = st.prefs.aiModel,
            aiApiKey = st.prefs.aiApiKey,
            aiContext = st.prefs.aiContext
        )

        _state.update { it.copy(busy = true, trStatus = "...", trIsError = false) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cuesJson = json.encodeToString(st.cues)
                val optsJson = json.encodeToString(opts)
                val cb = object : NativeBridge.ProgressCallback {
                    override fun onProgress(percent: Float, message: String) {
                        _state.update { it.copy(progressPct = percent.coerceIn(0f, 100f), trStatus = message) }
                    }
                }
                val raw = NativeBridge.nativeTranslateCues(
                    cuesJson, srcLang, optsJson, trModelsDir.absolutePath, cb
                )
                val env = json.decodeFromString<Envelope<TranslatePayload>>(raw)
                if (!env.ok || env.data == null) {
                    error(env.error ?: "Translation failed.")
                }
                val payload = env.data
                val updatedCues = st.cues.mapIndexed { idx, c ->
                    c.copy(translation = payload.translations.getOrNull(idx))
                }
                val trMsg = "${updatedCues.size} cues (${payload.route})"
                _state.update {
                    it.copy(
                        busy = false,
                        progressPct = 100f,
                        cues = updatedCues,
                        exportVariant = "translated",
                        trStatus = trMsg,
                        trIsError = false,
                        toast = payload.route
                    )
                }
                persistActiveProject(cuesOverride = updatedCues, trStatusOverride = trMsg)
                maybeTriggerPendingAutoUpdate()
            } catch (e: Throwable) {
                Log.e("TinyAsrVM", "Translation failed", e)
                _state.update {
                    it.copy(
                        busy = false,
                        trStatus = e.message ?: "Translation failed",
                        trIsError = true,
                        toast = e.message
                    )
                }
                maybeTriggerPendingAutoUpdate()
            }
        }
    }

    fun formatExportText(format: String): String? {
        val st = _state.value
        if (st.cues.isEmpty()) return null
        val cuesJson = json.encodeToString(st.cues)
        val raw = NativeBridge.nativeFormatSubtitle(cuesJson, format, st.exportVariant)
        val env = json.decodeFromString<Envelope<String>>(raw)
        return if (env.ok) env.data else null
    }

    fun writeExportToUri(uri: Uri, format: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val text = formatExportText(format) ?: error("Nothing to export.")
                val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bom)
                    out.write(text.toByteArray(Charsets.UTF_8))
                } ?: error("Failed to open destination file.")
                _state.update { it.copy(toast = "Saved .$format") }
            } catch (e: Throwable) {
                _state.update { it.copy(toast = e.message ?: "Save failed") }
            }
        }
    }

    fun shareExport(format: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val text = formatExportText(format) ?: error("Nothing to share.")
                val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                val base = (_state.value.stats?.title ?: "subtitles")
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    .take(60)
                val outFile = File(dir, "$base.${_state.value.exportVariant}.$format")
                val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
                outFile.writeBytes(bom + text.toByteArray(Charsets.UTF_8))
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(Intent.createChooser(share, "Share .$format").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Throwable) {
                _state.update { it.copy(toast = e.message ?: "Share failed") }
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        val ctx = getApplication<Application>()
        return try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Throwable) {
            uri.lastPathSegment
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
