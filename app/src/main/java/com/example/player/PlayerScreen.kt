package com.example.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.UserSettings
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.StatusLive
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    item: MediaItemUi,
    settings: UserSettings,
    onClose: () -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    onPersistProgress: (positionMs: Long, durationMs: Long) -> Unit,
    onRequestPip: () -> Unit
) {
    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }

    val controller = remember(
        item.id,
        settings.qualityPreference,
        settings.connectionTimeoutSec,
        settings.dnsMode,
        settings.effectiveDnsConfig
    ) {
        NisouPlayerController(context, settings, onPersistProgress)
    }

    val playbackState by controller.playbackState.collectAsStateWithLifecycle()
    val audioTracks by controller.audioTracks.collectAsStateWithLifecycle()
    val subtitleTracks by controller.subtitleTracks.collectAsStateWithLifecycle()
    val videoQualities by controller.videoQualities.collectAsStateWithLifecycle()
    val positionMs by controller.positionMs.collectAsStateWithLifecycle()
    val durationMs by controller.durationMs.collectAsStateWithLifecycle()

    var controlsVisible by remember { mutableStateOf(true) }
    var activeTrackDialog by remember { mutableStateOf<String?>(null) }
    var volumeFraction by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume)
    }
    var brightnessFraction by remember { mutableFloatStateOf(0.75f) }
    var showSliders by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(item.id) {
        controller.load(item)
        focusRequester.requestFocus()
    }

    LaunchedEffect(controlsVisible, playbackState, activeTrackDialog) {
        if (controlsVisible && activeTrackDialog == null && playbackState is PlaybackUiState.Ready &&
            (playbackState as PlaybackUiState.Ready).isPlaying
        ) {
            delay(5000L)
            controlsVisible = false
        }
    }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    BackHandler { onClose() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            controlsVisible = true
                            controller.togglePlayPause()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            controlsVisible = true
                            controller.seekBy(-10_000L)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            controlsVisible = true
                            controller.seekBy(10_000L)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            controlsVisible = !controlsVisible
                            true
                        }
                        KeyEvent.KEYCODE_BACK -> {
                            onClose()
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .clickable { controlsVisible = !controlsVisible }
            .testTag("player_root")
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = controller.exoPlayer
                    subtitleView?.apply {
                        setStyle(
                            CaptionStyleCompat(
                                android.graphics.Color.WHITE,
                                android.graphics.Color.parseColor("#AA06070B"),
                                android.graphics.Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                android.graphics.Color.BLACK,
                                null
                            )
                        )
                        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, settings.subtitleSizeSp.toFloat())
                    }
                }
            },
            update = { view ->
                view.player = controller.exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )

        // Buffering / Reconnecting center feedback
        when (val st = playbackState) {
            is PlaybackUiState.Buffering -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = GoldPrimary, strokeWidth = 3.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.player_buffering),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            is PlaybackUiState.Reconnecting -> {
                Surface(
                    color = ObsidianSurface.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = GoldPrimary,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "${stringResource(R.string.player_reconnecting)} (${st.attempt}/${st.maxAttempts})",
                            color = Color.White
                        )
                    }
                }
            }
            is PlaybackUiState.Error -> {
                Surface(
                    color = ObsidianSurface.copy(alpha = 0.96f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .testTag("player_error_panel")
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.player_error_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "${st.code}: ${st.message}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { controller.retry() },
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                                modifier = Modifier.testTag("player_retry_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.player_retry_stream))
                            }
                            TextButton(onClick = onClose) {
                                Text(stringResource(R.string.action_back), color = Color.White)
                            }
                        }
                    }
                }
            }
            else -> Unit
        }

        // Controls overlay
        AnimatedVisibility(
            visible = controlsVisible && playbackState !is PlaybackUiState.Error,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.78f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.85f)
                            )
                        )
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("player_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = Color.White
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (item.mediaType == MediaType.LIVE) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(StatusLive)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.player_live),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (item.category.isNotBlank()) {
                                Text(
                                    text = item.category,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.8f),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    IconButton(onClick = { onToggleFavorite(item) }) {
                        Icon(
                            if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = stringResource(R.string.sec_favorites),
                            tint = if (item.isFavorite) GoldPrimary else Color.White
                        )
                    }
                    IconButton(onClick = { showSliders = !showSliders }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = stringResource(R.string.player_volume),
                            tint = if (showSliders) GoldPrimary else Color.White
                        )
                    }
                    IconButton(onClick = onRequestPip) {
                        Icon(
                            Icons.Rounded.PictureInPictureAlt,
                            contentDescription = stringResource(R.string.player_fullscreen),
                            tint = Color.White
                        )
                    }
                }

                // Optional Volume & Brightness Drawer
                if (showSliders) {
                    Surface(
                        color = ObsidianSurface.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 20.dp)
                            .width(220.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.player_volume), color = Color.White, style = MaterialTheme.typography.labelMedium)
                            }
                            Slider(
                                value = volumeFraction,
                                onValueChange = { frac ->
                                    volumeFraction = frac
                                    val vol = (frac * maxVolume).toInt().coerceIn(0, maxVolume)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0)
                                },
                                colors = SliderDefaults.colors(thumbColor = GoldPrimary, activeTrackColor = GoldPrimary)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.BrightnessMedium, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.player_brightness), color = Color.White, style = MaterialTheme.typography.labelMedium)
                            }
                            Slider(
                                value = brightnessFraction,
                                onValueChange = { frac ->
                                    brightnessFraction = frac
                                    val act = context as? Activity
                                    act?.window?.attributes = act?.window?.attributes?.apply {
                                        screenBrightness = frac.coerceIn(0.05f, 1.0f)
                                    }
                                },
                                colors = SliderDefaults.colors(thumbColor = GoldPrimary, activeTrackColor = GoldPrimary)
                            )
                        }
                    }
                }

                // Center Play/Pause + Seek
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.mediaType != MediaType.LIVE) {
                        IconButton(
                            onClick = { controller.seekBy(-10_000L) },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                        ) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    val isPlaying = (playbackState as? PlaybackUiState.Ready)?.isPlaying == true
                    IconButton(
                        onClick = { controller.togglePlayPause() },
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(GoldPrimary)
                            .testTag("player_play_pause_button")
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.action_play),
                            tint = ObsidianVoid,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    if (item.mediaType != MediaType.LIVE) {
                        IconButton(
                            onClick = { controller.seekBy(10_000L) },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                        ) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }

                // Bottom Bar: Seekbar + Track Pickers
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    if (item.mediaType != MediaType.LIVE && durationMs > 0L) {
                        Slider(
                            value = positionMs.coerceIn(0L, durationMs).toFloat(),
                            valueRange = 0f..durationMs.toFloat(),
                            onValueChange = { controller.seekTo(it.toLong()) },
                            colors = SliderDefaults.colors(thumbColor = GoldPrimary, activeTrackColor = GoldPrimary)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(formatTime(positionMs), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                            Text(formatTime(durationMs), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { activeTrackDialog = "AUDIO" }) {
                            Icon(Icons.Rounded.Audiotrack, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.player_audio_track), color = Color.White)
                        }
                        TextButton(onClick = { activeTrackDialog = "SUBS" }) {
                            Icon(Icons.Rounded.Subtitles, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.player_subtitles), color = Color.White)
                        }
                        TextButton(onClick = { activeTrackDialog = "QUALITY" }) {
                            Icon(Icons.Rounded.HighQuality, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.player_quality), color = Color.White)
                        }
                    }
                }
            }
        }
    }

    // Track selection modal
    if (activeTrackDialog != null) {
        val (title, options, onSelect) = when (activeTrackDialog) {
            "AUDIO" -> Triple(
                stringResource(R.string.player_audio_track),
                audioTracks.ifEmpty { listOf(TrackOption("default", stringResource(R.string.player_no_tracks), isSelected = true)) },
                { opt: TrackOption -> controller.selectAudioTrack(opt) }
            )
            "SUBS" -> Triple(
                stringResource(R.string.player_subtitles),
                subtitleTracks.ifEmpty { listOf(TrackOption("off", stringResource(R.string.player_subtitles_off), isSelected = true)) },
                { opt: TrackOption -> controller.selectSubtitleTrack(opt) }
            )
            else -> Triple(
                stringResource(R.string.player_quality),
                videoQualities.ifEmpty { listOf(TrackOption("auto", "Auto", isSelected = true)) },
                { opt: TrackOption -> controller.selectVideoQuality(opt) }
            )
        }
        AlertDialog(
            onDismissRequest = { activeTrackDialog = null },
            containerColor = ObsidianSurface,
            title = { Text(title, color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (option.isSelected) GoldPrimary.copy(alpha = 0.2f) else Color.Transparent
                                )
                                .clickable {
                                    onSelect(option)
                                    activeTrackDialog = null
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = option.label,
                                color = if (option.isSelected) GoldPrimary else Color.White,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activeTrackDialog = null }) {
                    Text(stringResource(R.string.action_cancel), color = GoldPrimary)
                }
            }
        )
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
