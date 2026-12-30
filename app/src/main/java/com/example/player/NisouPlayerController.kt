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
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.PlayerUserAgentPreset
import com.example.core.model.StreamFormatPreference
import com.example.core.model.UserSettings
import com.example.core.network.IptvErrorMapper
import com.example.core.network.NisouHttpClient
import com.example.core.network.XtreamAccountDiagnostics
import com.example.core.security.RedactedLogger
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
import okhttp3.OkHttpClient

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
    data class Reconnecting(
        val attempt: Int,
        val maxAttempts: Int,
        val detailLabel: String = ""
    ) : PlaybackUiState()
    data class Error(
        val code: String,
        val message: String,
        val suggestion: String = "",
        val httpStatusCode: Int? = null,
        val responseHeadersSummary: String? = null,
        val triedModes: List<String> = emptyList(),
        val accountDiagnostics: XtreamAccountDiagnostics? = null,
        val isDiagnosingAccount: Boolean = false
    ) : PlaybackUiState()
}

private enum class StreamTransport {
    OKHTTP,
    NATIVE_HTTP
}

private data class StreamAttemptSpec(
    val url: String,
    val userAgent: String,
    val transport: StreamTransport,
    val label: String,
    val forceMimeType: Boolean,
    val extraHeaders: Map<String, String> = emptyMap()
)

@OptIn(UnstableApi::class)
class NisouPlayerController(
    context: Context,
    private val settings: UserSettings,
    private val onProgressPersist: (positionMs: Long, durationMs: Long) -> Unit,
    private val onDiagnoseAccount: (suspend (MediaItemUi) -> XtreamAccountDiagnostics?)? = null,
    private val onResolveStreamUrl: (suspend (MediaItemUi) -> String)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var reconnectJob: Job? = null
    private var progressJob: Job? = null
    private var diagJob: Job? = null
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 2
    private var currentItem: MediaItemUi? = null
    private var resolvedBaseUrl: String? = null
    private var attemptPlan: List<StreamAttemptSpec> = emptyList()
    private var attemptIndex = 0
    private val triedLabels = mutableListOf<String>()
    private val activeClients: MutableList<OkHttpClient> = mutableListOf()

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

    private fun buildStreamClient(userAgent: String): OkHttpClient {
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            readTimeoutSeconds = maxOf(settings.connectionTimeoutSec, 25),
            userAgentOverride = userAgent,
            forceHttp11 = true,
            disableGzip = true,
            allowHttpToHttpsRedirect = true
        )
        activeClients.add(client)
        return client
    }

    private fun evictAllSockets() {
        activeClients.forEach { client ->
            runCatching {
                client.dispatcher.cancelAll()
                client.connectionPool.evictAll()
            }
        }
    }

    private val initialUa = settings.playerUserAgentPreset.userAgent
        .ifBlank { NisouHttpClient.PLAYER_FALLBACK_USER_AGENT }

    private val primaryClient = buildStreamClient(initialUa)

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
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                OkHttpDataSource.Factory(primaryClient).setUserAgent(initialUa)
            )
        )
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
                    diagJob?.cancel()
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
            val activeSpec = attemptPlan.getOrNull(attemptIndex)
            val httpEx = generateSequence(error.cause) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()

            val headersSummary = httpEx?.let { NisouHttpClient.redactHeadersSummary(it.headerFields) }
            val rootCause = generateSequence(error.cause) { it.cause }.lastOrNull()
            val mapped: IptvError? = when {
                httpEx != null -> {
                    val snippet = runCatching {
                        val rawBody = httpEx.responseBody.decodeToString()
                        val cleaned = rawBody
                            .replace(Regex("<[^>]+>"), " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                        RedactedLogger.redactText(cleaned).takeIf { it.isNotBlank() }?.take(140)
                    }.getOrNull() ?: httpEx.responseMessage?.takeIf { it.isNotBlank() }

                    if (activeSpec != null) {
                        RedactedLogger.logHttpEvent(
                            stage = "PLAYER:${activeSpec.label}",
                            rawUrl = activeSpec.url,
                            statusCode = httpEx.responseCode,
                            snippet = snippet
                        )
                    }
                    IptvErrorMapper.fromHttpCode(httpEx.responseCode, serverSnippet = snippet)
                }
                rootCause != null -> IptvErrorMapper.fromThrowable(rootCause)
                else -> null
            }

            val httpCode = httpEx?.responseCode
            val isDnsFailure = rootCause is UnknownHostException || mapped is IptvError.DnsFailure
            val isFatalAuthOrTls = isDnsFailure || mapped is IptvError.TlsError ||
                mapped is IptvError.Unauthorized || mapped is IptvError.ConnectionRefused

            // 1) Switch compatibility mode (OkHttp -> Alt Format -> Native HttpURLConnection -> Root Xtream URL)
            val canSwitchPlan = !isFatalAuthOrTls &&
                attemptIndex + 1 < attemptPlan.size &&
                (
                    (mapped != null && IptvErrorMapper.shouldTryPlayerFallback(mapped)) ||
                        (httpCode == 404 && attemptPlan[attemptIndex + 1].url != activeSpec?.url) ||
                        (error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) ||
                        (error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED)
                    )

            if (canSwitchPlan) {
                attemptIndex++
                val nextSpec = attemptPlan[attemptIndex]
                val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                _playbackState.value = PlaybackUiState.Reconnecting(
                    attempt = attemptIndex,
                    maxAttempts = (attemptPlan.size - 1).coerceAtLeast(1),
                    detailLabel = nextSpec.label
                )
                reconnectJob?.cancel()
                reconnectJob = scope.launch {
                    // Release previous stream socket cleanly so max_connections=1 panels free the slot.
                    exoPlayer.stop()
                    evictAllSockets()
                    delay(700L)
                    currentItem?.let { item ->
                        prepareAttempt(item, nextSpec, resumePos)
                    }
                }
                return
            }

            // 2) Only retry transient network/read errors — NEVER hammer HTTP 456/458/401/403/404/406/DNS/TLS!
            val isTransientRetryable = !isFatalAuthOrTls &&
                httpCode != 456 && httpCode != 458 &&
                httpCode != 401 && httpCode != 403 && httpCode != 404 && httpCode != 406 &&
                (mapped == null || IptvErrorMapper.shouldRetry(mapped))

            if (isTransientRetryable && settings.autoReconnectPlayer && reconnectAttempts < maxReconnectAttempts) {
                reconnectAttempts++
                _playbackState.value = PlaybackUiState.Reconnecting(
                    attempt = reconnectAttempts,
                    maxAttempts = maxReconnectAttempts,
                    detailLabel = activeSpec?.label.orEmpty()
                )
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
                return
            }

            val code = mapped?.code ?: error.errorCodeName
            val detail = when {
                mapped != null -> mapped.title
                httpCode != null -> "Response code: $httpCode"
                else -> error.cause?.localizedMessage ?: error.localizedMessage ?: "Stream playback failed."
            }
            val shouldDiagnose = (httpCode == 456 || httpCode == 458 || httpCode == 403 || httpCode == 512) &&
                onDiagnoseAccount != null && currentItem != null

            val errState = PlaybackUiState.Error(
                code = code,
                message = RedactedLogger.redactText(detail),
                suggestion = mapped?.suggestion.orEmpty(),
                httpStatusCode = httpCode,
                responseHeadersSummary = headersSummary,
                triedModes = triedLabels.toList(),
                isDiagnosingAccount = shouldDiagnose
            )
            _playbackState.value = errState

            if (shouldDiagnose) {
                val targetItem = currentItem!!
                diagJob?.cancel()
                diagJob = scope.launch {
                    val diag = runCatching { onDiagnoseAccount.invoke(targetItem) }.getOrNull()
                    val current = _playbackState.value
                    if (current is PlaybackUiState.Error) {
                        _playbackState.value = current.copy(
                            accountDiagnostics = diag,
                            isDiagnosingAccount = false
                        )
                    }
                }
            }
        }
    }

    init {
        exoPlayer.addListener(listener)
        startProgressTicker()
    }

    fun load(
        item: MediaItemUi,
        formatOverride: StreamFormatPreference? = null,
        uaOverride: PlayerUserAgentPreset? = null
    ) {
        currentItem = item
        reconnectAttempts = 0
        reconnectJob?.cancel()
        diagJob?.cancel()
        triedLabels.clear()
        _playbackState.value = PlaybackUiState.Buffering

        val resolver = onResolveStreamUrl
        if (resolver != null && resolvedBaseUrl == null) {
            reconnectJob = scope.launch {
                val resolved = runCatching { resolver(item) }.getOrDefault(item.streamUrl)
                resolvedBaseUrl = resolved
                startWithPlan(item, resolved, formatOverride, uaOverride)
            }
        } else {
            val base = resolvedBaseUrl ?: item.streamUrl
            startWithPlan(item, base, formatOverride, uaOverride)
        }
    }

    private fun startWithPlan(
        item: MediaItemUi,
        effectiveUrl: String,
        formatOverride: StreamFormatPreference?,
        uaOverride: PlayerUserAgentPreset?
    ) {
        val chosenFormat = formatOverride ?: settings.streamFormatPreference
        val chosenUa = uaOverride ?: settings.playerUserAgentPreset
        attemptPlan = buildAttemptPlan(item, effectiveUrl, chosenFormat, chosenUa)
        attemptIndex = 0

        val resumePos = if (item.resumePositionMs > 2_000L && item.mediaType != MediaType.LIVE) {
            item.resumePositionMs
        } else 0L

        prepareAttempt(item, attemptPlan.first(), resumePos)
    }

    fun retry() {
        val item = currentItem ?: return
        load(item)
    }

    fun retryWithOverride(
        formatOverride: StreamFormatPreference,
        uaOverride: PlayerUserAgentPreset
    ) {
        val item = currentItem ?: return
        load(item, formatOverride = formatOverride, uaOverride = uaOverride)
    }

    private fun buildAttemptPlan(
        item: MediaItemUi,
        effectiveUrl: String,
        preferredFormat: StreamFormatPreference,
        preferredUa: PlayerUserAgentPreset
    ): List<StreamAttemptSpec> {
        val extraHeaders = item.httpHeaders.filterKeys { !it.equals("User-Agent", true) }
        val playlistUa = item.httpHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", true) }?.value?.takeIf { it.isNotBlank() }

        val candidates = if (item.mediaType == MediaType.LIVE) {
            NisouHttpClient.buildLiveStreamCandidates(effectiveUrl, preferredFormat)
        } else {
            listOf(effectiveUrl.trim() to "VOD")
        }

        val primaryUa = when {
            preferredUa != PlayerUserAgentPreset.AUTO -> preferredUa.userAgent
            playlistUa != null -> playlistUa
            else -> NisouHttpClient.PLAYER_FALLBACK_USER_AGENT
        }
        val primaryUaLabel = when {
            preferredUa != PlayerUserAgentPreset.AUTO -> preferredUa.label
            playlistUa != null -> "Playlist-UA"
            else -> "VLC"
        }

        val plan = mutableListOf<StreamAttemptSpec>()
        val c0 = candidates.getOrNull(0) ?: (effectiveUrl to "HLS")
        plan.add(
            StreamAttemptSpec(
                url = c0.first,
                userAgent = primaryUa,
                transport = StreamTransport.OKHTTP,
                label = "$primaryUaLabel · ${c0.second}",
                forceMimeType = true,
                extraHeaders = extraHeaders
            )
        )

        val c1 = candidates.getOrNull(1) ?: c0
        plan.add(
            StreamAttemptSpec(
                url = c1.first,
                userAgent = if (primaryUa == NisouHttpClient.PLAYER_ALT_USER_AGENT) {
                    NisouHttpClient.PLAYER_FALLBACK_USER_AGENT
                } else {
                    NisouHttpClient.PLAYER_ALT_USER_AGENT
                },
                transport = StreamTransport.OKHTTP,
                label = if (primaryUa == NisouHttpClient.PLAYER_ALT_USER_AGENT) {
                    "VLC · ${c1.second}"
                } else {
                    "Smarters · ${c1.second}"
                },
                forceMimeType = false,
                extraHeaders = extraHeaders
            )
        )

        // Step 3: Native HttpURLConnection stack (bypasses OkHttp TLS/header fingerprinting)
        val c2 = candidates.getOrNull(2) ?: c1
        plan.add(
            StreamAttemptSpec(
                url = c2.first,
                userAgent = NisouHttpClient.PLAYER_TIVIMATE_USER_AGENT,
                transport = StreamTransport.NATIVE_HTTP,
                label = "Native/TiviMate · ${c2.second}",
                forceMimeType = false,
                extraHeaders = extraHeaders
            )
        )

        // Step 4: Native HttpURLConnection + FFmpeg Lavf UA + direct/root Xtream URL (if available)
        val c3 = candidates.getOrNull(3) ?: c0
        plan.add(
            StreamAttemptSpec(
                url = c3.first,
                userAgent = NisouHttpClient.PLAYER_FFMPEG_USER_AGENT,
                transport = StreamTransport.NATIVE_HTTP,
                label = "Native/FFmpeg · ${c3.second}",
                forceMimeType = false,
                extraHeaders = extraHeaders
            )
        )

        return plan.distinctBy { "${it.transport}|${it.userAgent}|${it.url}" }
    }

    private fun prepareAttempt(item: MediaItemUi, spec: StreamAttemptSpec, resumePositionMs: Long) {
        if (spec.label !in triedLabels) {
            triedLabels.add(spec.label)
        }
        val uri = Uri.parse(spec.url)
        val path = uri.path.orEmpty().lowercase()
        val builder = MediaItem.Builder().setUri(uri)
        // Force MIME only on first attempt so redirected TS/HLS streams auto-sniff cleanly on fallback.
        if (spec.forceMimeType) {
            when {
                path.endsWith(".m3u8") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                path.endsWith(".mpd") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
                path.endsWith(".mp4") || path.endsWith(".m4v") -> builder.setMimeType(MimeTypes.VIDEO_MP4)
            }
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

        val dataSourceFactory: DataSource.Factory = when (spec.transport) {
            StreamTransport.OKHTTP -> {
                val client = if (spec.userAgent == initialUa) {
                    primaryClient
                } else {
                    buildStreamClient(spec.userAgent)
                }
                OkHttpDataSource.Factory(client)
                    .setUserAgent(spec.userAgent)
                    .apply {
                        if (spec.extraHeaders.isNotEmpty()) {
                            setDefaultRequestProperties(spec.extraHeaders)
                        }
                    }
            }
            StreamTransport.NATIVE_HTTP -> {
                val connectMs = settings.connectionTimeoutSec.coerceIn(5, 45) * 1000
                val readMs = maxOf(settings.connectionTimeoutSec, 25).coerceIn(10, 60) * 1000
                DefaultHttpDataSource.Factory()
                    .setUserAgent(spec.userAgent)
                    .setConnectTimeoutMs(connectMs)
                    .setReadTimeoutMs(readMs)
                    .setAllowCrossProtocolRedirects(true)
                    .apply {
                        if (spec.extraHeaders.isNotEmpty()) {
                            setDefaultRequestProperties(spec.extraHeaders)
                        }
                    }
            }
        }

        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(builder.build())
        exoPlayer.setMediaSource(mediaSource, resumePositionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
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
        diagJob?.cancel()
        exoPlayer.removeListener(listener)
        exoPlayer.stop()
        exoPlayer.release()
        // Immediately close pooled HTTP sockets so max_connections=1 IPTV panels release the slot.
        evictAllSockets()
        activeClients.clear()
        scope.cancel()
    }
}
