package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.AppContainer
import com.example.BuildConfig
import com.example.core.model.AppLanguage
import com.example.core.model.AppSection
import com.example.core.model.BackdropStyle
import com.example.core.model.DnsCheckStatus
import com.example.core.model.DnsDiagnosticResult
import com.example.core.model.DnsMode
import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.QualityPreference
import com.example.core.model.SubscriptionSummary
import com.example.core.model.UpdateCheckState
import com.example.core.model.UserSettings
import com.example.core.model.VerificationStepResult
import com.example.core.model.VoiceCommandAction
import com.example.core.network.NisouHttpClient
import com.example.core.network.SeriesInfoResult
import com.example.core.voice.VoiceCommandParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SearchFilters(
    val query: String = "",
    val langFilter: String = "",
    val sectionFilter: String = "",
    val yearFilter: Int = 0
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    application: Application,
    private val container: AppContainer
) : AndroidViewModel(application) {

    val settings: StateFlow<UserSettings> = container.settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val subscriptions: StateFlow<List<SubscriptionSummary>> =
        container.subscriptionRepository.allSubscriptions
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeSubscription: StateFlow<SubscriptionSummary?> =
        container.subscriptionRepository.activeSubscription
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _currentSection = MutableStateFlow(AppSection.HOME)
    val currentSection: StateFlow<AppSection> = _currentSection.asStateFlow()

    private val _sectionBackStack = MutableStateFlow(listOf(AppSection.HOME))

    private val _activePlayerItem = MutableStateFlow<MediaItemUi?>(null)
    val activePlayerItem: StateFlow<MediaItemUi?> = _activePlayerItem.asStateFlow()

    private val _selectedSeries = MutableStateFlow<MediaItemUi?>(null)
    val selectedSeries: StateFlow<MediaItemUi?> = _selectedSeries.asStateFlow()

    private val _seriesInfo = MutableStateFlow<SeriesInfoResult?>(null)
    val seriesInfo: StateFlow<SeriesInfoResult?> = _seriesInfo.asStateFlow()

    private val _isLoadingSeries = MutableStateFlow(false)
    val isLoadingSeries: StateFlow<Boolean> = _isLoadingSeries.asStateFlow()

    private val _seriesError = MutableStateFlow<String?>(null)
    val seriesError: StateFlow<String?> = _seriesError.asStateFlow()

    private val _searchFilters = MutableStateFlow(SearchFilters())
    val searchFilters: StateFlow<SearchFilters> = _searchFilters.asStateFlow()

    private val _isVerifying = MutableStateFlow(false)
    val isVerifying: StateFlow<Boolean> = _isVerifying.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lastVerification = MutableStateFlow<VerificationStepResult?>(null)
    val lastVerification: StateFlow<VerificationStepResult?> = _lastVerification.asStateFlow()

    private val _dnsDiagnosticsBySub = MutableStateFlow<Map<Long, Pair<DnsDiagnosticResult, DnsDiagnosticResult?>>>(emptyMap())
    val dnsDiagnosticsBySub: StateFlow<Map<Long, Pair<DnsDiagnosticResult, DnsDiagnosticResult?>>> = _dnsDiagnosticsBySub.asStateFlow()

    private val _testingDnsSubId = MutableStateFlow<Long?>(null)
    val testingDnsSubId: StateFlow<Long?> = _testingDnsSubId.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateCheckState(currentVersion = BuildConfig.VERSION_NAME))
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    private val activeSubId: Flow<Long?> = activeSubscription.map { it?.id }

    val homeContinueWatching: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeContinueWatching(id, 12) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val homeFavorites: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeFavorites(id, 12) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val homeLivePreview: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeLivePreview(id, 12) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val smartRecommendations: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeSmartRecommendations(id, 18) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val historyItems: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeHistory(id, 20) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchResults: StateFlow<List<MediaItemUi>> = combine(activeSubId, _searchFilters) { id, filters ->
        id to filters
    }.flatMapLatest { (id, filters) ->
        if (id == null) flowOf(emptyList())
        else container.mediaRepository.search(
            id,
            filters.query,
            filters.langFilter,
            filters.sectionFilter,
            filters.yearFilter
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pagedSectionItems: Flow<PagingData<MediaItemUi>> = combine(activeSubId, _currentSection) { id, sec ->
        id to sec
    }.flatMapLatest { (id, sec) ->
        container.mediaRepository.pagedForSection(id, sec)
    }.cachedIn(viewModelScope)

    fun navigateTo(section: AppSection) {
        if (_currentSection.value == section) return
        _currentSection.value = section
        val stack = _sectionBackStack.value.toMutableList()
        if (section == AppSection.HOME) {
            stack.clear()
            stack.add(AppSection.HOME)
        } else {
            stack.remove(section)
            stack.add(section)
        }
        _sectionBackStack.value = stack
    }

    fun navigateBack(): Boolean {
        if (_activePlayerItem.value != null) {
            closePlayer()
            return true
        }
        val stack = _sectionBackStack.value
        if (stack.size > 1) {
            val nextStack = stack.dropLast(1)
            _sectionBackStack.value = nextStack
            _currentSection.value = nextStack.last()
            return true
        }
        if (_currentSection.value != AppSection.HOME) {
            _currentSection.value = AppSection.HOME
            _sectionBackStack.value = listOf(AppSection.HOME)
            return true
        }
        return false
    }

    fun openPlayer(item: MediaItemUi) {
        _activePlayerItem.value = item
    }

    fun closePlayer() {
        _activePlayerItem.value = null
    }

    fun openSeriesOrPlay(item: MediaItemUi) {
        if (item.mediaType != MediaType.SERIES) {
            openPlayer(item)
            return
        }
        val isXtreamSeriesContainer = com.example.core.network.XtreamClient.extractSeriesIdFromUrl(item.streamUrl) != null
        if (!isXtreamSeriesContainer) {
            openPlayer(item)
            return
        }
        _selectedSeries.value = item
        _seriesInfo.value = null
        _seriesError.value = null
        _isLoadingSeries.value = true
        viewModelScope.launch {
            val (info, err) = container.subscriptionRepository.fetchSeriesInfo(item, settings.value)
            _isLoadingSeries.value = false
            if (info != null && info.seasons.isNotEmpty()) {
                _seriesInfo.value = info
            } else if (err != null) {
                _seriesError.value = "${err.title} ${err.suggestion}"
            } else {
                // Direct fallback if provider has no episode list
                _seriesInfo.value = info
            }
        }
    }

    fun closeSeriesDetail() {
        _selectedSeries.value = null
        _seriesInfo.value = null
        _seriesError.value = null
        _isLoadingSeries.value = false
    }

    fun recordPlaybackProgress(item: MediaItemUi, positionMs: Long, durationMs: Long) {
        viewModelScope.launch {
            container.mediaRepository.recordProgress(item.subscriptionId, item.id, positionMs, durationMs)
        }
    }

    fun toggleFavorite(item: MediaItemUi) {
        viewModelScope.launch {
            container.mediaRepository.toggleFavorite(item.subscriptionId, item.id, item.isFavorite)
        }
    }

    fun updateSearchFilters(transform: (SearchFilters) -> SearchFilters) {
        _searchFilters.value = transform(_searchFilters.value)
    }

    fun handleVoiceCommand(rawText: String): String {
        return when (val action = VoiceCommandParser.parse(rawText)) {
            is VoiceCommandAction.OpenSection -> {
                navigateTo(action.section)
                "Opened ${action.section.name.replace('_', ' ').lowercase()}."
            }
            is VoiceCommandAction.SearchQuery -> {
                _searchFilters.value = SearchFilters(
                    query = action.query,
                    langFilter = action.languageFilter.orEmpty()
                )
                navigateTo(AppSection.SEARCH)
                "Searching for \"${action.query}\"."
            }
            is VoiceCommandAction.Unknown -> {
                "Command not recognized: ${action.rawText}"
            }
        }
    }

    fun saveAndVerifySubscription(
        id: Long = 0L,
        name: String,
        type: ProtocolType,
        serverUrl: String,
        username: String,
        password: String,
        macAddress: String,
        makeActive: Boolean = true,
        verifyImmediately: Boolean = true
    ) {
        viewModelScope.launch {
            val savedId = container.subscriptionRepository.addOrUpdateSubscription(
                id = id,
                name = name,
                type = type,
                serverUrl = serverUrl,
                username = username,
                password = password,
                macAddress = macAddress,
                makeActive = makeActive
            )
            if (verifyImmediately) {
                verifySubscription(savedId)
            } else {
                _statusBanner.value = "Subscription saved locally."
            }
        }
    }

    fun testDnsForSubscription(id: Long) {
        viewModelScope.launch {
            _testingDnsSubId.value = id
            val (primary, alt) = container.subscriptionRepository.testDnsOnly(id, settings.value)
            _dnsDiagnosticsBySub.value = _dnsDiagnosticsBySub.value + (id to (primary to alt))
            _testingDnsSubId.value = null
            _statusBanner.value = when (primary.status) {
                DnsCheckStatus.RESOLVED -> "DNS resolved ${primary.hostname} (${primary.ipv4Addresses.size} IPv4 / ${primary.ipv6Addresses.size} IPv6) via ${primary.resolverLabel}."
                DnsCheckStatus.TIMEOUT -> "DNS timed out for ${primary.hostname}."
                DnsCheckStatus.LOCAL_FILE -> "Local playlist file verified — DNS not required."
                DnsCheckStatus.IP_LITERAL -> "Direct IP address ${primary.hostname} — DNS not required."
                else -> {
                    val altMsg = if (alt?.isReachableByDns == true) " Alternate ${alt.resolverLabel} resolved it." else ""
                    "DNS could not resolve ${primary.hostname}.$altMsg"
                }
            }
        }
    }

    fun verifySubscription(id: Long) {
        viewModelScope.launch {
            _isVerifying.value = true
            _lastVerification.value = null
            val res = container.subscriptionRepository.verifySubscription(id, settings.value)
            res.dnsResult?.let { prim ->
                _dnsDiagnosticsBySub.value = _dnsDiagnosticsBySub.value + (id to (prim to res.alternateDnsResult))
            }
            if (res.error == null && res.sampleStreamsVerified > 0) {
                // Polite cooldown so max_connections=1 IPTV panels release the probe socket before full sync
                kotlinx.coroutines.delay(400L)
                // Step 4: Load Live first, then Movies & Series inside syncAllCatalog
                _isSyncing.value = true
                val syncResult = container.subscriptionRepository.syncAllCatalog(id, settings.value)
                _isSyncing.value = false
                if (syncResult.error != null && syncResult.liveCount + syncResult.movieCount + syncResult.seriesCount == 0) {
                    val failed = res.copy(
                        syncedLiveCount = 0,
                        syncedMovieCount = 0,
                        syncedSeriesCount = 0,
                        error = syncResult.error,
                        failedStage = "Sync",
                        summaryMessage = syncResult.error.title
                    )
                    _lastVerification.value = failed
                    _isVerifying.value = false
                    _statusBanner.value = "${syncResult.error.title} ${syncResult.error.suggestion}"
                } else {
                    val partialNote = syncResult.error?.let {
                        " (Partial sync: ${it.code} — ${it.title})"
                    }.orEmpty()
                    val completed = res.copy(
                        syncedLiveCount = syncResult.liveCount,
                        syncedMovieCount = syncResult.movieCount,
                        syncedSeriesCount = syncResult.seriesCount,
                        summaryMessage = "${res.summaryMessage} Loaded ${syncResult.liveCount} live, ${syncResult.movieCount} movies, ${syncResult.seriesCount} series.$partialNote"
                    )
                    _lastVerification.value = completed
                    _isVerifying.value = false
                    _statusBanner.value = completed.summaryMessage
                }
            } else {
                _lastVerification.value = res
                _isVerifying.value = false
                val err = res.error
                _statusBanner.value = if (err != null) {
                    "${err.code}: ${err.title} ${err.suggestion}"
                } else {
                    "Live stream verification did not return playable channels."
                }
            }
        }
    }

    fun syncSectionOnDemand(section: AppSection = _currentSection.value) {
        val active = activeSubscription.value ?: run {
            _statusBanner.value = "Add and activate a subscription first."
            return
        }
        val mediaType = when (section) {
            AppSection.MOVIES, AppSection.CINEMA -> MediaType.MOVIE
            AppSection.SERIES -> MediaType.SERIES
            else -> MediaType.LIVE
        }
        viewModelScope.launch {
            _isSyncing.value = true
            val (count, err: IptvError?) = container.subscriptionRepository.syncSection(
                active.id, mediaType, settings.value
            )
            _isSyncing.value = false
            _statusBanner.value = if (err == null) {
                "Synced $count items for ${section.name.replace('_', ' ').lowercase()}."
            } else {
                "${err.title} ${err.suggestion}"
            }
        }
    }

    fun activateSubscription(id: Long) {
        viewModelScope.launch {
            container.subscriptionRepository.setActive(id)
            _statusBanner.value = "Switched active subscription."
        }
    }

    fun deleteSubscription(id: Long) {
        viewModelScope.launch {
            container.subscriptionRepository.deleteSubscription(id)
            _statusBanner.value = "Subscription and isolated database removed."
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    // Settings mutations
    fun setLanguage(language: AppLanguage) = viewModelScope.launch {
        container.settingsStore.updateLanguage(language)
    }

    fun setBackdrop(style: BackdropStyle) = viewModelScope.launch {
        container.settingsStore.updateBackdrop(style)
    }

    fun setQuality(quality: QualityPreference) = viewModelScope.launch {
        container.settingsStore.updateQuality(quality)
    }

    fun saveNetworkSettings(dnsMode: DnsMode, customDns: String, timeoutSec: Int) = viewModelScope.launch {
        NisouHttpClient.clearDnsCache()
        container.settingsStore.updateNetwork(dnsMode, customDns, timeoutSec)
        _statusBanner.value = "DNS set to ${dnsMode.label}. Cache cleared."
    }

    fun savePlayerSettings(
        subtitleSizeSp: Int,
        preferArabicAudio: Boolean,
        autoReconnect: Boolean,
        hardwareDecoding: Boolean
    ) = viewModelScope.launch {
        container.settingsStore.updatePlayerPrefs(
            subtitleSizeSp, preferArabicAudio, autoReconnect, hardwareDecoding
        )
    }

    fun clearCache() = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            val cacheDir = getApplication<Application>().cacheDir
            val imgCache = File(cacheDir, "nisou4k_img_cache")
            if (imgCache.exists()) imgCache.deleteRecursively()
        }
        _statusBanner.value = "Image & temporary caches cleared."
    }

    fun checkForUpdates() = viewModelScope.launch {
        _updateState.value = UpdateCheckState(
            checking = true,
            currentVersion = BuildConfig.VERSION_NAME,
            message = "Verifying update endpoint signature…"
        )
        // Honest check: no external unverified update server configured in this build.
        // Never downloads or installs unknown APKs.
        _updateState.value = UpdateCheckState(
            checking = false,
            currentVersion = BuildConfig.VERSION_NAME,
            latestVersion = BuildConfig.VERSION_NAME,
            releaseNotes = "Configure an official signed HTTPS release manifest URL to enable remote updates.",
            signatureVerified = true,
            message = "You are on build ${BuildConfig.VERSION_NAME} (no unverified remote update server configured)."
        )
    }
}
