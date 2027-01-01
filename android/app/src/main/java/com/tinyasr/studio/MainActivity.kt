package com.tinyasr.studio

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private val BgDark = Color(0xFF0B1120)
private val CardDark = Color(0xFF131D31)
private val CardInner = Color(0xFF1B2740)
private val BorderDark = Color(0xFF2A3952)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentViolet = Color(0xFF8B5CF6)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF94A3B8)
private val OkGreen = Color(0xFF86EFAC)
private val ErrRed = Color(0xFFFCA5A5)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.handleSendIntent(intent)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentCyan,
                    secondary = AccentViolet,
                    background = BgDark,
                    surface = CardDark,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                TinyAsrScreen(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.handleSendIntent(intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TinyAsrScreen(vm: MainViewModel) {
    val st by vm.state.collectAsStateWithLifecycle()
    val s = stringsFor(st.prefs.uiLang)
    val layoutDir = if (s.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val player = rememberExoPlayer(st.mediaUri)
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingExportFormat by remember { mutableStateOf("srt") }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onMediaPicked(uri)
    }
    val subPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onSubtitlePicked(uri)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) vm.writeExportToUri(uri, pendingExportFormat)
    }

    LaunchedEffect(st.toast) {
        val msg = st.toast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearToast()
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
        Scaffold(
            containerColor = BgDark,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            val filteredCues = remember(st.cues, st.searchQuery) {
                val q = st.searchQuery.trim().lowercase()
                if (q.isEmpty()) st.cues
                else st.cues.filter {
                    it.text.lowercase().contains(q) || (it.translation?.lowercase()?.contains(q) == true)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(CardInner, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = AccentCyan)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text("TinyASR Studio", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = TextMain)
                                Spacer(Modifier.width(6.dp))
                                Text("v${st.appVersion.ifBlank { "0.3.0" }}", fontSize = 11.sp, color = AccentCyan)
                            }
                            Text(s.subtitle, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(
                            onClick = { vm.checkForAppUpdate(manual = true) },
                            enabled = !st.checkingUpdate && !st.updatingApp,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                if (st.availableUpdate != null) Icons.Default.SystemUpdate else Icons.Default.Refresh,
                                contentDescription = s.checkUpdatesDesc,
                                tint = if (st.availableUpdate != null) OkGreen else AccentCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Row(
                            modifier = Modifier
                                .background(CardDark, RoundedCornerShape(8.dp))
                                .padding(2.dp)
                        ) {
                            LangChip("EN", st.prefs.uiLang == "en") { vm.updatePrefs { it.copy(uiLang = "en") } }
                            LangChip("عربي", st.prefs.uiLang == "ar") { vm.updatePrefs { it.copy(uiLang = "ar") } }
                        }
                    }
                }

                // In-App GitHub Update Banner
                val updateInfo = st.availableUpdate
                if (updateInfo != null && !st.updateDismissed) {
                    item {
                        Surface(
                            color = Color(0xFF0F2438),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = OkGreen, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "${s.updateAvailable}: ${updateInfo.tagName}",
                                            color = TextMain,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        )
                                        val sizeMb = "%.1f MB".format(updateInfo.sizeBytes / (1024f * 1024f))
                                        Text(
                                            "${updateInfo.abi} • $sizeMb",
                                            color = AccentCyan,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                if (updateInfo.releaseNotes.isNotBlank()) {
                                    Text(
                                        updateInfo.releaseNotes,
                                        color = TextMuted,
                                        fontSize = 11.5.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (st.updatingApp) {
                                    LinearProgressIndicator(
                                        progress = { (st.updateProgressPct / 100f).coerceIn(0f, 1f) },
                                        color = OkGreen,
                                        trackColor = CardInner,
                                        modifier = Modifier.fillMaxWidth().height(6.dp)
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(st.updateStatusText, color = AccentCyan, fontSize = 11.5.sp)
                                        TextButton(onClick = vm::cancelAppUpdate) {
                                            Text(s.cancel, color = ErrRed, fontSize = 12.sp)
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = vm::startAppUpdate,
                                            colors = ButtonDefaults.buttonColors(containerColor = OkGreen, contentColor = BgDark),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                if (st.downloadedApkPath != null) s.installUpdate else s.updateNow,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp
                                            )
                                        }
                                        OutlinedButton(onClick = vm::dismissUpdateBanner) {
                                            Text(s.updateLater, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Embedded Video Player (when media loaded)
                if (st.mediaUri != null) {
                    item {
                        Surface(
                            color = CardDark,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, BorderDark)
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        st.mediaTitle.ifBlank { "Video" },
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .background(CardInner, RoundedCornerShape(7.dp))
                                            .clickable { vm.setFullscreen(true) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Default.Fullscreen, contentDescription = s.fullscreen, tint = AccentCyan, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(s.fullscreen, color = AccentCyan, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                VideoPlayerStage(
                                    player = player,
                                    cues = st.cues,
                                    subDisplayMode = st.subDisplayMode,
                                    subFontSp = st.subFontSp,
                                    isFullscreen = st.isFullscreen,
                                    strings = s,
                                    onSubModeChange = vm::setSubDisplayMode,
                                    onFontChange = vm::adjustSubFont,
                                    onFullscreenToggle = vm::setFullscreen
                                )
                            }
                        }
                    }
                }

                // Input & Transcription Controls Card
                item {
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderDark)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TabPill(s.tabUrl, st.inputMode == "url", Modifier.weight(1f)) { vm.setInputMode("url") }
                                TabPill(s.tabFile, st.inputMode == "file", Modifier.weight(1f)) { vm.setInputMode("file") }
                            }

                            if (st.inputMode == "url") {
                                OutlinedTextField(
                                    value = st.urlText,
                                    onValueChange = vm::setUrlText,
                                    placeholder = { Text(s.urlHint, color = TextMuted) },
                                    singleLine = true,
                                    textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 13.sp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = {
                                        clipboard.getText()?.text?.trim()?.let(vm::setUrlText)
                                    }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                        Text(s.paste, fontSize = 12.sp)
                                    }
                                    OutlinedButton(onClick = { vm.setUrlText("") }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                        Text(s.clear, fontSize = 12.sp)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Checkbox(
                                        checked = st.prefs.downloadVideo,
                                        onCheckedChange = { c -> vm.updatePrefs { it.copy(downloadVideo = c) } }
                                    )
                                    Text(s.downloadVideo, fontSize = 11.sp, color = TextMuted, maxLines = 2, modifier = Modifier.weight(1.2f))
                                }
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { mediaPicker.launch(arrayOf("video/*", "audio/*")) },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = CardInner, contentColor = TextMain)
                                    ) {
                                        Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(s.pickMedia, fontSize = 12.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { subPicker.launch(arrayOf("*/*")) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(s.loadSub, fontSize = 12.sp)
                                    }
                                }
                                if (st.selectedName.isNotBlank()) {
                                    Text(st.selectedName, fontSize = 11.5.sp, color = AccentCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            // Language (full width for readability on phones)
                            val langItems = st.languages.map {
                                val lbl = if (s.isRtl) it.labelAr else it.labelEn
                                val badge = if (it.cached) "✓" else "↓${it.approxMb}M"
                                it.code to "$lbl ($badge)"
                            }
                            DropdownField(
                                label = s.langLabel,
                                selectedKey = st.prefs.asrLang,
                                options = langItems.ifEmpty { listOf("auto" to "Auto-detect", "tr" to "Turkish (TR)", "ar" to "Arabic (AR)", "en" to "English (EN)") },
                                onSelect = { k -> vm.updatePrefs { it.copy(asrLang = k) } },
                                modifier = Modifier.fillMaxWidth()
                            )
                            // Quality & Threads
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DropdownField(
                                    label = s.beamLabel,
                                    selectedKey = st.prefs.beam.toString(),
                                    options = listOf("4" to s.beam4, "1" to s.beam1),
                                    onSelect = { k -> vm.updatePrefs { it.copy(beam = k.toIntOrNull() ?: 4) } },
                                    modifier = Modifier.weight(1.4f)
                                )
                                val maxT = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
                                DropdownField(
                                    label = s.threadsLabel,
                                    selectedKey = st.prefs.threads.toString(),
                                    options = (1..maxT).map { it.toString() to "$it" },
                                    onSelect = { k -> vm.updatePrefs { it.copy(threads = k.toIntOrNull() ?: 4) } },
                                    modifier = Modifier.weight(0.8f)
                                )
                            }

                            OutlinedTextField(
                                value = st.prefs.hotwords,
                                onValueChange = { v -> vm.updatePrefs { it.copy(hotwords = v) } },
                                label = { Text(s.hotwordsLabel, fontSize = 11.5.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Checkbox(
                                    checked = st.prefs.smartMerge,
                                    onCheckedChange = { c -> vm.updatePrefs { it.copy(smartMerge = c) } }
                                )
                                Text(s.smartMerge, fontSize = 12.sp, color = TextMain, modifier = Modifier.weight(1f))
                                if (st.busy) {
                                    Button(
                                        onClick = vm::cancel,
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D), contentColor = ErrRed)
                                    ) {
                                        Text(s.cancel, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Button(
                                        onClick = vm::startTranscription,
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color(0xFF0B1120))
                                    ) {
                                        Text(s.transcribe, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            LinearProgressIndicator(
                                progress = { (st.progressPct / 100f).coerceIn(0f, 1f) },
                                color = AccentCyan,
                                trackColor = CardInner,
                                modifier = Modifier.fillMaxWidth().height(6.dp)
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    st.statusMsg,
                                    fontSize = 11.5.sp,
                                    color = if (st.isError) ErrRed else TextMuted,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 4
                                )
                                Text("${st.progressPct.toInt()}%", fontSize = 11.5.sp, color = AccentCyan)
                            }
                        }
                    }
                }

                // Translation Card (3 Engines)
                item {
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderDark)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                DropdownField(
                                    label = s.translation,
                                    selectedKey = st.prefs.translateEngine,
                                    options = listOf(
                                        "google" to s.engGoogle,
                                        "ai" to s.engAi,
                                        "offline" to s.engOffline
                                    ),
                                    onSelect = { eng ->
                                        vm.updatePrefs { it.copy(translateEngine = eng) }
                                        if (eng == "ai" && !st.aiPanelOpen) vm.toggleAiPanel()
                                    },
                                    modifier = Modifier.weight(1.35f)
                                )
                                val trItems = st.translateLanguages.map {
                                    it.code to (if (s.isRtl) it.labelAr else it.labelEn)
                                }
                                DropdownField(
                                    label = s.langLabel,
                                    selectedKey = st.prefs.translateLang,
                                    options = trItems.ifEmpty { listOf("ar" to "العربية (AR)", "en" to "English (EN)", "tr" to "التركية (TR)") },
                                    onSelect = { k -> vm.updatePrefs { it.copy(translateLang = k) } },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = vm::startTranslation,
                                    enabled = st.cues.isNotEmpty() && !st.busy,
                                    colors = ButtonDefaults.buttonColors(containerColor = AccentViolet, contentColor = Color.White)
                                ) {
                                    Text(s.translateNow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                if (st.prefs.translateEngine == "ai") {
                                    OutlinedButton(onClick = vm::toggleAiPanel, contentPadding = PaddingValues(horizontal = 10.dp)) {
                                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(s.aiSettings, fontSize = 11.5.sp)
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Checkbox(
                                    checked = st.prefs.autoTranslate,
                                    onCheckedChange = { c -> vm.updatePrefs { it.copy(autoTranslate = c) } }
                                )
                                Text(s.autoTranslate, fontSize = 11.sp, color = TextMuted, maxLines = 2, modifier = Modifier.weight(1f))
                            }

                            if (st.trStatus.isNotBlank()) {
                                Text(
                                    st.trStatus,
                                    fontSize = 11.5.sp,
                                    color = if (st.trIsError) ErrRed else OkGreen
                                )
                            }

                            if (st.prefs.translateEngine == "ai" && st.aiPanelOpen) {
                                var showKey by remember { mutableStateOf(false) }
                                val currentPreset = AI_PRESETS.firstOrNull { it.id == st.prefs.aiProvider } ?: AI_PRESETS.first()
                                Surface(
                                    color = BgDark.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.4f))
                                ) {
                                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        DropdownField(
                                            label = s.provider,
                                            selectedKey = st.prefs.aiProvider,
                                            options = AI_PRESETS.map { it.id to it.label },
                                            onSelect = { pid ->
                                                val pr = AI_PRESETS.firstOrNull { it.id == pid }
                                                vm.updatePrefs {
                                                    if (pr != null && pr.id != "custom") {
                                                        it.copy(aiProvider = pid, aiBaseUrl = pr.url, aiModel = pr.model)
                                                    } else it.copy(aiProvider = pid)
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = st.prefs.aiModel,
                                            onValueChange = { v -> vm.updatePrefs { it.copy(aiModel = v) } },
                                            label = { Text(s.model, fontSize = 11.sp) },
                                            singleLine = true,
                                            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 12.5.sp),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = st.prefs.aiApiKey,
                                            onValueChange = { v -> vm.updatePrefs { it.copy(aiApiKey = v) } },
                                            label = { Text(s.apiKey, fontSize = 11.sp) },
                                            placeholder = { Text(if (currentPreset.isLocal) s.apiKeyLocalHint else "sk-...", fontSize = 11.sp) },
                                            singleLine = true,
                                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                            trailingIcon = {
                                                IconButton(onClick = { showKey = !showKey }) {
                                                    Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null)
                                                }
                                            },
                                            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 12.5.sp),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = st.prefs.aiBaseUrl,
                                            onValueChange = { v -> vm.updatePrefs { it.copy(aiBaseUrl = v) } },
                                            label = { Text(s.baseUrl, fontSize = 11.sp) },
                                            singleLine = true,
                                            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 12.5.sp),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = st.prefs.aiContext,
                                            onValueChange = { v -> vm.updatePrefs { it.copy(aiContext = v) } },
                                            label = { Text(s.contextLabel, fontSize = 11.sp) },
                                            placeholder = { Text(s.contextHint, fontSize = 11.sp) },
                                            maxLines = 2,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Stats Strip
                item {
                    val stats = st.stats
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatBox(s.duration, if (stats != null && stats.audioDurationS > 0) fmtTimeShort((stats.audioDurationS * 1000).toLong()) else "—", Modifier.weight(1f))
                        StatBox(s.speed, if (stats != null && stats.realtimeFactor > 0) "${"%.1f".format(stats.realtimeFactor)}×" else "—", Modifier.weight(1f))
                        StatBox(s.cues, "${st.cues.size}", Modifier.weight(1f))
                        StatBox(s.words, "${stats?.wordsCount ?: 0}", Modifier.weight(1f))
                    }
                }

                // Export / Load SRT Toolbar
                item {
                    Surface(
                        color = CardDark,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderDark)
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = st.searchQuery,
                                    onValueChange = vm::setSearchQuery,
                                    placeholder = { Text(s.searchHint, fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { subPicker.launch(arrayOf("*/*")) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(s.loadSub, fontSize = 11.5.sp)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                DropdownField(
                                    label = s.exportTitle,
                                    selectedKey = st.exportVariant,
                                    options = listOf(
                                        "original" to s.varOriginal,
                                        "translated" to s.varTranslated,
                                        "bilingual" to s.varBilingual
                                    ),
                                    onSelect = vm::setExportVariant,
                                    modifier = Modifier.weight(1.1f)
                                )
                                listOf("srt", "vtt", "txt").forEach { fmt ->
                                    OutlinedButton(
                                        enabled = st.cues.isNotEmpty(),
                                        onClick = {
                                            pendingExportFormat = fmt
                                            val base = (st.stats?.title ?: "subtitles").take(40)
                                            exportLauncher.launch("$base.${st.exportVariant}.$fmt")
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text(fmt.uppercase(), fontSize = 11.sp)
                                    }
                                }
                                IconButton(
                                    enabled = st.cues.isNotEmpty(),
                                    onClick = { vm.shareExport("srt") }
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = s.share, tint = if (st.cues.isNotEmpty()) AccentCyan else TextMuted)
                                }
                            }
                        }
                    }
                }

                // Subtitle Cues List
                if (filteredCues.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Subtitles, contentDescription = null, tint = TextMuted, modifier = Modifier.size(36.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(s.emptyTitle, color = TextMain, fontWeight = FontWeight.SemiBold)
                                Text(s.emptyHint, color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    }
                } else {
                    items(filteredCues, key = { it.id }) { cue ->
                        Surface(
                            color = CardDark,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BorderDark),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.openCueEditor(cue) }
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(56.dp)
                                        .clickable {
                                            if (st.mediaUri != null) {
                                                player.seekTo((cue.start * 1000).toLong())
                                                player.play()
                                            }
                                        }
                                ) {
                                    Text("#${cue.id}", fontSize = 10.sp, color = TextMuted)
                                    Text(
                                        fmtTimeShort((cue.start * 1000).toLong()),
                                        fontSize = 11.5.sp,
                                        color = AccentCyan,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (!cue.translation.isNullOrBlank()) {
                                        Text(
                                            cue.translation,
                                            color = TextMain,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
                                        )
                                        Text(
                                            cue.text,
                                            color = TextMuted,
                                            fontSize = 12.sp,
                                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
                                        )
                                    } else {
                                        Text(
                                            cue.text,
                                            color = TextMain,
                                            fontSize = 13.5.sp,
                                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Content)
                                        )
                                    }
                                }
                                Icon(Icons.Default.Edit, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }

        // Inline Cue Edit Dialog
        st.editingCue?.let { cue ->
            var orig by remember(cue.id) { mutableStateOf(cue.text) }
            var tr by remember(cue.id) { mutableStateOf(cue.translation.orEmpty()) }
            AlertDialog(
                onDismissRequest = { vm.openCueEditor(null) },
                containerColor = CardDark,
                title = { Text("${s.editCue} #${cue.id}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = orig,
                            onValueChange = { orig = it },
                            label = { Text(s.originalText) },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tr,
                            onValueChange = { tr = it },
                            label = { Text(s.translatedText) },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { vm.saveEditedCue(cue.id, orig, tr) }) {
                        Text(s.save)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { vm.openCueEditor(null) }) {
                        Text(s.cancel)
                    }
                }
            )
        }
    }
}

@Composable
private fun LangChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(if (active) AccentCyan else Color.Transparent, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) BgDark else TextMuted
        )
    }
}

@Composable
private fun TabPill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .background(if (active) AccentCyan.copy(alpha = 0.2f) else CardInner, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (active) AccentCyan else TextMuted)
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(color = CardDark, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, BorderDark), modifier = modifier) {
        Column(Modifier.padding(vertical = 6.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 10.sp, color = TextMuted)
            Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentCyan, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(
    label: String,
    selectedKey: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.first == selectedKey }?.second ?: selectedKey
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label, fontSize = 10.5.sp, maxLines = 1) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            textStyle = LocalTextStyle.current.copy(fontSize = 11.5.sp),
            singleLine = true,
            modifier = Modifier.menuAnchor().fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (k, lbl) ->
                DropdownMenuItem(
                    text = { Text(lbl, fontSize = 12.5.sp) },
                    onClick = {
                        onSelect(k)
                        expanded = false
                    }
                )
            }
        }
    }
}
