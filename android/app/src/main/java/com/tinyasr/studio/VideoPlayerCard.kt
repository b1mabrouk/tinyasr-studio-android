package com.tinyasr.studio

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.io.File

fun fmtTimeShort(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
fun rememberExoPlayer(mediaUri: Uri?): ExoPlayer {
    val context = LocalContext.current
    val player = remember {
        val renderersFactory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory).build()
    }
    LaunchedEffect(mediaUri) {
        if (mediaUri != null) {
            player.setMediaItem(MediaItem.fromUri(mediaUri))
            player.prepare()
        } else {
            player.stop()
            player.clearMediaItems()
        }
    }
    DisposableEffect(Unit) {
        onDispose { player.release() }
    }
    return player
}

@Composable
private fun CompactPill(
    label: String,
    bgColor: Color = Color(0xFF1B2540).copy(alpha = 0.85f),
    textColor: Color = Color(0xFFF3F6FF),
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun ExoVideoSurface(
    player: ExoPlayer,
    useTextureView: Boolean,
    modifier: Modifier = Modifier
) {
    key(useTextureView) {
        AndroidView(
            factory = { ctx ->
                val layoutId = if (useTextureView) R.layout.player_texture_view else R.layout.player_surface_view
                (LayoutInflater.from(ctx).inflate(layoutId, null) as PlayerView).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    this.player = player
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
            },
            onRelease = { view ->
                if (view.player === player) view.player = null
            },
            modifier = modifier
        )
    }
}

@Composable
fun VideoPlayerStage(
    player: ExoPlayer,
    cues: List<Cue>,
    subDisplayMode: SubDisplayMode,
    subFontSp: Float,
    isFullscreen: Boolean,
    strings: UiStrings,
    subFontKey: String = "default",
    subBold: Boolean = true,
    subColorHex: String = "#FFFFFF",
    subBgOpacity: Float = 0.62f,
    onSubModeChange: (SubDisplayMode) -> Unit,
    onFontChange: (Float) -> Unit,
    onFullscreenToggle: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    val resolvedFontFamily = remember(subFontKey) {
        when {
            subFontKey == "sans" -> FontFamily.SansSerif
            subFontKey == "serif" -> FontFamily.Serif
            subFontKey == "monospace" -> FontFamily.Monospace
            subFontKey.startsWith("file:") -> {
                val fname = subFontKey.removePrefix("file:")
                val f = File(ProjectStore.fontsDir(ctx), fname)
                if (f.isFile) {
                    try { FontFamily(Typeface.createFromFile(f)) } catch (_: Throwable) { FontFamily.Default }
                } else FontFamily.Default
            }
            else -> FontFamily.Default
        }
    }
    val resolvedTextColor = remember(subColorHex) {
        try {
            Color(android.graphics.Color.parseColor(subColorHex))
        } catch (_: Throwable) {
            Color.White
        }
    }
    val resolvedWeight = if (subBold) FontWeight.Bold else FontWeight.Normal
    val resolvedBgColor = Color.Black.copy(alpha = subBgOpacity.coerceIn(0f, 1f))
    val resolvedSecBgColor = Color.Black.copy(alpha = (subBgOpacity * 0.8f).coerceIn(0f, 1f))
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var showFsControls by remember { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(1f) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var modeMenuOpen by remember { mutableStateOf(false) }
    var useTextureView by remember { mutableStateOf(false) }
    var videoWarning by remember { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                durMs = player.duration.coerceAtLeast(0L)
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                Log.i("TinyAsrPlayer", "onVideoSizeChanged: ${videoSize.width}x${videoSize.height}")
                if (videoSize.width > 0) {
                    videoWarning = null
                }
            }
            override fun onRenderedFirstFrame() {
                Log.i("TinyAsrPlayer", "onRenderedFirstFrame (useTextureView=$useTextureView)")
                videoWarning = null
            }
            override fun onTracksChanged(tracks: Tracks) {
                var hasVideoGroup = false
                var hasSelectedVideo = false
                for (group in tracks.groups) {
                    if (group.type == C.TRACK_TYPE_VIDEO) {
                        hasVideoGroup = true
                        val mime = if (group.length > 0) group.getTrackFormat(0).sampleMimeType else "unknown"
                        val supported = group.isSupported
                        val selected = group.isSelected
                        Log.i("TinyAsrPlayer", "video track: mime=$mime supported=$supported selected=$selected")
                        if (selected || supported) {
                            hasSelectedVideo = true
                        }
                    }
                }
                if (hasVideoGroup && !hasSelectedVideo) {
                    videoWarning = strings.codecUnsupported
                } else if (hasSelectedVideo) {
                    videoWarning = null
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                Log.e("TinyAsrPlayer", "onPlayerError: ${error.errorCodeName}", error)
                videoWarning = error.localizedMessage ?: error.errorCodeName
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            posMs = player.currentPosition.coerceAtLeast(0L)
            val d = player.duration
            if (d > 0) durMs = d
            delay(50L)
        }
    }

    LaunchedEffect(showFsControls, isPlaying, isFullscreen) {
        if (isFullscreen && isPlaying && showFsControls) {
            delay(3000L)
            showFsControls = false
        }
    }

    val nowSec = posMs / 1000f
    val activeCue = remember(cues, (nowSec * 20).toInt()) {
        cues.firstOrNull { nowSec >= it.start && nowSec <= it.end + 0.05f }
    }

    val outlineShadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 8f)
    val fontScale = if (isFullscreen) 1.32f else 1f

    val subModeLabel = when (subDisplayMode) {
        SubDisplayMode.BOTH -> strings.subBoth
        SubDisplayMode.TRANSLATED -> strings.subTr
        SubDisplayMode.ORIGINAL -> strings.subOrig
        SubDisplayMode.OFF -> strings.subOff
    }

    val subtitleOverlay: @Composable (Modifier) -> Unit = { overlayMod ->
        if (subDisplayMode != SubDisplayMode.OFF && activeCue != null) {
            val tr = activeCue.translation?.trim().orEmpty()
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = overlayMod.padding(horizontal = 12.dp)
            ) {
                val primaryText = when (subDisplayMode) {
                    SubDisplayMode.TRANSLATED -> tr.ifEmpty { activeCue.text }
                    SubDisplayMode.ORIGINAL -> activeCue.text
                    SubDisplayMode.BOTH -> tr.ifEmpty { activeCue.text }
                    SubDisplayMode.OFF -> ""
                }
                if (primaryText.isNotEmpty()) {
                    Text(
                        text = primaryText,
                        style = TextStyle(
                            color = resolvedTextColor,
                            fontFamily = resolvedFontFamily,
                            fontSize = (subFontSp * fontScale).sp,
                            fontWeight = resolvedWeight,
                            textAlign = TextAlign.Center,
                            textDirection = TextDirection.Content,
                            shadow = outlineShadow
                        ),
                        modifier = Modifier
                            .background(resolvedBgColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
                if (subDisplayMode == SubDisplayMode.BOTH && tr.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = activeCue.text,
                        style = TextStyle(
                            color = Color(0xFFFDE68A),
                            fontFamily = resolvedFontFamily,
                            fontSize = (subFontSp * fontScale * 0.78f).sp,
                            fontWeight = if (subBold) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            textDirection = TextDirection.Content,
                            shadow = outlineShadow
                        ),
                        modifier = Modifier
                            .background(resolvedSecBgColor, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }

    val speedPill: @Composable (Color) -> Unit = { bg ->
        Box {
            CompactPill(label = "${speed}×", bgColor = bg) { speedMenuOpen = true }
            DropdownMenu(expanded = speedMenuOpen, onDismissRequest = { speedMenuOpen = false }) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                    DropdownMenuItem(
                        text = { Text("${s}×") },
                        onClick = {
                            speed = s
                            player.playbackParameters = PlaybackParameters(s)
                            speedMenuOpen = false
                        }
                    )
                }
            }
        }
    }

    val subModePill: @Composable (Color) -> Unit = { bg ->
        Box {
            CompactPill(label = subModeLabel, bgColor = bg, textColor = Color(0xFF38BDF8)) { modeMenuOpen = true }
            DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                listOf(
                    SubDisplayMode.BOTH to strings.subBoth,
                    SubDisplayMode.TRANSLATED to strings.subTr,
                    SubDisplayMode.ORIGINAL to strings.subOrig,
                    SubDisplayMode.OFF to strings.subOff
                ).forEach { (m, l) ->
                    DropdownMenuItem(
                        text = { Text(l) },
                        onClick = {
                            onSubModeChange(m)
                            modeMenuOpen = false
                        }
                    )
                }
            }
        }
    }

    if (isFullscreen) {
        val activity = LocalContext.current as? Activity
        DisposableEffect(Unit) {
            val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val actController = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
            actController?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            actController?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                actController?.show(WindowInsetsCompat.Type.systemBars())
                activity?.requestedOrientation = prevOrientation
            }
        }
        Dialog(
            onDismissRequest = { onFullscreenToggle(false) },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            val dialogView = LocalView.current
            DisposableEffect(dialogView) {
                val dlgWindow = (dialogView.parent as? DialogWindowProvider)?.window
                val dlgController = dlgWindow?.let { WindowCompat.getInsetsController(it, dialogView) }
                dlgController?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                dlgController?.hide(WindowInsetsCompat.Type.systemBars())
                onDispose {
                    dlgController?.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { showFsControls = !showFsControls }
            ) {
                ExoVideoSurface(
                    player = player,
                    useTextureView = useTextureView,
                    modifier = Modifier.fillMaxSize()
                )

                videoWarning?.let { warnText ->
                    Text(
                        text = warnText,
                        color = Color(0xFFFDE68A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 16.dp)
                            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                subtitleOverlay(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (showFsControls) 82.dp else 20.dp)
                )

                if (showFsControls) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(Modifier.fillMaxSize()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                val pillBg = Color(0xFF131B32).copy(alpha = 0.84f)
                                speedPill(pillBg)
                                subModePill(pillBg)
                                CompactPill(label = if (useTextureView) "TV" else "SV", bgColor = pillBg) {
                                    useTextureView = !useTextureView
                                }
                                CompactPill(label = "A-", bgColor = pillBg) { onFontChange(-2f) }
                                CompactPill(label = "A+", bgColor = pillBg) { onFontChange(+2f) }
                            }

                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                                        )
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Slider(
                                    value = if (durMs > 0) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f,
                                    onValueChange = { frac ->
                                        if (durMs > 0) player.seekTo((frac * durMs).toLong())
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color(0xFF38BDF8),
                                        activeTrackColor = Color(0xFF38BDF8),
                                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                    ),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(24.dp)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    IconButton(
                                        onClick = { if (player.isPlaying) player.pause() else player.play() },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(
                                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "Play/Pause",
                                            tint = Color.White
                                        )
                                    }
                                    Text(
                                        "${fmtTimeShort(posMs)} / ${fmtTimeShort(durMs)}",
                                        color = Color.White,
                                        fontSize = 12.sp
                                    )
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = { onFullscreenToggle(false) },
                                        modifier = Modifier
                                            .size(38.dp)
                                            .background(Color(0xFF131B32).copy(alpha = 0.84f), RoundedCornerShape(8.dp))
                                            .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(8.dp))
                                    ) {
                                        Icon(
                                            Icons.Default.FullscreenExit,
                                            contentDescription = strings.fullscreen,
                                            tint = Color(0xFF38BDF8),
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        // Portrait Mode: defaults to SurfaceView (best compatibility on WSA-Next & older Android)
        // with optional SV/TV toggle. Controls live CLEANLY BELOW the video so Fullscreen is always visible!
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .let { if (useTextureView) it.clip(RoundedCornerShape(10.dp)) else it }
                    .background(Color.Black)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { if (player.isPlaying) player.pause() else player.play() }
            ) {
                ExoVideoSurface(
                    player = player,
                    useTextureView = useTextureView,
                    modifier = Modifier.fillMaxSize()
                )

                videoWarning?.let { warnText ->
                    Text(
                        text = warnText,
                        color = Color(0xFFFDE68A),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 14.dp)
                            .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                subtitleOverlay(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp)
                )
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Slider(
                        value = if (durMs > 0) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f,
                        onValueChange = { frac ->
                            if (durMs > 0) player.seekTo((frac * durMs).toLong())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF38BDF8),
                            activeTrackColor = Color(0xFF38BDF8),
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                        ),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(22.dp)
                    )

                    // Row 1: Play/Pause + Time + Prominent Fullscreen Button (ALWAYS visible in portrait!)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF6366F1)))
                                )
                                .clickable { if (player.isPlaying) player.pause() else player.play() }
                        ) {
                            Icon(
                                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color(0xFF070913),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.width(9.dp))
                        Text(
                            "${fmtTimeShort(posMs)} / ${fmtTimeShort(durMs)}",
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.weight(1f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFF38BDF8).copy(alpha = 0.18f))
                                .clickable { onFullscreenToggle(true) }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                Icons.Default.Fullscreen,
                                contentDescription = strings.fullscreen,
                                tint = Color(0xFF7DD3FC),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                strings.fullscreen,
                                color = Color(0xFF7DD3FC),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    // Row 2: Compact pills for Speed, Subtitle Mode, Surface/Texture toggle, and Font Size
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val pillBg = Color.White.copy(alpha = 0.08f)
                        speedPill(pillBg)
                        subModePill(pillBg)
                        CompactPill(label = if (useTextureView) "TV" else "SV", bgColor = pillBg) {
                            useTextureView = !useTextureView
                        }
                        Spacer(Modifier.weight(1f))
                        CompactPill(label = "A-", bgColor = pillBg) { onFontChange(-2f) }
                        CompactPill(label = "A+", bgColor = pillBg) { onFontChange(+2f) }
                    }
                }
            }
        }
    }
}
