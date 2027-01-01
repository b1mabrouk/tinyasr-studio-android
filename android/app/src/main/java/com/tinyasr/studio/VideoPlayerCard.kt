package com.tinyasr.studio

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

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
        ExoPlayer.Builder(context).build()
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
fun VideoPlayerStage(
    player: ExoPlayer,
    cues: List<Cue>,
    subDisplayMode: SubDisplayMode,
    subFontSp: Float,
    isFullscreen: Boolean,
    strings: UiStrings,
    onSubModeChange: (SubDisplayMode) -> Unit,
    onFontChange: (Float) -> Unit,
    onFullscreenToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(1f) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var modeMenuOpen by remember { mutableStateOf(false) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                durMs = player.duration.coerceAtLeast(0L)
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

    LaunchedEffect(showControls, isPlaying, isFullscreen) {
        if (isFullscreen && isPlaying && showControls) {
            delay(2800L)
            showControls = false
        }
    }

    val nowSec = posMs / 1000f
    val activeCue = remember(cues, (nowSec * 20).toInt()) {
        cues.firstOrNull { nowSec >= it.start && nowSec <= it.end + 0.05f }
    }

    val outlineShadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 8f)
    val fontScale = if (isFullscreen) 1.32f else 1f

    val stageContent: @Composable () -> Unit = {
        Box(
            modifier = modifier
                .background(Color.Black)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) { showControls = !showControls }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        this.player = player
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize()
            )

            // Broadcast-styled Live Subtitle Overlay (stays visible even in fullscreen!)
            if (subDisplayMode != SubDisplayMode.OFF && activeCue != null) {
                val tr = activeCue.translation?.trim().orEmpty()
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = if (showControls) 84.dp else 20.dp
                        )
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
                                color = Color.White,
                                fontSize = (subFontSp * fontScale).sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                textDirection = TextDirection.Content,
                                shadow = outlineShadow
                            ),
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    if (subDisplayMode == SubDisplayMode.BOTH && tr.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = activeCue.text,
                            style = TextStyle(
                                color = Color(0xFFFDE68A),
                                fontSize = (subFontSp * fontScale * 0.78f).sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                textDirection = TextDirection.Content,
                                shadow = outlineShadow
                            ),
                            modifier = Modifier
                                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Custom Controls Overlay
            if (showControls) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp)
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
                        modifier = Modifier.height(22.dp)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(
                            onClick = {
                                if (player.isPlaying) player.pause() else player.play()
                            },
                            modifier = Modifier.size(34.dp)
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
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.weight(1f))

                        // Speed menu
                        Box {
                            TextButton(onClick = { speedMenuOpen = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Text("${speed}×", color = Color.White, fontSize = 11.sp)
                            }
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

                        // Subtitle mode menu
                        Box {
                            TextButton(onClick = { modeMenuOpen = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                val lbl = when (subDisplayMode) {
                                    SubDisplayMode.BOTH -> strings.subBoth
                                    SubDisplayMode.TRANSLATED -> strings.subTr
                                    SubDisplayMode.ORIGINAL -> strings.subOrig
                                    SubDisplayMode.OFF -> strings.subOff
                                }
                                Text(lbl, color = Color(0xFF38BDF8), fontSize = 11.sp)
                            }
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

                        TextButton(onClick = { onFontChange(-2f) }, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.defaultMinSize(minWidth = 28.dp)) {
                            Text("A-", color = Color.White, fontSize = 11.sp)
                        }
                        TextButton(onClick = { onFontChange(+2f) }, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.defaultMinSize(minWidth = 28.dp)) {
                            Text("A+", color = Color.White, fontSize = 11.sp)
                        }

                        IconButton(
                            onClick = { onFullscreenToggle(!isFullscreen) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = "Fullscreen",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }

    if (isFullscreen) {
        val activity = LocalContext.current as? Activity
        DisposableEffect(Unit) {
            val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val controller = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                activity?.requestedOrientation = prevOrientation
            }
        }
        Dialog(
            onDismissRequest = { onFullscreenToggle(false) },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                stageContent()
            }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(12.dp))
        ) {
            stageContent()
        }
    }
}
