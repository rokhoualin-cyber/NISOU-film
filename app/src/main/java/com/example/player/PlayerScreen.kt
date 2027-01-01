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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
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
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.PlayerUserAgentPreset
import com.example.core.model.StreamFormatPreference
import com.example.core.model.UserSettings
import com.example.core.network.XtreamAccountDiagnostics
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.StatusLive
import com.example.ui.theme.StatusWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    item: MediaItemUi,
    settings: UserSettings,
    onClose: () -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    onPersistProgress: (MediaItemUi, positionMs: Long, durationMs: Long) -> Unit,
    onRequestPip: () -> Unit,
    onDiagnoseAccount: (suspend (MediaItemUi) -> XtreamAccountDiagnostics?)? = null,
    onResolveStreamUrl: (suspend (MediaItemUi) -> MediaItemUi)? = null,
    hasPrevious: Boolean = false,
    hasNext: Boolean = false,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    queuePositionLabel: String? = null
) {
    val context = LocalContext.current
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    val maxVolume = remember(audioManager) {
        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    }
    val activity = context as? Activity
    val originalBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: -1f
    }

    // Latest queue callbacks without recreating the controller on every recomposition.
    val latestHasNext by rememberUpdatedState(hasNext)
    val latestOnNext by rememberUpdatedState(onNext)
    val latestMediaType by rememberUpdatedState(item.mediaType)

    // One controller per player session; channel/episode switches reuse the same ExoPlayer instance
    // and release the previous stream inside load(), preventing overlapping players.
    val controller = remember {
        NisouPlayerController(
            context = context,
            settings = settings,
            onProgressPersist = { playedItem, pos, dur ->
                onPersistProgress(playedItem, pos, dur)
            },
            onDiagnoseAccount = onDiagnoseAccount,
            onResolveStreamUrl = onResolveStreamUrl,
            onPlaybackEnded = {
                // Binge-friendly: advance only between series episodes; movies/live never auto-zap.
                if (latestMediaType == MediaType.SERIES && latestHasNext && latestOnNext != null) {
                    latestOnNext?.invoke()
                }
            }
        )
    }

    val activePlayer by controller.activePlayer.collectAsStateWithLifecycle()
    val audioFallbackNotice by controller.audioFallbackNotice.collectAsStateWithLifecycle()
    val playbackState by controller.playbackState.collectAsStateWithLifecycle()
    val audioTracks by controller.audioTracks.collectAsStateWithLifecycle()
    val subtitleTracks by controller.subtitleTracks.collectAsStateWithLifecycle()
    val videoQualities by controller.videoQualities.collectAsStateWithLifecycle()
    val positionMs by controller.positionMs.collectAsStateWithLifecycle()
    val durationMs by controller.durationMs.collectAsStateWithLifecycle()

    var controlsVisible by remember { mutableStateOf(true) }
    var activeTrackDialog by remember { mutableStateOf<String?>(null) }
    var overrideFormat by remember(item.id, settings.streamFormatPreference) {
        mutableStateOf(settings.streamFormatPreference)
    }
    var overrideUa by remember(item.id, settings.playerUserAgentPreset) {
        mutableStateOf(settings.playerUserAgentPreset)
    }
    var volumeFraction by remember {
        mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume)
    }
    var brightnessFraction by remember { mutableFloatStateOf(0.75f) }
    var showSliders by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }

    val rootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    var wasInError by remember { mutableStateOf(false) }

    fun wakeControls() {
        controlsVisible = true
        interactionTick++
    }

    val goPrevious: () -> Unit = {
        if (hasPrevious && onPrevious != null) {
            onPrevious.invoke()
            controlsVisible = true
            interactionTick++
        }
    }
    val goNext: () -> Unit = {
        if (hasNext && onNext != null) {
            onNext.invoke()
            controlsVisible = true
            interactionTick++
        }
    }

    LaunchedEffect(item.id) {
        controlsVisible = true
        activeTrackDialog = null
        showSliders = false
        controller.load(item)
        delay(60L)
        runCatching { rootFocus.requestFocus() }
    }

    LaunchedEffect(controlsVisible, playbackState, activeTrackDialog, interactionTick) {
        val readyPlaying = (playbackState as? PlaybackUiState.Ready)?.isPlaying == true
        if (controlsVisible && activeTrackDialog == null && readyPlaying) {
            delay(6000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            runCatching { rootFocus.requestFocus() }
        }
    }

    // Keep the display awake only while video is actively playing (live TV / movies).
    val isActivelyPlaying = (playbackState as? PlaybackUiState.Ready)?.isPlaying == true
    DisposableEffect(isActivelyPlaying) {
        val window = activity?.window
        if (isActivelyPlaying && window != null) {
            runCatching { window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        onDispose {
            if (window != null) {
                runCatching { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }
        }
    }

    LaunchedEffect(playbackState is PlaybackUiState.Error) {
        val inError = playbackState is PlaybackUiState.Error
        if (inError) {
            wasInError = true
            delay(80L)
            runCatching { retryFocus.requestFocus() }
        } else if (wasInError) {
            wasInError = false
            delay(80L)
            runCatching { rootFocus.requestFocus() }
        }
    }

    // Player lifecycle: leaving the app pauses playback unless we are in Picture-in-Picture.
    // Returning to the app never auto-resumes behind the user's back.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val inPip = activity?.isInPictureInPictureMode == true
                val currentlyPlaying =
                    (controller.playbackState.value as? PlaybackUiState.Ready)?.isPlaying == true
                if (!inPip && currentlyPlaying) {
                    runCatching { controller.pause() }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(controller) {
        onDispose {
            controller.release()
            // Restore the system-managed window brightness when leaving the player.
            runCatching {
                val act = context as? Activity
                act?.window?.let { win ->
                    win.attributes = win.attributes.apply { screenBrightness = originalBrightness }
                }
            }
        }
    }

    BackHandler { onClose() }

    fun retryCurrent() {
        if (item.mediaType == MediaType.LIVE) {
            controller.retryWithOverride(overrideFormat, overrideUa)
        } else {
            controller.retry()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { event ->
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    val inError = playbackState is PlaybackUiState.Error
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            when {
                                inError -> retryCurrent()
                                !controlsVisible -> wakeControls()
                                else -> {
                                    controller.togglePlayPause()
                                    wakeControls()
                                }
                            }
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                        KeyEvent.KEYCODE_MEDIA_PLAY,
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            if (!inError) {
                                controller.togglePlayPause()
                                wakeControls()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (!inError && controlsVisible) {
                                if (item.mediaType == MediaType.LIVE) goPrevious() else controller.seekBy(-10_000L)
                                wakeControls()
                            } else if (!inError) {
                                wakeControls()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!inError && controlsVisible) {
                                if (item.mediaType == MediaType.LIVE) goNext() else controller.seekBy(10_000L)
                                wakeControls()
                            } else if (!inError) {
                                wakeControls()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (!inError) {
                                if (controlsVisible) {
                                    runCatching { playPauseFocus.requestFocus() }
                                } else {
                                    wakeControls()
                                }
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (!inError) {
                                if (controlsVisible) controlsVisible = false else wakeControls()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            if (!inError) goNext()
                            true
                        }
                        KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            if (!inError) goPrevious()
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            if (!inError) {
                                controller.seekBy(30_000L)
                                wakeControls()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (!inError) {
                                controller.seekBy(-30_000L)
                                wakeControls()
                            }
                            true
                        }
                        KeyEvent.KEYCODE_BACK -> {
                            when {
                                activeTrackDialog != null -> activeTrackDialog = null
                                showSliders -> showSliders = false
                                else -> onClose()
                            }
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .clickable {
                if (controlsVisible) controlsVisible = false else wakeControls()
            }
            .testTag("player_root")
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = activePlayer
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
                if (view.player !== activePlayer) {
                    view.player = activePlayer
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        audioFallbackNotice?.let { notice ->
            val noticeText = when (notice) {
                AudioFallbackNotice.SAFE_STEREO -> stringResource(R.string.player_audio_safe_stereo)
                AudioFallbackNotice.MUTED_FALLBACK -> stringResource(R.string.player_audio_muted_fallback)
            }
            val noticeIcon = when (notice) {
                AudioFallbackNotice.SAFE_STEREO -> Icons.Rounded.Audiotrack
                AudioFallbackNotice.MUTED_FALLBACK -> Icons.AutoMirrored.Rounded.VolumeOff
            }
            val noticeTint = when (notice) {
                AudioFallbackNotice.SAFE_STEREO -> GoldPrimary
                AudioFallbackNotice.MUTED_FALLBACK -> StatusWarning
            }
            Surface(
                color = ObsidianSurface.copy(alpha = 0.86f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 66.dp, start = 16.dp, end = 16.dp)
                    .testTag("player_audio_fallback_notice")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(noticeIcon, contentDescription = null, tint = noticeTint, modifier = Modifier.size(16.dp))
                    Text(
                        text = noticeText,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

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
                    modifier = Modifier
                        .align(Alignment.Center)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 24.dp)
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
                        val modeSuffix = st.detailLabel.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        Text(
                            text = "${stringResource(R.string.player_reconnecting)} (${st.attempt}/${st.maxAttempts})$modeSuffix",
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            is PlaybackUiState.Error -> {
                val diag = st.accountDiagnostics
                val localizedHint = when {
                    diag?.isAccountBlocked == true ->
                        "${stringResource(R.string.player_error_account_blocked)} (${diag.status})"
                    diag?.isConnectionsFull == true ->
                        "${stringResource(R.string.player_error_max_conn)} (${diag.activeConnections}/${diag.maxConnections})"
                    st.code == "AUDIO_TRACK_ERROR" ->
                        stringResource(R.string.player_error_audio_hint)
                    st.httpStatusCode == 456 || st.httpStatusCode == 458 ->
                        stringResource(R.string.player_error_456_hint)
                    st.httpStatusCode == 401 || st.httpStatusCode == 403 || st.httpStatusCode == 511 ->
                        stringResource(R.string.sub_status_auth_error)
                    else -> st.suggestion
                }
                Surface(
                    color = ObsidianSurface.copy(alpha = 0.96f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(18.dp)
                        .widthIn(max = 520.dp)
                        .testTag("player_error_panel")
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = stringResource(R.string.player_error_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "${st.code}: ${st.message}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.92f),
                            textAlign = TextAlign.Center
                        )
                        if (localizedHint.isNotBlank()) {
                            Text(
                                text = localizedHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }

                        // Real Panel & Stream Diagnostics Card
                        if (st.isDiagnosingAccount || diag != null || !st.responseHeadersSummary.isNullOrBlank() || st.triedModes.isNotEmpty()) {
                            Surface(
                                color = RoyalMidnight.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.player_diag_title),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = GoldPrimary
                                    )
                                    if (st.isDiagnosingAccount) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = GoldPrimary,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.player_diag_checking),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (diag != null) {
                                        val connColor = if (diag.isConnectionsFull) MaterialTheme.colorScheme.error else EmeraldBright
                                        val statusColor = if (diag.isAccountBlocked) MaterialTheme.colorScheme.error else EmeraldBright
                                        Text(
                                            text = "Status: ${diag.status}${if (diag.isTrial) " (Trial)" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = statusColor
                                        )
                                        if (diag.maxConnections != null) {
                                            Text(
                                                text = "Connections: ${diag.activeConnections ?: "?"} / ${diag.maxConnections}" +
                                                    if (diag.isConnectionsFull) " (FULL)" else "",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = connColor
                                            )
                                        }
                                        if (diag.allowedOutputFormats.isNotEmpty()) {
                                            Text(
                                                text = "Allowed: ${diag.allowedOutputFormats.joinToString(", ").uppercase()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.85f)
                                            )
                                        }
                                        diag.expiryEpochMs?.let { exp ->
                                            val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
                                            Text(
                                                text = "Expires: ${fmt.format(Date(exp))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.8f)
                                            )
                                        }
                                        if (diag.serverMessage.isNotBlank()) {
                                            Text(
                                                text = "Panel: ${diag.serverMessage}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = StatusWarning
                                            )
                                        }
                                    }
                                    if (!st.responseHeadersSummary.isNullOrBlank()) {
                                        Text(
                                            text = st.responseHeadersSummary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (st.triedModes.isNotEmpty()) {
                                        Text(
                                            text = "Tried: ${st.triedModes.joinToString(" → ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        // Quick one-tap Format & User-Agent overrides
                        if (item.mediaType == MediaType.LIVE) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.player_format_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GoldPrimary
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(StreamFormatPreference.entries) { fmt ->
                                        FilterChip(
                                            selected = overrideFormat == fmt,
                                            onClick = { overrideFormat = fmt },
                                            label = { Text(fmt.label, maxLines = 1) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = GoldPrimary,
                                                selectedLabelColor = ObsidianVoid
                                            )
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.player_ua_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GoldPrimary
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(PlayerUserAgentPreset.entries) { ua ->
                                        FilterChip(
                                            selected = overrideUa == ua,
                                            onClick = { overrideUa = ua },
                                            label = { Text(ua.label, maxLines = 1) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = GoldPrimary,
                                                selectedLabelColor = ObsidianVoid
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { retryCurrent() },
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                                modifier = Modifier
                                    .focusRequester(retryFocus)
                                    .tvFocusRing(RoundedCornerShape(999.dp))
                                    .testTag("player_retry_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.player_retry_stream), maxLines = 1)
                            }
                            TextButton(
                                onClick = onClose,
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(999.dp))
                            ) {
                                Text(stringResource(R.string.action_back), color = Color.White, maxLines = 1)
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
                        modifier = Modifier
                            .tvFocusRing(CircleShape)
                            .testTag("player_back_button")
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
                            if (!queuePositionLabel.isNullOrBlank()) {
                                Text(
                                    text = queuePositionLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = GoldPrimary.copy(alpha = 0.92f),
                                    maxLines = 1
                                )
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
                    if (hasPrevious && onPrevious != null) {
                        IconButton(
                            onClick = goPrevious,
                            modifier = Modifier
                                .tvFocusRing(CircleShape)
                                .testTag("player_previous_button")
                        ) {
                            Icon(
                                Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.player_previous),
                                tint = Color.White
                            )
                        }
                    }
                    if (hasNext && onNext != null) {
                        IconButton(
                            onClick = goNext,
                            modifier = Modifier
                                .tvFocusRing(CircleShape)
                                .testTag("player_next_button")
                        ) {
                            Icon(
                                Icons.Rounded.SkipNext,
                                contentDescription = stringResource(R.string.player_next),
                                tint = Color.White
                            )
                        }
                    }
                    IconButton(
                        onClick = { onToggleFavorite(item) },
                        modifier = Modifier.tvFocusRing(CircleShape)
                    ) {
                        Icon(
                            if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = stringResource(R.string.sec_favorites),
                            tint = if (item.isFavorite) GoldPrimary else Color.White
                        )
                    }
                    IconButton(
                        onClick = { showSliders = !showSliders },
                        modifier = Modifier.tvFocusRing(CircleShape)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = stringResource(R.string.player_volume),
                            tint = if (showSliders) GoldPrimary else Color.White
                        )
                    }
                    IconButton(
                        onClick = onRequestPip,
                        modifier = Modifier.tvFocusRing(CircleShape)
                    ) {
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
                                    runCatching {
                                        val act = context as? Activity
                                        act?.window?.let { win ->
                                            win.attributes = win.attributes.apply {
                                                screenBrightness = frac.coerceIn(0.05f, 1.0f)
                                            }
                                        }
                                    }
                                },
                                colors = SliderDefaults.colors(thumbColor = GoldPrimary, activeTrackColor = GoldPrimary)
                            )
                        }
                    }
                }

                // Center Play/Pause + Seek / Channel Zapping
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
                                .tvFocusRing(CircleShape)
                        ) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    } else if (hasPrevious && onPrevious != null) {
                        IconButton(
                            onClick = goPrevious,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .tvFocusRing(CircleShape)
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = stringResource(R.string.player_previous), tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                    val isPlaying = (playbackState as? PlaybackUiState.Ready)?.isPlaying == true
                    IconButton(
                        onClick = {
                            controller.togglePlayPause()
                            wakeControls()
                        },
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(GoldPrimary)
                            .focusRequester(playPauseFocus)
                            .tvFocusRing(CircleShape)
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
                                .tvFocusRing(CircleShape)
                        ) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    } else if (hasNext && onNext != null) {
                        IconButton(
                            onClick = goNext,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .tvFocusRing(CircleShape)
                        ) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = stringResource(R.string.player_next), tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }

                // Bottom Bar: Seekbar + Track Pickers + Queue controls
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasPrevious && onPrevious != null) {
                            TextButton(
                                onClick = goPrevious,
                                modifier = Modifier
                                    .tvFocusRing(RoundedCornerShape(999.dp))
                                    .testTag("player_previous_text")
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.player_previous), color = Color.White, maxLines = 1)
                            }
                        }
                        TextButton(
                            onClick = { activeTrackDialog = "AUDIO" },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(999.dp))
                        ) {
                            Icon(Icons.Rounded.Audiotrack, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.player_audio_track), color = Color.White, maxLines = 1)
                        }
                        TextButton(
                            onClick = { activeTrackDialog = "SUBS" },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(999.dp))
                        ) {
                            Icon(Icons.Rounded.Subtitles, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.player_subtitles), color = Color.White, maxLines = 1)
                        }
                        TextButton(
                            onClick = { activeTrackDialog = "QUALITY" },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(999.dp))
                        ) {
                            Icon(Icons.Rounded.HighQuality, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.player_quality), color = Color.White, maxLines = 1)
                        }
                        if (hasNext && onNext != null) {
                            TextButton(
                                onClick = goNext,
                                modifier = Modifier
                                    .tvFocusRing(RoundedCornerShape(999.dp))
                                    .testTag("player_next_text")
                            ) {
                                Icon(Icons.Rounded.SkipNext, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.player_next), color = Color.White, maxLines = 1)
                            }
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
            onDismissRequest = {
                activeTrackDialog = null
                runCatching { rootFocus.requestFocus() }
            },
            title = { Text(title, color = GoldPrimary) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    options.forEach { opt ->
                        TextButton(
                            onClick = {
                                onSelect(opt)
                                activeTrackDialog = null
                                runCatching { rootFocus.requestFocus() }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = (if (opt.isSelected) "● " else "○ ") + opt.label,
                                color = if (opt.isSelected) GoldPrimary else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    activeTrackDialog = null
                    runCatching { rootFocus.requestFocus() }
                }) {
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
