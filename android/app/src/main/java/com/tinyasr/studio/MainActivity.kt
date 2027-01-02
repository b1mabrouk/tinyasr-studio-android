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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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

private val BgCanvas = Color(0xFF070913)
private val GlassFill = Color(0xFF131B2E).copy(alpha = 0.72f)
private val GlassInner = Color(0xFF1B2540).copy(alpha = 0.70f)
private val GlassBorderBrush = Brush.linearGradient(
    listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f))
)
private val AccentSky = Color(0xFF38BDF8)
private val AccentIndigo = Color(0xFF6366F1)
private val AccentViolet = Color(0xFF8B5CF6)
private val PrimaryGradient = Brush.horizontalGradient(listOf(AccentSky, AccentIndigo, AccentViolet))
private val TextMain = Color(0xFFF3F6FF)
private val TextMuted = Color(0xFF94A3B8)
private val OkEmerald = Color(0xFF34D399)
private val ErrRose = Color(0xFFFB7185)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.handleSendIntent(intent)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentSky,
                    secondary = AccentViolet,
                    background = BgCanvas,
                    surface = Color(0xFF11182A),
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

@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    fillColor: Color = GlassFill,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = fillColor,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, GlassBorderBrush),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

@Composable
private fun FrostedIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = AccentSky,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = if (enabled) tint else TextMuted, modifier = Modifier.size(18.dp))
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

    var settingsOpen by remember { mutableStateOf(false) }
    var projectsOpen by remember { mutableStateOf(false) }
    var renamingProj by remember { mutableStateOf<ProjectSummary?>(null) }
    var pendingExportFormat by remember { mutableStateOf("srt") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onMediaPicked(uri)
    }
    val subPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.onSubtitlePicked(uri)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) vm.writeExportToUri(uri, pendingExportFormat)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFont(uri)
    }

    LaunchedEffect(st.toast) {
        val msg = st.toast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearToast()
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BgCanvas)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(AccentIndigo.copy(alpha = 0.36f), Color.Transparent),
                            center = Offset(size.width * 0.12f, size.height * 0.05f),
                            radius = size.width * 0.85f
                        ),
                        radius = size.width * 0.85f,
                        center = Offset(size.width * 0.12f, size.height * 0.05f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(AccentSky.copy(alpha = 0.28f), Color.Transparent),
                            center = Offset(size.width * 0.92f, size.height * 0.12f),
                            radius = size.width * 0.72f
                        ),
                        radius = size.width * 0.72f,
                        center = Offset(size.width * 0.92f, size.height * 0.12f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(AccentViolet.copy(alpha = 0.24f), Color.Transparent),
                            center = Offset(size.width * 0.52f, size.height * 0.92f),
                            radius = size.width * 0.90f
                        ),
                        radius = size.width * 0.90f,
                        center = Offset(size.width * 0.52f, size.height * 0.92f)
                    )
                }
        ) {
            Scaffold(
                containerColor = Color.Transparent,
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
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Aurora Glass Header
                    item {
                        Surface(
                            color = Color(0xFF0F1629).copy(alpha = 0.64f),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, GlassBorderBrush),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .background(Brush.linearGradient(listOf(AccentSky, AccentIndigo, AccentViolet)), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = BgCanvas, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("TinyASR", fontWeight = FontWeight.Bold, fontSize = 16.5.sp, color = TextMain)
                                        Spacer(Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(AccentSky.copy(alpha = 0.16f))
                                                .padding(horizontal = 7.dp, vertical = 1.dp)
                                        ) {
                                            Text("v${st.appVersion.ifBlank { "0.5.0" }}", fontSize = 10.sp, color = AccentSky, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Text(s.subtitle, fontSize = 10.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FrostedIconButton(
                                    icon = Icons.Default.FolderOpen,
                                    contentDescription = s.projects,
                                    tint = if (st.projects.isNotEmpty()) AccentSky else TextMain,
                                    onClick = { projectsOpen = true }
                                )
                                Spacer(Modifier.width(6.dp))
                                FrostedIconButton(
                                    icon = if (st.availableUpdate != null) Icons.Default.SystemUpdate else Icons.Default.Refresh,
                                    contentDescription = s.checkUpdatesDesc,
                                    tint = if (st.availableUpdate != null) OkEmerald else AccentSky,
                                    enabled = !st.checkingUpdate && !st.updatingApp,
                                    onClick = { vm.checkForAppUpdate(manual = true) }
                                )
                                Spacer(Modifier.width(6.dp))
                                FrostedIconButton(
                                    icon = Icons.Default.Tune,
                                    contentDescription = s.settingsTitle,
                                    tint = TextMain,
                                    onClick = { settingsOpen = true }
                                )
                                Spacer(Modifier.width(6.dp))
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.Black.copy(alpha = 0.35f))
                                        .padding(3.dp)
                                ) {
                                    LangChip("EN", st.prefs.uiLang == "en") { vm.updatePrefs { it.copy(uiLang = "en") } }
                                    LangChip("ع", st.prefs.uiLang == "ar") { vm.updatePrefs { it.copy(uiLang = "ar") } }
                                }
                            }
                        }
                    }

                    // In-App GitHub Update Banner
                    val updateInfo = st.availableUpdate
                    if (updateInfo != null && !st.updateDismissed) {
                        item {
                            GlassCard(fillColor = Color(0xFF0E2936).copy(alpha = 0.78f)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = OkEmerald, modifier = Modifier.size(22.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "${s.updateAvailable}: ${updateInfo.tagName}",
                                                color = TextMain,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.5.sp
                                            )
                                            val sizeMb = "%.1f MB".format(updateInfo.sizeBytes / (1024f * 1024f))
                                            Text("${updateInfo.abi} • $sizeMb", color = AccentSky, fontSize = 11.sp)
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
                                            color = OkEmerald,
                                            trackColor = Color.White.copy(alpha = 0.12f),
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(st.updateStatusText, color = AccentSky, fontSize = 11.5.sp)
                                            TextButton(onClick = vm::cancelAppUpdate) {
                                                Text(s.cancel, color = ErrRose, fontSize = 12.sp)
                                            }
                                        }
                                    } else {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Button(
                                                onClick = vm::startAppUpdate,
                                                colors = ButtonDefaults.buttonColors(containerColor = OkEmerald, contentColor = BgCanvas),
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    if (st.downloadedApkPath != null) s.installUpdate else s.updateNow,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.5.sp
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = vm::dismissUpdateBanner,
                                                shape = RoundedCornerShape(12.dp),
                                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                                            ) {
                                                Text(s.updateLater, fontSize = 12.sp, color = TextMain)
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
                            GlassCard {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                                    ) {
                                        Text(
                                            st.mediaTitle.ifBlank { "Video" },
                                            color = TextMuted,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    VideoPlayerStage(
                                        player = player,
                                        cues = st.cues,
                                        subDisplayMode = st.subDisplayMode,
                                        subFontSp = st.subFontSp,
                                        isFullscreen = st.isFullscreen,
                                        strings = s,
                                        subFontKey = st.prefs.subFontKey,
                                        subBold = st.prefs.subBold,
                                        subColorHex = st.prefs.subColorHex,
                                        subBgOpacity = st.prefs.subBgOpacity,
                                        onSubModeChange = vm::setSubDisplayMode,
                                        onFontChange = vm::adjustSubFont,
                                        onFullscreenToggle = vm::setFullscreen
                                    )
                                }
                            }
                        }
                    }

                    // Clean Decluttered Primary Input Glass Card
                    item {
                        GlassCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.Black.copy(alpha = 0.34f))
                                        .padding(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    TabPill(s.tabUrl, st.inputMode == "url", Icons.Default.Link, Modifier.weight(1f)) { vm.setInputMode("url") }
                                    TabPill(s.tabFile, st.inputMode == "file", Icons.Default.VideoFile, Modifier.weight(1f)) { vm.setInputMode("file") }
                                }

                                if (st.inputMode == "url") {
                                    OutlinedTextField(
                                        value = st.urlText,
                                        onValueChange = vm::setUrlText,
                                        placeholder = {
                                            Text(
                                                s.urlHint,
                                                color = TextMuted,
                                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                                            )
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedContainerColor = Color.Black.copy(alpha = 0.32f),
                                            unfocusedContainerColor = Color.Black.copy(alpha = 0.24f),
                                            focusedBorderColor = AccentSky.copy(alpha = 0.7f),
                                            unfocusedBorderColor = Color.White.copy(alpha = 0.12f)
                                        ),
                                        trailingIcon = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                IconButton(onClick = { clipboard.getText()?.text?.trim()?.let(vm::setUrlText) }) {
                                                    Icon(Icons.Default.ContentPaste, contentDescription = s.paste, tint = AccentSky, modifier = Modifier.size(18.dp))
                                                }
                                                if (st.urlText.isNotEmpty()) {
                                                    IconButton(onClick = { vm.setUrlText("") }) {
                                                        Icon(Icons.Default.Close, contentDescription = s.clear, tint = TextMuted, modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        },
                                        textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 13.sp),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { mediaPicker.launch(arrayOf("video/*", "audio/*")) },
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.buttonColors(containerColor = GlassInner, contentColor = TextMain)
                                        ) {
                                            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentSky)
                                            Spacer(Modifier.width(6.dp))
                                            Text(s.pickMedia, fontSize = 12.sp, maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = { subPicker.launch(arrayOf("*/*")) },
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentViolet)
                                            Spacer(Modifier.width(6.dp))
                                            Text(s.loadSub, fontSize = 12.sp, color = TextMain, maxLines = 1)
                                        }
                                    }
                                    if (st.selectedName.isNotBlank()) {
                                        Text(st.selectedName, fontSize = 11.5.sp, color = AccentSky, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                // Language Selector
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

                                // Single Glowing Gradient Primary Action Button
                                if (st.busy) {
                                    Button(
                                        onClick = vm::cancel,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF881337).copy(alpha = 0.85f), contentColor = Color(0xFFFECDD3)),
                                        modifier = Modifier.fillMaxWidth().height(46.dp)
                                    ) {
                                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(s.cancel, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                } else {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(46.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(PrimaryGradient)
                                            .clickable { vm.startTranscription() }
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = BgCanvas, modifier = Modifier.size(20.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(s.transcribe, color = BgCanvas, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        }
                                    }
                                }

                                // Sleek Progress Line
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LinearProgressIndicator(
                                        progress = { (st.progressPct / 100f).coerceIn(0f, 1f) },
                                        color = AccentSky,
                                        trackColor = Color.White.copy(alpha = 0.08f),
                                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp))
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            st.statusMsg,
                                            fontSize = 11.5.sp,
                                            color = if (st.isError) ErrRose else TextMuted,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 3
                                        )
                                        Text("${st.progressPct.toInt()}%", fontSize = 11.5.sp, color = AccentSky, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }

                    // Translation Glass Card (3 Engines)
                    item {
                        GlassCard {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                        modifier = Modifier.weight(1.3f)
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
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentViolet, contentColor = Color.White)
                                    ) {
                                        Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(s.translateNow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    if (st.prefs.translateEngine == "ai") {
                                        OutlinedButton(
                                            onClick = vm::toggleAiPanel,
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                            contentPadding = PaddingValues(horizontal = 10.dp)
                                        ) {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp), tint = AccentViolet)
                                            Spacer(Modifier.width(4.dp))
                                            Text(s.aiSettings, fontSize = 11.5.sp, color = TextMain)
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        if (s.isRtl) "ترجمة تلقائية" else "Auto",
                                        fontSize = 11.5.sp,
                                        color = TextMuted,
                                        maxLines = 1
                                    )
                                    Switch(
                                        checked = st.prefs.autoTranslate,
                                        onCheckedChange = { c -> vm.updatePrefs { it.copy(autoTranslate = c) } },
                                        colors = SwitchDefaults.colors(checkedTrackColor = AccentIndigo, checkedThumbColor = TextMain)
                                    )
                                }

                                if (st.trStatus.isNotBlank()) {
                                    Text(
                                        st.trStatus,
                                        fontSize = 11.5.sp,
                                        color = if (st.trIsError) ErrRose else OkEmerald
                                    )
                                }

                                if (st.prefs.translateEngine == "ai" && st.aiPanelOpen) {
                                    var showKey by remember { mutableStateOf(false) }
                                    val currentPreset = AI_PRESETS.firstOrNull { it.id == st.prefs.aiProvider } ?: AI_PRESETS.first()
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.34f),
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, AccentViolet.copy(alpha = 0.35f))
                                    ) {
                                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                shape = RoundedCornerShape(12.dp),
                                                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 12.5.sp),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            OutlinedTextField(
                                                value = st.prefs.aiApiKey,
                                                onValueChange = { v -> vm.updatePrefs { it.copy(aiApiKey = v) } },
                                                label = { Text(s.apiKey, fontSize = 11.sp) },
                                                placeholder = { Text(if (currentPreset.isLocal) s.apiKeyLocalHint else "sk-...", fontSize = 11.sp) },
                                                singleLine = true,
                                                shape = RoundedCornerShape(12.dp),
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
                                                shape = RoundedCornerShape(12.dp),
                                                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontSize = 12.5.sp),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            OutlinedTextField(
                                                value = st.prefs.aiContext,
                                                onValueChange = { v -> vm.updatePrefs { it.copy(aiContext = v) } },
                                                label = { Text(s.contextLabel, fontSize = 11.sp) },
                                                placeholder = { Text(s.contextHint, fontSize = 11.sp) },
                                                maxLines = 2,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Compact Glass Metadata Strip (only shown once transcription/subtitles exist)
                    if (st.stats != null) {
                        val stats = st.stats!!
                        item {
                            GlassCard {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    StatMini(s.duration, if (stats.audioDurationS > 0) fmtTimeShort((stats.audioDurationS * 1000).toLong()) else "—")
                                    StatMini(s.speed, if (stats.realtimeFactor > 0) "${"%.1f".format(stats.realtimeFactor)}×" else "—")
                                    StatMini(s.cues, "${st.cues.size}")
                                    StatMini(s.words, "${stats.wordsCount}")
                                }
                            }
                        }
                    }

                    // Search & Export Glass Card
                    item {
                        GlassCard {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = st.searchQuery,
                                        onValueChange = vm::setSearchQuery,
                                        placeholder = { Text(s.searchHint, fontSize = 12.sp) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(999.dp),
                                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(17.dp), tint = TextMuted) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    FrostedIconButton(
                                        icon = Icons.Default.UploadFile,
                                        contentDescription = s.loadSub,
                                        tint = AccentSky,
                                        onClick = { subPicker.launch(arrayOf("*/*")) }
                                    )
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
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                                            onClick = {
                                                pendingExportFormat = fmt
                                                val base = (st.stats?.title ?: "subtitles").take(40)
                                                exportLauncher.launch("$base.${st.exportVariant}.$fmt")
                                            },
                                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp)
                                        ) {
                                            Text(fmt.uppercase(), fontSize = 11.sp, color = if (st.cues.isNotEmpty()) TextMain else TextMuted)
                                        }
                                    }
                                    FrostedIconButton(
                                        icon = Icons.Default.Share,
                                        contentDescription = s.share,
                                        tint = AccentSky,
                                        enabled = st.cues.isNotEmpty(),
                                        onClick = { vm.shareExport("srt") }
                                    )
                                }
                            }
                        }
                    }

                    // Cue List
                    if (filteredCues.isEmpty()) {
                        item {
                            GlassCard(fillColor = GlassFill.copy(alpha = 0.45f)) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .background(Brush.linearGradient(listOf(AccentSky.copy(alpha = 0.2f), AccentIndigo.copy(alpha = 0.25f))), RoundedCornerShape(16.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Subtitles, contentDescription = null, tint = AccentSky, modifier = Modifier.size(26.dp))
                                    }
                                    Text(s.emptyTitle, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(s.emptyHint, color = TextMuted, fontSize = 12.sp)
                                }
                            }
                        }
                    } else {
                        items(filteredCues, key = { it.id }) { cue ->
                            Surface(
                                color = GlassFill,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.openCueEditor(cue) }
                            ) {
                                Row(Modifier.padding(11.dp), verticalAlignment = Alignment.Top) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(AccentSky.copy(alpha = 0.14f))
                                            .clickable {
                                                if (st.mediaUri != null) {
                                                    player.seekTo((cue.start * 1000).toLong())
                                                    player.play()
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            fmtTimeShort((cue.start * 1000).toLong()),
                                            fontSize = 11.sp,
                                            color = AccentSky,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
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
        }

        // Advanced Settings ModalBottomSheet (keeps main screen calm & clean!)
        if (settingsOpen) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { settingsOpen = false },
                sheetState = sheetState,
                containerColor = Color(0xFF10172B),
                contentColor = TextMain
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(s.advancedSettings, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextMain)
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
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s.smartMerge, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = st.prefs.smartMerge,
                            onCheckedChange = { c -> vm.updatePrefs { it.copy(smartMerge = c) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentIndigo, checkedThumbColor = TextMain)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s.downloadVideo, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = st.prefs.downloadVideo,
                            onCheckedChange = { c -> vm.updatePrefs { it.copy(downloadVideo = c) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentIndigo, checkedThumbColor = TextMain)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s.autoTranslate, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = st.prefs.autoTranslate,
                            onCheckedChange = { c -> vm.updatePrefs { it.copy(autoTranslate = c) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentIndigo, checkedThumbColor = TextMain)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s.autoUpdate, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = st.prefs.autoUpdate,
                            onCheckedChange = { c -> vm.updatePrefs { it.copy(autoUpdate = c) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentIndigo, checkedThumbColor = TextMain)
                        )
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    Text(s.subStyleTitle, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = AccentSky)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val fontOptions = st.availableFonts.ifEmpty {
                            listOf(
                                SubFontOption("default", "Default"),
                                SubFontOption("sans", "Sans-Serif"),
                                SubFontOption("serif", "Serif"),
                                SubFontOption("monospace", "Monospace")
                            )
                        }.map { it.key to it.label }
                        DropdownField(
                            label = s.subFont,
                            selectedKey = st.prefs.subFontKey,
                            options = fontOptions,
                            onSelect = { k -> vm.updateSubStyle { it.copy(subFontKey = k) } },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { fontPicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AccentSky.copy(alpha = 0.45f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text(s.importFont, color = AccentSky, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(s.subBold, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(
                            checked = st.prefs.subBold,
                            onCheckedChange = { c -> vm.updateSubStyle { it.copy(subBold = c) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentIndigo, checkedThumbColor = TextMain)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(s.subColor, color = TextMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        listOf("#FFFFFF", "#FDE68A", "#38BDF8", "#4ADE80").forEach { hex ->
                            val selected = st.prefs.subColorHex.equals(hex, ignoreCase = true)
                            val c = try { Color(android.graphics.Color.parseColor(hex)) } catch (_: Throwable) { Color.White }
                            Box(
                                modifier = Modifier
                                    .size(if (selected) 30.dp else 26.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(c)
                                    .then(
                                        if (selected) Modifier.border(2.5.dp, AccentSky, RoundedCornerShape(999.dp))
                                        else Modifier.border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(999.dp))
                                    )
                                    .clickable { vm.updateSubStyle { it.copy(subColorHex = hex) } }
                            )
                        }
                    }
                    Column(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(s.subBgOpacity, color = TextMuted, fontSize = 12.sp)
                            Text("${(st.prefs.subBgOpacity * 100).toInt()}%", color = AccentSky, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Slider(
                            value = st.prefs.subBgOpacity.coerceIn(0f, 1f),
                            onValueChange = { v -> vm.updateSubStyle { it.copy(subBgOpacity = v) } },
                            colors = SliderDefaults.colors(thumbColor = AccentSky, activeTrackColor = AccentSky),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Button(
                        onClick = { settingsOpen = false },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentSky, contentColor = BgCanvas),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(s.done, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Saved Projects ModalBottomSheet
        if (projectsOpen) {
            val pSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { projectsOpen = false },
                sheetState = pSheetState,
                containerColor = Color(0xFF10172B),
                contentColor = TextMain
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(s.savedProjects, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextMain)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(PrimaryGradient)
                            .clickable {
                                vm.newProject()
                                projectsOpen = false
                            }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = BgCanvas, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.newProject, color = BgCanvas, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        }
                    }
                    if (st.projects.isEmpty()) {
                        Text(
                            s.noProjects,
                            color = TextMuted,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    } else {
                        st.projects.forEach { proj ->
                            val isActive = proj.id == st.activeProjectId
                            Surface(
                                color = if (isActive) AccentSky.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isActive) AccentSky.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.10f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vm.openProject(proj.id)
                                        projectsOpen = false
                                    }
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(proj.name, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (proj.urlText.isNotBlank()) {
                                        Text(
                                            proj.urlText,
                                            color = TextMuted,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (proj.detectedLang.isNotBlank()) {
                                            Text(proj.detectedLang.uppercase(), fontSize = 10.sp, color = AccentSky, fontWeight = FontWeight.Bold)
                                        }
                                        Text("${proj.cuesCount} ${s.cues}", fontSize = 10.5.sp, color = TextMuted)
                                        if (proj.hasTranslations) {
                                            Text("• ${s.varTranslated}", fontSize = 10.5.sp, color = AccentViolet)
                                        }
                                        if (proj.hasMedia) {
                                            Text("• MP4", fontSize = 10.5.sp, color = OkEmerald)
                                        }
                                        Spacer(Modifier.weight(1f))
                                        TextButton(
                                            onClick = { renamingProj = proj },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(s.rename, fontSize = 11.sp, color = AccentSky)
                                        }
                                        TextButton(
                                            onClick = { vm.deleteProject(proj.id) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(s.delete, fontSize = 11.sp, color = ErrRose)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { projectsOpen = false },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = GlassInner, contentColor = TextMain),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(s.done) }
                }
            }
        }

        // Rename Project Dialog
        renamingProj?.let { p ->
            var nameVal by remember(p.id) { mutableStateOf(p.name) }
            AlertDialog(
                onDismissRequest = { renamingProj = null },
                containerColor = Color(0xFF121A2F),
                shape = RoundedCornerShape(20.dp),
                title = { Text(s.rename, fontWeight = FontWeight.Bold) },
                text = {
                    OutlinedTextField(
                        value = nameVal,
                        onValueChange = { nameVal = it },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            vm.renameProject(p.id, nameVal)
                            renamingProj = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentSky, contentColor = BgCanvas)
                    ) { Text(s.save, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { renamingProj = null }) { Text(s.cancel) }
                }
            )
        }

        // Inline Cue Edit Dialog
        st.editingCue?.let { cue ->
            var orig by remember(cue.id) { mutableStateOf(cue.text) }
            var tr by remember(cue.id) { mutableStateOf(cue.translation.orEmpty()) }
            AlertDialog(
                onDismissRequest = { vm.openCueEditor(null) },
                containerColor = Color(0xFF121A2F),
                shape = RoundedCornerShape(20.dp),
                title = { Text("${s.editCue} #${cue.id}", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = orig,
                            onValueChange = { orig = it },
                            label = { Text(s.originalText) },
                            maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tr,
                            onValueChange = { tr = it },
                            label = { Text(s.translatedText) },
                            maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { vm.saveEditedCue(cue.id, orig, tr) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentSky, contentColor = BgCanvas)
                    ) { Text(s.save, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { vm.openCueEditor(null) }) { Text(s.cancel) }
                }
            )
        }
    }
}

@Composable
private fun LangChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) AccentSky else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) BgCanvas else TextMuted
        )
    }
}

@Composable
private fun TabPill(
    label: String,
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (active) Color.White.copy(alpha = 0.13f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, contentDescription = null, tint = if (active) AccentSky else TextMuted, modifier = Modifier.size(15.dp))
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) TextMain else TextMuted)
        }
    }
}

@Composable
private fun StatMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 10.sp, color = TextMuted)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentSky, maxLines = 1)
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
            textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Black.copy(alpha = 0.32f),
                unfocusedContainerColor = Color.Black.copy(alpha = 0.24f),
                focusedBorderColor = AccentSky.copy(alpha = 0.7f),
                unfocusedBorderColor = Color.White.copy(alpha = 0.12f)
            ),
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
