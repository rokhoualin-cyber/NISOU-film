package com.example.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.UserSettings
import com.example.core.network.IptvErrorMapper
import com.example.core.network.NisouHttpClient
import java.net.UnknownHostException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TrackOption(
    val id: String,
    val label: String,
    val group: TrackGroup? = null,
    val trackIndex: Int = -1,
    val isSelected: Boolean = false
)

sealed class PlaybackUiState {
    data object Idle : PlaybackUiState()
    data object Buffering : PlaybackUiState()
    data class Ready(val isPlaying: Boolean) : PlaybackUiState()
    data class Reconnecting(val attempt: Int, val maxAttempts: Int) : PlaybackUiState()
    data class Error(val code: String, val message: String) : PlaybackUiState()
}

@OptIn(UnstableApi::class)
class NisouPlayerController(
    context: Context,
    private val settings: UserSettings,
    private val onProgressPersist: (positionMs: Long, durationMs: Long) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var reconnectJob: Job? = null
    private var progressJob: Job? = null
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 3
    private var currentItem: MediaItemUi? = null

    val trackSelector = DefaultTrackSelector(context).apply {
        val params = buildUponParameters()
            .setMaxVideoSize(Int.MAX_VALUE, settings.qualityPreference.maxHeight)
            .apply {
                if (settings.preferArabicAudio) {
                    setPreferredAudioLanguage("ar")
                }
            }
            .build()
        parameters = params
    }

    private val okHttpClient = NisouHttpClient.create(
        timeoutSeconds = settings.connectionTimeoutSec,
        customDnsHost = settings.effectiveDnsConfig
    )

    private val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        .setUserAgent(NisouHttpClient.DEFAULT_USER_AGENT)

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(
            DefaultRenderersFactory(context).setExtensionRendererMode(
                if (settings.hardwareDecoding) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            )
        )
        .setTrackSelector(trackSelector)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
                .build()
        )
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()

    private val _playbackState = MutableStateFlow<PlaybackUiState>(PlaybackUiState.Idle)
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _audioTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val audioTracks: StateFlow<List<TrackOption>> = _audioTracks.asStateFlow()

    private val _subtitleTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val subtitleTracks: StateFlow<List<TrackOption>> = _subtitleTracks.asStateFlow()

    private val _videoQualities = MutableStateFlow<List<TrackOption>>(emptyList())
    val videoQualities: StateFlow<List<TrackOption>> = _videoQualities.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (_playbackState.value !is PlaybackUiState.Reconnecting) {
                        _playbackState.value = PlaybackUiState.Buffering
                    }
                }
                Player.STATE_READY -> {
                    reconnectAttempts = 0
                    _playbackState.value = PlaybackUiState.Ready(exoPlayer.isPlaying)
                    _durationMs.value = exoPlayer.duration.coerceAtLeast(0L)
                }
                Player.STATE_ENDED -> {
                    persistNow()
                    _playbackState.value = PlaybackUiState.Ready(false)
                }
                Player.STATE_IDLE -> {
                    if (_playbackState.value !is PlaybackUiState.Error &&
                        _playbackState.value !is PlaybackUiState.Reconnecting
                    ) {
                        _playbackState.value = PlaybackUiState.Idle
                    }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (exoPlayer.playbackState == Player.STATE_READY) {
                _playbackState.value = PlaybackUiState.Ready(isPlaying)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            extractTracks(tracks)
        }

        override fun onPlayerError(error: PlaybackException) {
            val rootCause = generateSequence(error.cause) { it.cause }.lastOrNull()
            val mapped = rootCause?.let { IptvErrorMapper.fromThrowable(it) }
            val isDnsFailure = rootCause is UnknownHostException || mapped is IptvError.DnsFailure
            val isNonRetryable = isDnsFailure || mapped is IptvError.TlsError ||
                mapped is IptvError.Unauthorized || mapped is IptvError.Forbidden

            val code = if (mapped != null && (isDnsFailure || isNonRetryable)) mapped.code else error.errorCodeName
            val detail = if (isDnsFailure) {
                "${mapped?.title ?: "Domain DNS failure."} ${mapped?.suggestion.orEmpty()}".trim()
            } else {
                error.cause?.localizedMessage ?: error.localizedMessage ?: "Stream playback failed."
            }

            if (!isNonRetryable && settings.autoReconnectPlayer && reconnectAttempts < maxReconnectAttempts) {
                reconnectAttempts++
                _playbackState.value = PlaybackUiState.Reconnecting(reconnectAttempts, maxReconnectAttempts)
                reconnectJob?.cancel()
                reconnectJob = scope.launch {
                    val backoffMs = 1200L * reconnectAttempts
                    delay(backoffMs)
                    val lastPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    exoPlayer.prepare()
                    if (lastPos > 0L && !exoPlayer.isCurrentMediaItemLive) {
                        exoPlayer.seekTo(lastPos)
                    }
                    exoPlayer.playWhenReady = true
                }
            } else {
                _playbackState.value = PlaybackUiState.Error(code, detail)
            }
        }
    }

    init {
        exoPlayer.addListener(listener)
        startProgressTicker()
    }

    fun load(item: MediaItemUi) {
        currentItem = item
        reconnectAttempts = 0
        reconnectJob?.cancel()
        _playbackState.value = PlaybackUiState.Buffering

        val uri = Uri.parse(item.streamUrl)
        val builder = MediaItem.Builder().setUri(uri)
        when {
            item.streamUrl.contains(".m3u8", true) -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            item.streamUrl.contains(".mpd", true) -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
            item.streamUrl.contains(".mp4", true) -> builder.setMimeType(MimeTypes.VIDEO_MP4)
        }
        val extSub = item.subtitleUrl
        if (!extSub.isNullOrBlank()) {
            val mime = if (extSub.contains(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(extSub))
                .setMimeType(mime)
                .setLanguage("ar")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }

        exoPlayer.setMediaItem(builder.build())
        if (item.resumePositionMs > 2_000L && item.mediaType != com.example.core.model.MediaType.LIVE) {
            exoPlayer.seekTo(item.resumePositionMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun retry() {
        val item = currentItem ?: return
        load(item)
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekBy(deltaMs: Long) {
        if (exoPlayer.isCurrentMediaItemLive) return
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        exoPlayer.seekTo(target)
        _positionMs.value = target
    }

    fun seekTo(positionMs: Long) {
        if (exoPlayer.isCurrentMediaItemLive) return
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _positionMs.value = positionMs
    }

    fun selectAudioTrack(option: TrackOption) {
        val group = option.group ?: return
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group, option.trackIndex))
            .build()
    }

    fun selectSubtitleTrack(option: TrackOption) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (option.group == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(option.group, option.trackIndex))
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    fun selectVideoQuality(option: TrackOption) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (option.group == null) {
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        } else {
            builder.setOverrideForType(TrackSelectionOverride(option.group, option.trackIndex))
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    private fun extractTracks(tracks: Tracks) {
        val audio = mutableListOf<TrackOption>()
        val subs = mutableListOf(TrackOption(id = "off", label = "Off", isSelected = true))
        val qualities = mutableListOf(TrackOption(id = "auto", label = "Auto", isSelected = true))

        tracks.groups.forEachIndexed { gIdx, group ->
            val mediaGroup = group.mediaTrackGroup
            for (tIdx in 0 until mediaGroup.length) {
                val fmt = mediaGroup.getFormat(tIdx)
                val selected = group.isTrackSelected(tIdx)
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        val lang = fmt.language?.uppercase() ?: "UND"
                        val label = fmt.label?.takeIf { it.isNotBlank() } ?: "Audio $lang"
                        audio.add(TrackOption("a_${gIdx}_$tIdx", label, mediaGroup, tIdx, selected))
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val lang = fmt.language?.uppercase() ?: "SUB"
                        val label = fmt.label?.takeIf { it.isNotBlank() } ?: "Subtitle $lang"
                        if (selected) subs[0] = subs[0].copy(isSelected = false)
                        subs.add(TrackOption("s_${gIdx}_$tIdx", label, mediaGroup, tIdx, selected))
                    }
                    C.TRACK_TYPE_VIDEO -> {
                        if (fmt.height > 0) {
                            val fps = if (fmt.frameRate > 0) " ${fmt.frameRate.toInt()}fps" else ""
                            val label = "${fmt.height}p$fps"
                            if (selected) qualities[0] = qualities[0].copy(isSelected = false)
                            qualities.add(TrackOption("v_${gIdx}_$tIdx", label, mediaGroup, tIdx, selected))
                        }
                    }
                }
            }
        }
        _audioTracks.value = audio
        _subtitleTracks.value = subs
        _videoQualities.value = qualities
    }

    private fun startProgressTicker() {
        progressJob = scope.launch {
            while (true) {
                delay(1000L)
                _positionMs.value = exoPlayer.currentPosition.coerceAtLeast(0L)
                _durationMs.value = exoPlayer.duration.coerceAtLeast(0L)
            }
        }
    }

    fun persistNow() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        if (pos > 0L) onProgressPersist(pos, dur)
    }

    fun pause() {
        persistNow()
        exoPlayer.pause()
    }

    fun release() {
        persistNow()
        reconnectJob?.cancel()
        progressJob?.cancel()
        exoPlayer.removeListener(listener)
        exoPlayer.release()
        scope.cancel()
    }
}
