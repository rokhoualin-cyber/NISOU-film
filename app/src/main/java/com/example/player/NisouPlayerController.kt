package com.example.player

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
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
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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

enum class AudioFallbackNotice {
    SAFE_STEREO,
    MUTED_FALLBACK
}

private enum class AudioOutputMode {
    STANDARD,
    SAFE_STEREO_PCM,
    MUTED_VIDEO_ONLY
}

internal enum class StreamTransport {
    OKHTTP,
    NATIVE_HTTP
}

private const val STALKER_COOKIE_HOST_HEADER = "X-Nisou-Stalker-Cookie-Host"

internal data class StreamAttemptSpec(
    val url: String,
    val userAgent: String,
    val transport: StreamTransport,
    val label: String,
    val forceMimeType: Boolean,
    val extraHeaders: Map<String, String> = emptyMap()
)


/**
 * Bounded, Xtream-VOD-only URL variants for panels that reject a movie's container extension
 * (typically with HTTP 406 / "Not Acceptable").
 *
 * The movie identity (`/movie/<user>/<pass>/<id>`) and any query/fragment are kept intact;
 * only the container extension changes. Live channels and series URLs are never rewritten.
 */
internal object Http406VodRecoveryPlanner {
    const val MAX_FALLBACK_ATTEMPTS = 3

    /** Priority order used for alternative movie containers. */
    private val supportedExtensions = listOf("mp4", "mkv", "m3u8", "ts", "m4v", "avi")
    // Anchored at the URL authority so a random path that merely contains "/movie/"
    // (e.g. a CDN asset path) is never rewritten. An optional reverse-proxy base path
    // before /movie/ is preserved intact, and the URL must end with the canonical
    // Xtream movie shape: /movie/<username>/<password>/<movieId>.<ext>.
    private val movieWithExtension = Regex(
        """(?i)^(https?://[^/?#]+)((?:/[^/?#]+)*/movie/[^/?#]+/[^/?#]+/[^/?#]+)\.([a-z0-9]+)(?=([?#]|$))"""
    )
    private val movieWithoutExtension = Regex(
        """(?i)^(https?://[^/?#]+)((?:/[^/?#]+)*/movie/[^/?#]+/[^/?#]+/[^/?#.]+)(?=([?#]|$))"""
    )

    fun buildCandidates(url: String): List<Pair<String, String>> {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return emptyList()

        val withExt = movieWithExtension.find(trimmed)
        if (withExt != null) {
            val base = withExt.groupValues[1]
            val movie = withExt.groupValues[2]
            val currentExt = withExt.groupValues[3].lowercase(Locale.ROOT)
            val suffix = trimmed.substring(withExt.range.last + 1)
            val alternatives = supportedExtensions
                .asSequence()
                .filter { it != currentExt }
                .take(MAX_FALLBACK_ATTEMPTS)
                .map { ext -> "$base$movie.$ext$suffix" to "VOD · .$ext" }
                .toList()
            return listOf(trimmed to "VOD · .$currentExt") + alternatives
        }

        val withoutExt = movieWithoutExtension.find(trimmed)
        if (withoutExt != null) {
            val base = withoutExt.groupValues[1]
            val movie = withoutExt.groupValues[2]
            val suffix = trimmed.substring(withoutExt.range.last + 1)
            val alternatives = supportedExtensions
                .asSequence()
                .take(MAX_FALLBACK_ATTEMPTS)
                .map { ext -> "$base$movie.$ext$suffix" to "VOD · .$ext" }
                .toList()
            return listOf(trimmed to "VOD") + alternatives
        }

        // Not an Xtream movie URL (live, series, arbitrary VOD/Stalker URL): never rewrite it.
        return listOf(trimmed to "VOD")
    }

    fun nextAttemptIndex(
        plan: List<StreamAttemptSpec>,
        attemptedIndices: Set<Int>
    ): Int? {
        if (plan.isEmpty()) return null
        // Count total attempts (initial + fallbacks), not just failed fallback counters.
        if (attemptedIndices.size > MAX_FALLBACK_ATTEMPTS) return null
        return plan.indices.firstOrNull { it !in attemptedIndices }
    }
}

/** Persisted recovery method for one Xtream movie so future plays start with the working recipe. */
internal data class CachedVodRecovery(
    val url: String,
    val userAgent: String? = null,
    val transport: String? = null
)

/**
 * Stores the exact successful movie recipe (URL + User-Agent + transport) in app-private
 * SharedPreferences. The URL stays under the original hashed key so previous installations
 * keep working; the method metadata lives beside it under suffixed keys.
 */
internal object VodRecoveryCache {
    const val PREFS_NAME = "vod_recovery_cache"
    private const val KEY_UA_SUFFIX = ".ua"
    private const val KEY_TRANSPORT_SUFFIX = ".transport"

    fun keyFor(streamUrl: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(streamUrl.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun read(prefs: SharedPreferences, streamUrl: String): CachedVodRecovery? {
        val key = keyFor(streamUrl)
        val url = runCatching { prefs.getString(key, null) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val ua = runCatching { prefs.getString(key + KEY_UA_SUFFIX, null) }.getOrNull()
        val transport = runCatching { prefs.getString(key + KEY_TRANSPORT_SUFFIX, null) }.getOrNull()
        return CachedVodRecovery(url = url, userAgent = ua, transport = transport)
    }

    fun write(prefs: SharedPreferences, streamUrl: String, spec: StreamAttemptSpec) {
        val key = keyFor(streamUrl)
        runCatching {
            prefs.edit()
                .putString(key, spec.url)
                .putString(key + KEY_UA_SUFFIX, spec.userAgent)
                .putString(key + KEY_TRANSPORT_SUFFIX, spec.transport.name)
                .apply()
        }
    }

    /**
     * Moves the remembered working recipe to the front of the plan while keeping every other
     * bounded fallback available if the panel changes later. Legacy URL-only records still
     * match by URL; records that include method fields require an exact URL/UA/transport match.
     */
    fun reorder(
        plan: List<StreamAttemptSpec>,
        cached: CachedVodRecovery?
    ): List<StreamAttemptSpec> {
        if (cached == null || plan.isEmpty()) return plan
        val hasMethod = cached.userAgent != null || cached.transport != null
        val savedIndex = if (hasMethod) {
            plan.indexOfFirst { spec ->
                spec.url == cached.url &&
                    (cached.userAgent == null || spec.userAgent == cached.userAgent) &&
                    (cached.transport == null || spec.transport.name == cached.transport)
            }
        } else {
            plan.indexOfFirst { it.url == cached.url }
        }
        if (savedIndex <= 0) return plan
        return listOf(plan[savedIndex]) + plan.filterIndexed { index, _ -> index != savedIndex }
    }
}

/**
 * Pure, testable planner for bounded recovery when an IPTV panel returns HTTP 456 or 458.
 *
 * - Stops immediately when panel diagnostics prove the account is blocked/expired or full.
 * - Prefers containers allowed by `player_api.php` (`allowed_output_formats`).
 * - Otherwise switches container (.m3u8 <-> .ts), transport (OkHttp <-> Native), and UA politely.
 */
internal object Http456RecoveryPlanner {
    const val MAX_456_FALLBACK_ATTEMPTS = 3
    const val SLOT_RELEASE_DELAY_MS = 600L

    fun shouldStopForDiagnostics(diag: XtreamAccountDiagnostics?): Boolean =
        diag != null && (diag.isConnectionsFull || diag.isAccountBlocked)

    fun nextAttemptIndex(
        plan: List<StreamAttemptSpec>,
        currentIndex: Int,
        attemptedIndices: Set<Int>,
        allowedOutputFormats: List<String>
    ): Int? {
        if (plan.isEmpty()) return null
        val current = plan.getOrNull(currentIndex)
        val untried = plan.indices.filter { it !in attemptedIndices }
        if (untried.isEmpty()) return null

        val normAllowed = allowedOutputFormats.map { it.lowercase(Locale.ROOT).trim() }
        val allowsTs = normAllowed.any { it == "ts" || it == "mpegts" }
        val allowsHls = normAllowed.any { it == "m3u8" || it == "hls" }

        fun urlFormatMatches(url: String, targetTs: Boolean): Boolean {
            val clean = url.substringBefore('?').lowercase(Locale.ROOT)
            return if (targetTs) clean.endsWith(".ts") || !clean.endsWith(".m3u8") else clean.endsWith(".m3u8")
        }

        return untried.maxByOrNull { idx ->
            val spec = plan[idx]
            var score = 0
            if (allowsTs && !allowsHls && urlFormatMatches(spec.url, targetTs = true)) score += 100
            if (allowsHls && !allowsTs && urlFormatMatches(spec.url, targetTs = false)) score += 100
            if (current != null && spec.url != current.url) score += 40
            if (current != null && spec.transport != current.transport) score += 20
            if (current != null && spec.userAgent != current.userAgent) score += 10
            // Preserve natural plan order on ties.
            score * 10 - idx
        }
    }
}

internal fun isAudioTrackPlaybackFailure(
    errorCode: Int,
    causeClassNames: List<String>,
    causeMessages: List<String>
): Boolean {
    if (errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
    ) {
        return true
    }
    if (causeClassNames.any {
            it.contains("AudioSink", ignoreCase = true) ||
                it.contains("AudioTrack", ignoreCase = true)
        }
    ) {
        return true
    }
    return causeMessages.any { IptvErrorMapper.isAudioTrackMessage(it) }
}

/**
 * Single-owner Media3/ExoPlayer controller for one playback session.
 *
 * - Every live channel / VOD attempt uses a bounded fallback plan (HLS/TS, User-Agent, transport).
 * - Rejected streams (HTTP 456/458/403/512) never crash or loop forever: the error is reported
 *   safely to the UI with Retry/Back actions.
 * - Releasing is idempotent and closes pooled sockets so panels with max_connections=1 free the slot.
 */
@OptIn(UnstableApi::class)
class NisouPlayerController(
    context: Context,
    private val settings: UserSettings,
    private val onProgressPersist: (MediaItemUi, positionMs: Long, durationMs: Long) -> Unit,
    private val onDiagnoseAccount: (suspend (MediaItemUi) -> XtreamAccountDiagnostics?)? = null,
    private val onResolveStreamUrl: (suspend (MediaItemUi) -> MediaItemUi)? = null,
    private val onPlaybackEnded: (() -> Unit)? = null
) {
    private val appContext: Context = context.applicationContext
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
    private val attemptedPlanIndices = mutableSetOf<Int>()
    private var http456AttemptsUsed = 0
    private var http406AttemptsUsed = 0
    private var cachedDiagnosticsForLoad: XtreamAccountDiagnostics? = null
    private var diagnosticsCheckedForLoad = false
    private var stalkerReResolvedFor456 = false
    private val activeClients: MutableList<OkHttpClient> = mutableListOf()
    private var audioMode: AudioOutputMode = AudioOutputMode.STANDARD
    private var audioRecoveryStep = 0
    private val triedAudioTrackIds = mutableSetOf<String>()
    @Volatile
    private var released = false

    private val mediaAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()

    private fun buildTrackSelector(mode: AudioOutputMode): DefaultTrackSelector =
        DefaultTrackSelector(appContext).apply {
            val offloadDisabled = AudioOffloadPreferences.Builder()
                .setAudioOffloadMode(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
                .build()
            val builder = buildUponParameters()
                .setMaxVideoSize(Int.MAX_VALUE, settings.qualityPreference.maxHeight)
                .setAudioOffloadPreferences(offloadDisabled)
                .apply {
                    if (settings.preferArabicAudio) {
                        setPreferredAudioLanguage("ar")
                    }
                    when (mode) {
                        AudioOutputMode.STANDARD -> Unit
                        AudioOutputMode.SAFE_STEREO_PCM -> setMaxAudioChannelCount(2)
                        AudioOutputMode.MUTED_VIDEO_ONLY -> {
                            setMaxAudioChannelCount(2)
                            setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                        }
                    }
                }
            parameters = builder.build()
        }

    var trackSelector: DefaultTrackSelector = buildTrackSelector(audioMode)
        private set

    private fun buildStreamClient(userAgent: String): OkHttpClient {
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            readTimeoutSeconds = maxOf(settings.connectionTimeoutSec, 25),
            userAgentOverride = userAgent,
            forceHttp11 = true,
            disableGzip = true,
            allowHttpToHttpsRedirect = true
        ).newBuilder()
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val cookieHost = request.header(STALKER_COOKIE_HOST_HEADER)
                val builder = request.newBuilder().removeHeader(STALKER_COOKIE_HOST_HEADER)
                // Redirects are checked per network exchange; portal cookies never leave their host.
                if (!cookieHost.isNullOrBlank() &&
                    !cookieHost.equals(request.url.host, ignoreCase = true)
                ) {
                    builder.removeHeader("Cookie")
                }
                chain.proceed(builder.build())
            }
            .build()
        activeClients.add(client)
        return client
    }

    private fun closeStreamClient(client: OkHttpClient) {
        runCatching { client.dispatcher.cancelAll() }
        runCatching { client.connectionPool.evictAll() }
        runCatching { client.dispatcher.executorService.shutdown() }
    }

    /**
     * Channel changes can create alternate-UA clients. Fully close those one-shot clients,
     * including their dispatcher executors, while retaining the reusable primary client.
     */
    private fun releaseTransientClients() {
        activeClients.filter { it !== primaryClient }.forEach { closeStreamClient(it) }
        activeClients.removeAll { it !== primaryClient }
    }

    /**
     * Stops the failed attempt's in-flight requests and releases every stream socket.
     * The primary client remains reusable; one-shot alternate-UA clients are fully closed.
     */
    private fun evictAllSockets() {
        runCatching { primaryClient.dispatcher.cancelAll() }
        runCatching { primaryClient.connectionPool.evictAll() }
        releaseTransientClients()
    }

    private val initialUa = settings.playerUserAgentPreset.userAgent
        .ifBlank { NisouHttpClient.PLAYER_FALLBACK_USER_AGENT }

    private val primaryClient = buildStreamClient(initialUa)

    @Suppress("DEPRECATION")
    private fun createExoPlayer(mode: AudioOutputMode, selector: DefaultTrackSelector): ExoPlayer {
        val renderersFactory = object : DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(
                ctx: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val builder = DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(false)
                if (mode != AudioOutputMode.STANDARD) {
                    builder.setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                }
                return builder.build()
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)

        return ExoPlayer.Builder(appContext)
            .setRenderersFactory(renderersFactory)
            .setTrackSelector(selector)
            // Audio focus + becoming-noisy handling (pause on unplugged headphones / incoming calls).
            .setAudioAttributes(mediaAudioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            // Keep Wi-Fi radio awake during long live TV sessions (WAKE_LOCK is already declared).
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 50_000, 1_000, 2_500)
                    .build()
            )
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    OkHttpDataSource.Factory(primaryClient).setUserAgent(initialUa)
                )
            )
            .build()
    }

    var exoPlayer: ExoPlayer = createExoPlayer(audioMode, trackSelector)
        private set

    private val _activePlayer = MutableStateFlow(exoPlayer)
    val activePlayer: StateFlow<ExoPlayer> = _activePlayer.asStateFlow()

    private val _audioFallbackNotice = MutableStateFlow<AudioFallbackNotice?>(null)
    val audioFallbackNotice: StateFlow<AudioFallbackNotice?> = _audioFallbackNotice.asStateFlow()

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
            if (released) return
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (_playbackState.value !is PlaybackUiState.Reconnecting) {
                        _playbackState.value = PlaybackUiState.Buffering
                    }
                }
                Player.STATE_READY -> {
                    reconnectAttempts = 0
                    diagJob?.cancel()
                    val readyItem = currentItem
                    if (readyItem != null && readyItem.mediaType == MediaType.MOVIE && attemptIndex > 0) {
                        cacheSuccessfulVodAttempt(readyItem, attemptIndex)
                    }
                    _playbackState.value = PlaybackUiState.Ready(exoPlayer.isPlaying)
                    _durationMs.value = exoPlayer.duration.coerceAtLeast(0L)
                }
                Player.STATE_ENDED -> {
                    persistNow()
                    _playbackState.value = PlaybackUiState.Ready(false)
                    val endedItem = currentItem
                    if (endedItem != null && endedItem.mediaType != MediaType.LIVE) {
                        runCatching { onPlaybackEnded?.invoke() }
                    }
                }
                Player.STATE_IDLE -> {
                    val current = _playbackState.value
                    if (current !is PlaybackUiState.Error &&
                        current !is PlaybackUiState.Reconnecting &&
                        current !is PlaybackUiState.Buffering
                    ) {
                        _playbackState.value = PlaybackUiState.Idle
                    }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (released) return
            if (exoPlayer.playbackState == Player.STATE_READY) {
                _playbackState.value = PlaybackUiState.Ready(isPlaying)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (released) return
            runCatching { extractTracks(tracks) }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (released) return
            // Error reporting must never crash the app (regression guard for the live-channel NPE).
            try {
                handlePlayerError(error)
            } catch (_: Throwable) {
                diagJob?.cancel()
                reconnectJob?.cancel()
                val safeMessage = runCatching {
                    RedactedLogger.redactText(error.errorCodeName)
                }.getOrDefault("Playback error")
                _playbackState.value = PlaybackUiState.Error(
                    code = "PLAYBACK_ERROR",
                    message = safeMessage
                )
            }
        }
    }

    init {
        exoPlayer.addListener(listener)
        exoPlayer.playWhenReady = false
        startProgressTicker()
    }

    private fun safeCauses(error: Throwable): List<Throwable> {
        val causes = mutableListOf<Throwable>()
        var cursor: Throwable? = error
        var guard = 0
        while (cursor != null && guard < 8 && causes.none { it === cursor }) {
            causes.add(cursor)
            cursor = runCatching { cursor.cause }.getOrNull()
            guard++
        }
        return causes
    }

    private fun rebuildPlayerForAudioMode(targetMode: AudioOutputMode) {
        val old = exoPlayer
        runCatching { old.removeListener(listener) }
        runCatching { old.stop() }
        runCatching { old.release() }
        audioMode = targetMode
        val newSelector = buildTrackSelector(targetMode)
        trackSelector = newSelector
        val fresh = createExoPlayer(targetMode, newSelector)
        fresh.addListener(listener)
        fresh.playWhenReady = false
        exoPlayer = fresh
        _activePlayer.value = fresh
    }

    private fun findAlternateAudioTrack(): TrackOption? = _audioTracks.value
        .firstOrNull { it.group != null && !it.isSelected && it.id !in triedAudioTrackIds }

    private fun handleAudioTrackFailure(activeSpec: StreamAttemptSpec?, resumePos: Long): Boolean {
        val item = currentItem ?: return false
        val spec = activeSpec ?: return false

        // Step 1: Rebuild ExoPlayer with strict stereo 16-bit PCM AudioSink (fixes Thomson TV HAL AC3/5.1/float AudioTrack errors).
        if (audioMode == AudioOutputMode.STANDARD && audioRecoveryStep < 1) {
            audioRecoveryStep = 1
            _audioFallbackNotice.value = AudioFallbackNotice.SAFE_STEREO
            _playbackState.value = PlaybackUiState.Reconnecting(
                attempt = 1,
                maxAttempts = 2,
                detailLabel = "Stereo PCM"
            )
            reconnectJob?.cancel()
            reconnectJob = scope.launch {
                runCatching { exoPlayer.stop() }
                delay(380L)
                if (released) return@launch
                runCatching {
                    rebuildPlayerForAudioMode(AudioOutputMode.SAFE_STEREO_PCM)
                    prepareAttempt(item, spec, resumePos)
                }.onFailure { publishInitFailure(it) }
            }
            return true
        }

        // Step 2: If another audio track exists on this stream, try switching to it before muting.
        if (audioMode == AudioOutputMode.SAFE_STEREO_PCM && audioRecoveryStep < 2) {
            val alt = findAlternateAudioTrack()
            if (alt != null && alt.group != null) {
                audioRecoveryStep = 2
                triedAudioTrackIds.add(alt.id)
                _audioFallbackNotice.value = AudioFallbackNotice.SAFE_STEREO
                _playbackState.value = PlaybackUiState.Reconnecting(
                    attempt = 2,
                    maxAttempts = 2,
                    detailLabel = alt.label
                )
                reconnectJob?.cancel()
                reconnectJob = scope.launch {
                    runCatching { exoPlayer.stop() }
                    delay(300L)
                    if (released || currentItem?.id != item.id) return@launch
                    runCatching {
                        // TrackGroup objects belong to a particular prepared timeline. Clear the
                        // old UI snapshot and wait for onTracksChanged after prepare() before
                        // applying an override; reusing the pre-stop group can silently fail or
                        // select an invalid track on some Media3/device combinations.
                        val alternateId = alt.id
                        _audioTracks.value = emptyList()
                        exoPlayer.prepare()
                        val refreshedTracks = withTimeoutOrNull(2_500L) {
                            _audioTracks.first { options ->
                                options.any { it.id == alternateId && it.group != null }
                            }
                        }
                        if (released || currentItem?.id != item.id) return@runCatching
                        val refreshedAlternate = refreshedTracks
                            ?.firstOrNull { it.id == alternateId && it.group != null }
                        if (refreshedAlternate != null) {
                            selectAudioTrack(refreshedAlternate)
                        }
                        if (resumePos > 0L && !exoPlayer.isCurrentMediaItemLive) {
                            exoPlayer.seekTo(resumePos)
                        }
                        exoPlayer.playWhenReady = true
                    }.onFailure { publishInitFailure(it) }
                }
                return true
            }
        }

        // Step 3: Final non-fatal recovery — disable audio track so video continues playing cleanly.
        if (audioMode != AudioOutputMode.MUTED_VIDEO_ONLY) {
            audioRecoveryStep = 3
            _audioFallbackNotice.value = AudioFallbackNotice.MUTED_FALLBACK
            _playbackState.value = PlaybackUiState.Buffering
            reconnectJob?.cancel()
            reconnectJob = scope.launch {
                runCatching { exoPlayer.stop() }
                delay(280L)
                if (released) return@launch
                runCatching {
                    rebuildPlayerForAudioMode(AudioOutputMode.MUTED_VIDEO_ONLY)
                    prepareAttempt(item, spec, resumePos)
                }.onFailure { publishInitFailure(it) }
            }
            return true
        }

        return false
    }

    private fun handlePlayerError(error: PlaybackException) {
        val activeSpec = attemptPlan.getOrNull(attemptIndex)
        val causes = safeCauses(error)
        val isAudioError = isAudioTrackPlaybackFailure(
            errorCode = error.errorCode,
            causeClassNames = causes.map { it.javaClass.name },
            causeMessages = causes.mapNotNull { it.message }
        )
        if (isAudioError) {
            val resumePos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
            if (handleAudioTrackFailure(activeSpec, resumePos)) {
                return
            }
            val audioDetail = runCatching {
                RedactedLogger.redactText(error.cause?.localizedMessage ?: error.localizedMessage ?: "Cannot create AudioTrack")
            }.getOrDefault("Cannot create AudioTrack")
            val audioErr = IptvError.AudioTrackError(audioDetail)
            _playbackState.value = PlaybackUiState.Error(
                code = audioErr.code,
                message = audioErr.title,
                suggestion = audioErr.suggestion,
                triedModes = triedLabels.toList()
            )
            return
        }

        val httpEx = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        // Skip the outer PlaybackException itself and inspect only its cause chain (same as before).
        val rootCause = causes.drop(1).lastOrNull()

        // Media3 header maps can legally contain a null key (the HTTP status line). The safe
        // helper handles null keys/values without throwing on Kotlin non-null String receivers.
        val headersSummary = httpEx?.let { ex ->
            runCatching { NisouHttpClient.redactHeadersSummarySafe(ex.headerFields) }.getOrNull()
        }

        val mapped: IptvError? = when {
            httpEx != null -> {
                val snippet = runCatching {
                    val body: ByteArray? = httpEx.responseBody
                    val rawBody = body?.let { bytes ->
                        String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
                    }.orEmpty()
                    val cleaned = rawBody
                        .replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    RedactedLogger.redactText(cleaned).takeIf { it.isNotBlank() }?.take(140)
                }.getOrNull() ?: httpEx.responseMessage?.takeIf { it.isNotBlank() }

                val httpStatus = httpEx.responseCode
                runCatching {
                    if (activeSpec != null) {
                        RedactedLogger.logHttpEvent(
                            stage = "PLAYER:${activeSpec.label}",
                            rawUrl = activeSpec.url,
                            statusCode = httpStatus,
                            snippet = snippet
                        )
                    }
                }
                runCatching {
                    IptvErrorMapper.fromHttpCode(httpStatus, serverSnippet = snippet)
                }.getOrNull()
            }
            rootCause != null -> runCatching { IptvErrorMapper.fromThrowable(rootCause) }.getOrNull()
            else -> null
        }

        val httpCode = httpEx?.responseCode
        val isDnsFailure = rootCause is UnknownHostException || mapped is IptvError.DnsFailure
        val isFatalAuthOrTls = isDnsFailure || mapped is IptvError.TlsError ||
            mapped is IptvError.Unauthorized || mapped is IptvError.ConnectionRefused

        // 1) Bounded recovery for HTTP 406 across every media type. Xtream movies use
        // extension alternatives; live/series keep their original URL and only vary the
        // already-planned User-Agent / HTTP transport. This must run before generic fallback
        // so the bounded 406 attempt counter and attempted-index guard remain authoritative.
        // The first real playback GET is the preflight: HEAD is intentionally avoided because
        // many IPTV panels reject HEAD even when GET works.
        val isPanel406 = httpCode == 406 && currentItem != null
        if (!isFatalAuthOrTls &&
            isPanel406 &&
            http406AttemptsUsed < Http406VodRecoveryPlanner.MAX_FALLBACK_ATTEMPTS
        ) {
            val targetItem = currentItem ?: return
            val nextIdx = Http406VodRecoveryPlanner.nextAttemptIndex(attemptPlan, attemptedPlanIndices)
            if (nextIdx != null) {
                http406AttemptsUsed++
                attemptIndex = nextIdx
                attemptedPlanIndices.add(nextIdx)
                val nextSpec = attemptPlan[nextIdx]
                val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
                _playbackState.value = PlaybackUiState.Reconnecting(
                    attempt = http406AttemptsUsed,
                    maxAttempts = Http406VodRecoveryPlanner.MAX_FALLBACK_ATTEMPTS,
                    detailLabel = "HTTP 406 · ${nextSpec.label}"
                )
                reconnectJob?.cancel()
                reconnectJob = scope.launch {
                    runCatching { exoPlayer.stop() }
                    evictAllSockets()
                    delay(450L)
                    if (!released && currentItem?.id == targetItem.id) {
                        runCatching { prepareAttempt(targetItem, nextSpec, resumePos) }
                            .onFailure { publishInitFailure(it) }
                    }
                }
                return
            }
        }

        // 2) Switch compatibility mode (OkHttp -> Alt Format -> Native HttpURLConnection -> Root Xtream URL)
        val canSwitchPlan = !isFatalAuthOrTls &&
            !isPanel406 &&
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
                attempt = attemptIndex + 1,
                maxAttempts = attemptPlan.size,
                detailLabel = nextSpec.label
            )
            reconnectJob?.cancel()
            reconnectJob = scope.launch {
                // Release previous stream socket cleanly so max_connections=1 panels free the slot.
                runCatching { exoPlayer.stop() }
                evictAllSockets()
                delay(700L)
                if (!released) {
                    currentItem?.let { item ->
                        runCatching { prepareAttempt(item, nextSpec, resumePos) }
                            .onFailure { publishInitFailure(it) }
                    }
                }
            }
            return
        }

        // 3) Bounded, diagnostic-aware compatibility recovery for HTTP 456 / 458:
        // Many XUI/Xtream panels return 456 purely for container mismatch (.m3u8 vs .ts),
        // rejected User-Agent, or expired Stalker create_link token.
        // We check player_api.php FIRST and stop immediately if the account is blocked or full.
        if (!isFatalAuthOrTls &&
            (httpCode == 456 || httpCode == 458) &&
            http456AttemptsUsed < Http456RecoveryPlanner.MAX_456_FALLBACK_ATTEMPTS &&
            currentItem != null
        ) {
            val targetItem = currentItem!!
            val resumePos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val isStalkerTokenStream = onResolveStreamUrl != null &&
                resolvedBaseUrl != null &&
                resolvedBaseUrl != targetItem.streamUrl
            _playbackState.value = PlaybackUiState.Reconnecting(
                attempt = http456AttemptsUsed + 1,
                maxAttempts = Http456RecoveryPlanner.MAX_456_FALLBACK_ATTEMPTS + 1,
                detailLabel = "HTTP $httpCode · Checking account & format"
            )
            reconnectJob?.cancel()
            reconnectJob = scope.launch {
                runCatching { exoPlayer.stop() }
                evictAllSockets()

                if (!diagnosticsCheckedForLoad && onDiagnoseAccount != null) {
                    diagnosticsCheckedForLoad = true
                    cachedDiagnosticsForLoad = runCatching {
                        onDiagnoseAccount.invoke(targetItem)
                    }.getOrNull()
                }
                if (released || currentItem?.id != targetItem.id) return@launch

                val diag = cachedDiagnosticsForLoad
                if (Http456RecoveryPlanner.shouldStopForDiagnostics(diag)) {
                    _playbackState.value = PlaybackUiState.Error(
                        code = mapped?.code ?: "HTTP_$httpCode",
                        message = runCatching { RedactedLogger.redactText(mapped?.title ?: "Response code: $httpCode") }
                            .getOrDefault("Response code: $httpCode"),
                        suggestion = mapped?.suggestion.orEmpty(),
                        httpStatusCode = httpCode,
                        responseHeadersSummary = headersSummary,
                        triedModes = triedLabels.toList(),
                        accountDiagnostics = diag,
                        isDiagnosingAccount = false
                    )
                    return@launch
                }

                // For Stalker/MAG portals, refresh the tokenized create_link URL once on HTTP 456.
                if (isStalkerTokenStream && !stalkerReResolvedFor456) {
                    stalkerReResolvedFor456 = true
                    http456AttemptsUsed++
                    delay(Http456RecoveryPlanner.SLOT_RELEASE_DELAY_MS)
                    if (released || currentItem?.id != targetItem.id) return@launch
                    val freshItem = runCatching { onResolveStreamUrl.invoke(targetItem) }.getOrNull()
                    val freshUrl = freshItem?.streamUrl
                    if (freshItem != null && !freshUrl.isNullOrBlank()) {
                        resolvedBaseUrl = freshUrl
                        attemptPlan = buildAttemptPlan(
                            freshItem,
                            freshUrl,
                            settings.streamFormatPreference,
                            settings.playerUserAgentPreset
                        )
                        attemptIndex = 0
                        attemptedPlanIndices.clear()
                        val first = attemptPlan.firstOrNull()
                        if (first != null) {
                            runCatching { prepareAttempt(freshItem, first, resumePos) }
                                .onFailure { publishInitFailure(it) }
                            return@launch
                        }
                    }
                }

                val allowedFormats = diag?.allowedOutputFormats.orEmpty()
                val nextIdx = Http456RecoveryPlanner.nextAttemptIndex(
                    plan = attemptPlan,
                    currentIndex = attemptIndex,
                    attemptedIndices = attemptedPlanIndices,
                    allowedOutputFormats = allowedFormats
                )
                if (nextIdx != null) {
                    http456AttemptsUsed++
                    attemptIndex = nextIdx
                    val nextSpec = attemptPlan[nextIdx]
                    _playbackState.value = PlaybackUiState.Reconnecting(
                        attempt = http456AttemptsUsed + 1,
                        maxAttempts = Http456RecoveryPlanner.MAX_456_FALLBACK_ATTEMPTS + 1,
                        detailLabel = nextSpec.label
                    )
                    delay(Http456RecoveryPlanner.SLOT_RELEASE_DELAY_MS)
                    if (!released && currentItem?.id == targetItem.id) {
                        runCatching { prepareAttempt(targetItem, nextSpec, resumePos) }
                            .onFailure { publishInitFailure(it) }
                    }
                    return@launch
                }

                // All bounded compatibility attempts exhausted — report error cleanly with diagnostics.
                _playbackState.value = PlaybackUiState.Error(
                    code = mapped?.code ?: "HTTP_$httpCode",
                    message = runCatching { RedactedLogger.redactText(mapped?.title ?: "Response code: $httpCode") }
                        .getOrDefault("Response code: $httpCode"),
                    suggestion = mapped?.suggestion.orEmpty(),
                    httpStatusCode = httpCode,
                    responseHeadersSummary = headersSummary,
                    triedModes = triedLabels.toList(),
                    accountDiagnostics = diag,
                    isDiagnosingAccount = false
                )
            }
            return
        }

        // 2) Only retry transient network/read errors — NEVER hammer HTTP 456/458/401/403/404/406/DNS/TLS!
        val isTransientRetryable = !isFatalAuthOrTls &&
            httpCode != 456 && httpCode != 458 &&
            httpCode != 401 && httpCode != 403 && httpCode != 404 && httpCode != 406 &&
            httpCode != 512 &&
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
                if (released) return@launch
                val lastPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                runCatching {
                    exoPlayer.prepare()
                    if (lastPos > 0L && !exoPlayer.isCurrentMediaItemLive) {
                        exoPlayer.seekTo(lastPos)
                    }
                    exoPlayer.playWhenReady = true
                }.onFailure { publishInitFailure(it) }
            }
            return
        }

        val code = mapped?.code ?: error.errorCodeName
        val detail = when {
            mapped != null -> mapped.title
            httpCode != null -> "Response code: $httpCode"
            else -> error.cause?.localizedMessage
                ?: error.localizedMessage
                ?: "Stream playback failed (${error.errorCodeName})."
        }
        val safeDetail = runCatching { RedactedLogger.redactText(detail) }
            .getOrDefault("Stream playback failed (${error.errorCodeName}).")
        val shouldDiagnose = !diagnosticsCheckedForLoad &&
            (httpCode == 401 || httpCode == 456 || httpCode == 458 || httpCode == 403 || httpCode == 512) &&
            onDiagnoseAccount != null && currentItem != null

        val errState = PlaybackUiState.Error(
            code = code,
            message = safeDetail,
            suggestion = mapped?.suggestion.orEmpty(),
            httpStatusCode = httpCode,
            responseHeadersSummary = headersSummary,
            triedModes = triedLabels.toList(),
            accountDiagnostics = cachedDiagnosticsForLoad,
            isDiagnosingAccount = shouldDiagnose
        )
        _playbackState.value = errState

        if (shouldDiagnose) {
            diagnosticsCheckedForLoad = true
            val targetItem = currentItem ?: return
            diagJob?.cancel()
            diagJob = scope.launch {
                val diag = runCatching {
                    onDiagnoseAccount.invoke(targetItem)
                }.getOrNull()
                cachedDiagnosticsForLoad = diag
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

    private fun publishInitFailure(t: Throwable) {
        val message = runCatching {
            RedactedLogger.redactText(t.localizedMessage ?: "Unable to start playback.")
        }.getOrDefault("Unable to start playback.")
        _playbackState.value = PlaybackUiState.Error(
            code = "PLAYER_INIT",
            message = message.ifBlank { "Unable to start playback." },
            triedModes = triedLabels.toList()
        )
    }

    fun load(
        item: MediaItemUi,
        formatOverride: StreamFormatPreference? = null,
        uaOverride: PlayerUserAgentPreset? = null
    ) {
        if (released) return
        currentItem = item
        // A fresh load (retry / channel switch / format change) must re-resolve one-time Stalker links.
        resolvedBaseUrl = null
        reconnectAttempts = 0
        reconnectJob?.cancel()
        diagJob?.cancel()
        triedLabels.clear()
        attemptedPlanIndices.clear()
        http456AttemptsUsed = 0
        http406AttemptsUsed = 0
        cachedDiagnosticsForLoad = null
        diagnosticsCheckedForLoad = false
        stalkerReResolvedFor456 = false
        triedAudioTrackIds.clear()
        audioRecoveryStep = if (audioMode == AudioOutputMode.SAFE_STEREO_PCM) 1 else 0
        if (audioMode == AudioOutputMode.MUTED_VIDEO_ONLY) {
            // Re-enable stereo safe audio on the next fresh load or retry rather than staying permanently muted.
            rebuildPlayerForAudioMode(AudioOutputMode.SAFE_STEREO_PCM)
            audioRecoveryStep = 1
            _audioFallbackNotice.value = AudioFallbackNotice.SAFE_STEREO
        }
        attemptPlan = emptyList()
        attemptIndex = 0
        _audioTracks.value = emptyList()
        _subtitleTracks.value = emptyList()
        _videoQualities.value = emptyList()
        _positionMs.value = 0L
        _durationMs.value = 0L
        _playbackState.value = PlaybackUiState.Buffering
        runCatching { exoPlayer.stop() }
        releaseTransientClients()

        val resolver = onResolveStreamUrl
        if (resolver != null) {
            reconnectJob = scope.launch {
                val resolvedItem = try {
                    resolver(item)
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    item
                }
                if (released || currentItem?.id != item.id) return@launch
                resolvedBaseUrl = resolvedItem.streamUrl
                val base = resolvedItem.streamUrl.ifBlank { item.streamUrl }
                runCatching { startWithPlan(resolvedItem, base, formatOverride, uaOverride) }
                    .onFailure { publishInitFailure(it) }
            }
        } else {
            runCatching { startWithPlan(item, item.streamUrl, formatOverride, uaOverride) }
                .onFailure { publishInitFailure(it) }
        }
    }

    private fun startWithPlan(
        item: MediaItemUi,
        effectiveUrl: String,
        formatOverride: StreamFormatPreference?,
        uaOverride: PlayerUserAgentPreset?
    ) {
        if (effectiveUrl.isBlank()) {
            publishInitFailure(IllegalStateException("No playable stream URL was found for this item."))
            return
        }
        val chosenFormat = formatOverride ?: settings.streamFormatPreference
        val chosenUa = uaOverride ?: settings.playerUserAgentPreset
        attemptPlan = buildAttemptPlan(item, effectiveUrl, chosenFormat, chosenUa)
        attemptIndex = 0
        val first = attemptPlan.firstOrNull() ?: run {
            publishInitFailure(IllegalStateException("No playable stream URL was found for this item."))
            return
        }

        val resumePos = if (item.resumePositionMs > 2_000L && item.mediaType != MediaType.LIVE) {
            item.resumePositionMs
        } else 0L

        prepareAttempt(item, first, resumePos)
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
        val extraHeaders = item.httpHeaders
            .filterKeys { !it.equals("User-Agent", true) }
            .toMutableMap()
        if (extraHeaders.keys.any { it.equals("Cookie", true) }) {
            val cookieHost = runCatching { java.net.URL(effectiveUrl).host }.getOrNull()
            if (!cookieHost.isNullOrBlank()) extraHeaders[STALKER_COOKIE_HOST_HEADER] = cookieHost
            else extraHeaders.keys.filter { it.equals("Cookie", true) }.forEach(extraHeaders::remove)
        }
        val playlistUa = item.httpHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", true) }?.value?.takeIf { it.isNotBlank() }

        val candidates = when (item.mediaType) {
            MediaType.LIVE -> NisouHttpClient.buildLiveStreamCandidates(effectiveUrl, preferredFormat)
            MediaType.MOVIE -> Http406VodRecoveryPlanner.buildCandidates(effectiveUrl)
            else -> listOf(effectiveUrl.trim() to "VOD")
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

        val uniquePlan = plan.distinctBy { "${it.transport}|${it.userAgent}|${it.url}" }
        if (item.mediaType == MediaType.MOVIE) {
            val cached = runCatching {
                VodRecoveryCache.read(
                    appContext.getSharedPreferences(VodRecoveryCache.PREFS_NAME, Context.MODE_PRIVATE),
                    item.streamUrl
                )
            }.getOrNull()
            return VodRecoveryCache.reorder(uniquePlan, cached)
        }
        return uniquePlan
    }

    private fun cacheSuccessfulVodAttempt(item: MediaItemUi, successfulIndex: Int) {
        if (item.mediaType != MediaType.MOVIE) return
        runCatching {
            val successfulSpec = attemptPlan.getOrNull(successfulIndex) ?: return
            VodRecoveryCache.write(
                appContext.getSharedPreferences(VodRecoveryCache.PREFS_NAME, Context.MODE_PRIVATE),
                item.streamUrl,
                successfulSpec
            )
        }
    }

    private fun prepareAttempt(item: MediaItemUi, spec: StreamAttemptSpec, resumePositionMs: Long) {
        attemptedPlanIndices.add(attemptIndex)
        if (spec.label !in triedLabels) {
            triedLabels.add(spec.label)
        }
        val uri = Uri.parse(spec.url)
        val path = uri.path.orEmpty().lowercase(Locale.ROOT)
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
                val nativeProps = buildMap<String, String> {
                    put("Accept", "*/*")
                    put("Accept-Encoding", "identity")
                    putAll(spec.extraHeaders.filterKeys {
                        !it.equals("Cookie", true) && !it.equals(STALKER_COOKIE_HOST_HEADER, true)
                    })
                }
                DefaultHttpDataSource.Factory()
                    .setUserAgent(spec.userAgent)
                    .setConnectTimeoutMs(connectMs)
                    .setReadTimeoutMs(readMs)
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(nativeProps)
            }
        }

        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(builder.build())
        exoPlayer.setMediaSource(mediaSource, resumePositionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun togglePlayPause() {
        if (released) return
        runCatching {
            when {
                exoPlayer.playbackState == Player.STATE_ENDED -> {
                    exoPlayer.seekTo(0L)
                    exoPlayer.play()
                }
                exoPlayer.playWhenReady -> exoPlayer.pause()
                else -> exoPlayer.play()
            }
        }
    }

    fun seekBy(deltaMs: Long) {
        if (released || exoPlayer.isCurrentMediaItemLive) return
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        exoPlayer.seekTo(target)
        _positionMs.value = target
    }

    fun seekTo(positionMs: Long) {
        if (released || exoPlayer.isCurrentMediaItemLive) return
        val target = positionMs.coerceAtLeast(0L)
        exoPlayer.seekTo(target)
        _positionMs.value = target
    }

    fun selectAudioTrack(option: TrackOption) {
        if (released) return
        if (audioMode == AudioOutputMode.MUTED_VIDEO_ONLY) {
            // The muted fallback disables audio through track selection; its AudioSink is still
            // compatible with SAFE_STEREO_PCM. Re-enable audio on the same player so the
            // TrackGroup supplied by the UI remains valid (rebuilding here would invalidate it).
            audioMode = AudioOutputMode.SAFE_STEREO_PCM
            audioRecoveryStep = 1
            _audioFallbackNotice.value = AudioFallbackNotice.SAFE_STEREO
            trackSelector.parameters = trackSelector.buildUponParameters()
                .setMaxAudioChannelCount(2)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .build()
        }
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
        val group = option.group
        if (group == null) {
            builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        } else {
            builder.setOverrideForType(TrackSelectionOverride(group, option.trackIndex))
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    fun selectSubtitleTrack(option: TrackOption) {
        if (released) return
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
        if (released) return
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
        var anyAudioSelected = false

        tracks.groups.forEachIndexed { gIdx, group ->
            val mediaGroup = group.mediaTrackGroup
            for (tIdx in 0 until mediaGroup.length) {
                val fmt = mediaGroup.getFormat(tIdx)
                val selected = group.isTrackSelected(tIdx)
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        val lang = fmt.language?.uppercase(Locale.ROOT) ?: "UND"
                        val label = fmt.label?.takeIf { it.isNotBlank() } ?: "Audio $lang"
                        if (selected) anyAudioSelected = true
                        audio.add(TrackOption("a_${gIdx}_$tIdx", label, mediaGroup, tIdx, selected))
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val lang = fmt.language?.uppercase(Locale.ROOT) ?: "SUB"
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
        if (audio.isNotEmpty()) {
            audio.add(0, TrackOption("auto_audio", "Auto", null, -1, !anyAudioSelected))
        }
        _audioTracks.value = audio
        _subtitleTracks.value = subs
        _videoQualities.value = qualities
    }

    private fun startProgressTicker() {
        progressJob = scope.launch {
            while (!released) {
                delay(1000L)
                if (released) break
                _positionMs.value = runCatching { exoPlayer.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
                _durationMs.value = runCatching { exoPlayer.duration }.getOrDefault(0L).coerceAtLeast(0L)
            }
        }
    }

    fun persistNow() {
        val item = currentItem ?: return
        if (item.mediaType == MediaType.LIVE) return
        val pos = runCatching { exoPlayer.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
        val dur = runCatching { exoPlayer.duration }.getOrDefault(0L).coerceAtLeast(0L)
        if (pos > 0L) {
            runCatching { onProgressPersist(item, pos, dur) }
        }
    }

    fun pause() {
        if (released) return
        runCatching { persistNow() }
        runCatching { exoPlayer.pause() }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { persistNow() }
        reconnectJob?.cancel()
        progressJob?.cancel()
        diagJob?.cancel()
        scope.cancel()
        runCatching { exoPlayer.removeListener(listener) }
        runCatching { exoPlayer.stop() }
        runCatching { exoPlayer.release() }
        // Close sockets and dispatcher executors for every client at session end.
        activeClients.toList().forEach { closeStreamClient(it) }
        activeClients.clear()
    }
}
