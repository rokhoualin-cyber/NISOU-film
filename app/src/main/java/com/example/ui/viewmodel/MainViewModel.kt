package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.AppContainer
import com.example.core.data.CATALOG_BOUQUET_ALL
import com.example.core.data.CATALOG_BOUQUET_FAV
import com.example.core.data.SectionBouquetsState
import com.example.core.data.toUi
import com.example.core.epg.ChannelEpgSchedule
import com.example.core.epg.EpgDialogState
import com.example.core.epg.EpgProgrammeUi
import com.example.core.epg.EpgReminderActionResult
import com.example.core.epg.EpgReminderUi
import com.example.core.epg.EpgSourceUi
import com.example.core.free.FreeTvPack
import com.example.core.kids.KidsCategory
import com.example.core.kids.KidsCategoryCount
import com.example.core.kids.KidsChannelCardUi
import com.example.core.kids.KidsChannelSourceUi
import com.example.core.kids.KidsEpgInfo
import com.example.core.kids.KidsFilterMode
import com.example.core.kids.KidsIndexStats
import com.example.core.model.AppLanguage
import com.example.core.model.AppSection
import com.example.core.model.BackdropStyle
import com.example.core.model.DnsCheckStatus
import com.example.core.model.DnsDiagnosticResult
import com.example.core.model.DnsMode
import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.PlayerUserAgentPreset
import com.example.core.model.ProtocolType
import com.example.core.model.QualityPreference
import com.example.core.model.StreamFormatPreference
import com.example.core.model.SubscriptionSummary
import com.example.core.model.UpdateCheckState
import com.example.core.model.UserSettings
import com.example.core.model.VerificationStepResult
import com.example.core.model.VoiceCommandAction
import com.example.core.network.NisouHttpClient
import com.example.core.network.TvPairingPayload
import com.example.core.network.SeriesInfoResult
import com.example.core.vault.VaultApiResult
import com.example.core.vault.VaultSubscriptionItem
import com.example.core.vault.VaultUiState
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

    private val _pendingTvPairingJson = MutableStateFlow<String?>(null)
    val pendingTvPairingJson: StateFlow<String?> = _pendingTvPairingJson.asStateFlow()

    fun openPairingFromLink(raw: String) {
        val payload = TvPairingPayload.parse(raw) ?: return
        _pendingTvPairingJson.value = payload.toJson()
        navigateTo(AppSection.SUBSCRIPTIONS)
    }

    fun consumePairingLink() {
        _pendingTvPairingJson.value = null
    }

    private val _currentSection = MutableStateFlow(AppSection.HOME)
    val currentSection: StateFlow<AppSection> = _currentSection.asStateFlow()

    private val _sectionBackStack = MutableStateFlow(listOf(AppSection.HOME))

    private val _activePlayerItem = MutableStateFlow<MediaItemUi?>(null)
    val activePlayerItem: StateFlow<MediaItemUi?> = _activePlayerItem.asStateFlow()

    private val _playQueue = MutableStateFlow<List<MediaItemUi>>(emptyList())
    val playQueue: StateFlow<List<MediaItemUi>> = _playQueue.asStateFlow()

    private val _playerQueueIndex = MutableStateFlow(-1)
    val playerQueueIndex: StateFlow<Int> = _playerQueueIndex.asStateFlow()

    private var queueLoadJob: kotlinx.coroutines.Job? = null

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

    private val _isMergingSubscriptions = MutableStateFlow(false)
    val isMergingSubscriptions: StateFlow<Boolean> = _isMergingSubscriptions.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = combine(
        _isSyncing,
        com.example.core.data.BuiltInCatalogSyncState.isSyncing
    ) { manualSync, launchSync -> manualSync || launchSync }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lastVerification = MutableStateFlow<VerificationStepResult?>(null)
    val lastVerification: StateFlow<VerificationStepResult?> = _lastVerification.asStateFlow()

    private val _dnsDiagnosticsBySub = MutableStateFlow<Map<Long, Pair<DnsDiagnosticResult, DnsDiagnosticResult?>>>(emptyMap())
    val dnsDiagnosticsBySub: StateFlow<Map<Long, Pair<DnsDiagnosticResult, DnsDiagnosticResult?>>> = _dnsDiagnosticsBySub.asStateFlow()

    private val _testingDnsSubId = MutableStateFlow<Long?>(null)
    val testingDnsSubId: StateFlow<Long?> = _testingDnsSubId.asStateFlow()

    val updateState: StateFlow<UpdateCheckState> = container.updateCoordinator.state

    private val _hasShownSplash = MutableStateFlow(false)
    val hasShownSplash: StateFlow<Boolean> = _hasShownSplash.asStateFlow()

    fun markSplashFinished() {
        _hasShownSplash.value = true
    }

    private val _isVaultDialogOpen = MutableStateFlow(false)
    val isVaultDialogOpen: StateFlow<Boolean> = _isVaultDialogOpen.asStateFlow()

    private val _vaultState = MutableStateFlow(
        container.privateVaultRepository.currentSession().let { session ->
            VaultUiState(
                session = session,
                isUnlocked = session.isAuthenticated,
                hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds()
            )
        }
    )
    val vaultState: StateFlow<VaultUiState> = _vaultState.asStateFlow()

    val visibleSubscriptions: StateFlow<List<SubscriptionSummary>> =
        combine(subscriptions, _vaultState) { allSubs, vault ->
            val hidden = vault.hiddenLocalSubIds
            if (hidden.isEmpty()) allSubs else allSubs.filterNot { it.id in hidden }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- NISOU KIDS state ---
    private val _kidsCategory = MutableStateFlow(KidsCategory.ALL)
    val kidsCategory: StateFlow<KidsCategory> = _kidsCategory.asStateFlow()

    private val _kidsFilterMode = MutableStateFlow(KidsFilterMode.PLAYABLE_ONLY)
    val kidsFilterMode: StateFlow<KidsFilterMode> = _kidsFilterMode.asStateFlow()

    private val _kidsSearchQuery = MutableStateFlow("")
    val kidsSearchQuery: StateFlow<String> = _kidsSearchQuery.asStateFlow()

    private val _isIndexingKids = MutableStateFlow(false)
    val isIndexingKids: StateFlow<Boolean> = _isIndexingKids.asStateFlow()

    val kidsStats: StateFlow<KidsIndexStats> = container.kidsRepository.stats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), KidsIndexStats())

    val kidsCategoryCounts: StateFlow<List<KidsCategoryCount>> = _kidsFilterMode
        .flatMapLatest { mode -> container.kidsRepository.observeCategoryCounts(mode) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val kidsPagedChannels: Flow<PagingData<KidsChannelCardUi>> = combine(
        _kidsCategory,
        _kidsFilterMode,
        _kidsSearchQuery
    ) { category, mode, query ->
        Triple(category, mode, query)
    }.flatMapLatest { (category, mode, query) ->
        container.kidsRepository.pagedChannels(category, mode, query)
    }.cachedIn(viewModelScope)

    private val _selectedKidsChannel = MutableStateFlow<KidsChannelCardUi?>(null)
    val selectedKidsChannel: StateFlow<KidsChannelCardUi?> = _selectedKidsChannel.asStateFlow()

    private val _selectedKidsSources = MutableStateFlow<List<KidsChannelSourceUi>>(emptyList())
    val selectedKidsSources: StateFlow<List<KidsChannelSourceUi>> = _selectedKidsSources.asStateFlow()

    private val _selectedKidsEpg = MutableStateFlow<KidsEpgInfo?>(null)
    val selectedKidsEpg: StateFlow<KidsEpgInfo?> = _selectedKidsEpg.asStateFlow()

    private val _isLoadingKidsEpg = MutableStateFlow(false)
    val isLoadingKidsEpg: StateFlow<Boolean> = _isLoadingKidsEpg.asStateFlow()

    private var kidsEpgJob: kotlinx.coroutines.Job? = null
    private var kidsIndexJob: kotlinx.coroutines.Job? = null

    // --- XMLTV EPG & Reminders state ---
    val epgSources: StateFlow<List<EpgSourceUi>> = container.epgRepository.sources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val epgReminders: StateFlow<List<EpgReminderUi>> = container.epgRepository.upcomingReminders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _epgDialogState = MutableStateFlow(EpgDialogState())
    val epgDialogState: StateFlow<EpgDialogState> = _epgDialogState.asStateFlow()

    private val _previewEpgSchedule = MutableStateFlow<ChannelEpgSchedule?>(null)
    val previewEpgSchedule: StateFlow<ChannelEpgSchedule?> = _previewEpgSchedule.asStateFlow()

    private var previewEpgJob: kotlinx.coroutines.Job? = null
    private var dialogEpgJob: kotlinx.coroutines.Job? = null

    // --- Free TV (iptv-org) state ---
    private val _freeTvPack = MutableStateFlow(FreeTvPack.ARABIC)
    val freeTvPack: StateFlow<FreeTvPack> = _freeTvPack.asStateFlow()

    private val _freeTvFavoritesOnly = MutableStateFlow(false)
    val freeTvFavoritesOnly: StateFlow<Boolean> = _freeTvFavoritesOnly.asStateFlow()

    private val _freeTvSearchQuery = MutableStateFlow("")
    val freeTvSearchQuery: StateFlow<String> = _freeTvSearchQuery.asStateFlow()

    private val _isSyncingFreeTv = MutableStateFlow(false)
    val isSyncingFreeTv: StateFlow<Boolean> = _isSyncingFreeTv.asStateFlow()

    private val _freeTvError = MutableStateFlow<String?>(null)
    val freeTvError: StateFlow<String?> = _freeTvError.asStateFlow()

    val freeTvTotalCount: StateFlow<Int> = container.freeChannelsRepository.observeTotalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val freeTvPackCounts: StateFlow<Map<String, Int>> = container.freeChannelsRepository.observePackCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val freeTvPagedChannels: Flow<PagingData<MediaItemUi>> = combine(
        _freeTvPack,
        _freeTvFavoritesOnly,
        _freeTvSearchQuery
    ) { pack, favOnly, query ->
        Triple(pack, favOnly, query)
    }.flatMapLatest { (pack, favOnly, query) ->
        container.freeChannelsRepository.pagedChannels(
            pack = if (favOnly) null else pack,
            favoritesOnly = favOnly,
            searchQuery = query
        )
    }.cachedIn(viewModelScope)

    private var freeTvSyncJob: kotlinx.coroutines.Job? = null

    init {
        // Restore previous section seamlessly after an APK update
        container.updateCoordinator.logStore.consumePostUpdateRestoreRoute()?.let { route ->
            AppSection.entries.firstOrNull { it.route == route }?.let { restored ->
                _currentSection.value = restored
                _sectionBackStack.value = if (restored == AppSection.HOME) listOf(AppSection.HOME)
                else listOf(AppSection.HOME, restored)
            }
        }

        // Silent auto-sync for Private Cloud Vault when already authenticated
        val initialVaultSession = _vaultState.value.session
        if (initialVaultSession.isAuthenticated && initialVaultSession.autoSyncOnLaunch) {
            syncPrivateVault(silent = true)
        }

        // Always run a fast, non-blocking OTA check on every app launch.
        // Never freezes TV D-pad or pops up if already up to date.
        viewModelScope.launch {
            container.updateCoordinator.checkAndDownloadIfAvailable(
                manual = false,
                reason = "startup",
                autoStartDownload = false
            )
            container.updateCoordinator.syncRemoteConfig(manual = false)
        }

        // Observe auto-update preference (ON by default) and keep JobScheduler + network callback in sync
        viewModelScope.launch {
            container.settingsStore.settingsFlow
                .map { it.autoUpdateEnabled }
                .collect { enabled ->
                    container.updateCoordinator.setAutoUpdateEnabled(enabled)
                }
        }
    }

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

    val homeMovies: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeMoviesRail(id, 14) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val homeSeries: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeSeriesRail(id, 14) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _movieDetail = MutableStateFlow<MediaItemUi?>(null)
    val movieDetail: StateFlow<MediaItemUi?> = _movieDetail.asStateFlow()

    private val _movieDetailMeta = MutableStateFlow<com.example.core.network.VodInfoResult?>(null)
    val movieDetailMeta: StateFlow<com.example.core.network.VodInfoResult?> = _movieDetailMeta.asStateFlow()

    private val _isLoadingMovieDetail = MutableStateFlow(false)
    val isLoadingMovieDetail: StateFlow<Boolean> = _isLoadingMovieDetail.asStateFlow()

    private val movieInfoCache = java.util.concurrent.ConcurrentHashMap<String, com.example.core.network.VodInfoResult>()
    private var movieInfoJob: kotlinx.coroutines.Job? = null

    /**
     * Central entry point for Home rails, posters and the hero banner: movies open the
     * cinematic detail sheet, series resolve their seasons/episodes, live plays immediately.
     */
    fun openFromHome(item: MediaItemUi) {
        when (item.mediaType) {
            MediaType.MOVIE -> openMovieDetail(item)
            MediaType.SERIES -> openFromCatalog(item, AppSection.SERIES)
            MediaType.LIVE -> openFromCatalog(item, AppSection.LIVE_TV)
        }
    }

    private fun openMovieDetail(item: MediaItemUi) {
        movieInfoJob?.cancel()
        _movieDetail.value = item
        val cached = movieInfoCache[item.id]
        _movieDetailMeta.value = cached
        if (cached != null) {
            _isLoadingMovieDetail.value = false
            return
        }
        _isLoadingMovieDetail.value = true
        movieInfoJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { container.subscriptionRepository.fetchMovieInfo(item, settings.value) }
                    .getOrNull()
            }
            if (_movieDetail.value?.id != item.id) return@launch
            _isLoadingMovieDetail.value = false
            val info = result?.first
            if (info != null && info.hasContent()) {
                movieInfoCache[item.id] = info
                _movieDetailMeta.value = info
            }
        }
    }

    private fun com.example.core.network.VodInfoResult.hasContent(): Boolean =
        plot.isNotBlank() || genre.isNotBlank() || cast.isNotBlank() || durationMs > 0L ||
            year != null || posterUrl.isNotBlank() || rating.isNotBlank()

    fun closeMovieDetail() {
        movieInfoJob?.cancel()
        _movieDetail.value = null
        _movieDetailMeta.value = null
        _isLoadingMovieDetail.value = false
    }

    fun playMovieFromDetail() {
        val item = _movieDetail.value ?: return
        val meta = _movieDetailMeta.value
        val enriched = item.copy(
            logoUrl = item.logoUrl.ifBlank { meta?.posterUrl.orEmpty() },
            year = item.year ?: meta?.year,
            durationMs = if (item.durationMs > 0L) item.durationMs else (meta?.durationMs ?: 0L)
        )
        closeMovieDetail()
        openPlayerFromCatalog(enriched, AppSection.MOVIES)
    }

    val smartRecommendations: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeSmartRecommendations(id, 18) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val historyItems: StateFlow<List<MediaItemUi>> = activeSubId
        .flatMapLatest { id -> container.mediaRepository.observeHistory(id, 20) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchResults: Flow<PagingData<MediaItemUi>> = combine(activeSubId, _searchFilters) { id, filters ->
        id to filters
    }.flatMapLatest { (id, filters) ->
        if (id == null) flowOf(PagingData.empty())
        else container.mediaRepository.pagedSearch(
            id,
            filters.query,
            filters.langFilter,
            filters.sectionFilter,
            filters.yearFilter
        )
    }.cachedIn(viewModelScope)

    private val _selectedCatalogBouquet = MutableStateFlow(CATALOG_BOUQUET_ALL)
    val selectedCatalogBouquet: StateFlow<String> = _selectedCatalogBouquet.asStateFlow()

    val catalogBouquetsState: StateFlow<SectionBouquetsState> = combine(activeSubId, _currentSection) { id, sec ->
        id to sec
    }.flatMapLatest { (id, sec) ->
        container.mediaRepository.observeBouquetsForSection(id, sec)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SectionBouquetsState())

    fun selectCatalogBouquet(key: String) {
        _selectedCatalogBouquet.value = key.ifBlank { CATALOG_BOUQUET_ALL }
    }

    val pagedSectionItems: Flow<PagingData<MediaItemUi>> = combine(
        activeSubId,
        _currentSection,
        _selectedCatalogBouquet
    ) { id, sec, bouquet ->
        Triple(id, sec, bouquet)
    }.flatMapLatest { (id, sec, bouquet) ->
        val favOnly = bouquet == CATALOG_BOUQUET_FAV
        val category = if (bouquet == CATALOG_BOUQUET_ALL || favOnly) "" else bouquet
        container.mediaRepository.pagedForSection(
            subscriptionId = id,
            section = sec,
            categoryFilter = category,
            favoritesOnly = favOnly
        )
    }.cachedIn(viewModelScope)

    fun navigateTo(section: AppSection) {
        if (section == AppSection.NISOU_KIDS && kidsStats.value.lastIndexedAtMs == 0L) {
            refreshKidsIndex(silent = true)
        }
        if (section == AppSection.FREE_TV && (freeTvPackCounts.value[_freeTvPack.value.sectionTag] ?: 0) == 0) {
            syncFreeTvPack(_freeTvPack.value, silent = true)
        }
        if (_currentSection.value == section) return
        _selectedCatalogBouquet.value = CATALOG_BOUQUET_ALL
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
        container.updateCoordinator.logStore.saveLastSection(section.route)
    }

    fun navigateBack(): Boolean {
        if (_isVaultDialogOpen.value) {
            closeVaultDialog()
            return true
        }
        if (_selectedKidsChannel.value != null && _activePlayerItem.value == null) {
            closeKidsChannel()
            return true
        }
        if (_activePlayerItem.value != null) {
            closePlayer()
            return true
        }
        val stack = _sectionBackStack.value
        if (stack.size > 1) {
            val nextStack = stack.dropLast(1)
            _sectionBackStack.value = nextStack
            _selectedCatalogBouquet.value = CATALOG_BOUQUET_ALL
            _currentSection.value = nextStack.last()
            return true
        }
        if (_currentSection.value != AppSection.HOME) {
            _selectedCatalogBouquet.value = CATALOG_BOUQUET_ALL
            _currentSection.value = AppSection.HOME
            _sectionBackStack.value = listOf(AppSection.HOME)
            return true
        }
        return false
    }

    fun openPlayer(item: MediaItemUi, queue: List<MediaItemUi> = emptyList()) {
        queueLoadJob?.cancel()
        _activePlayerItem.value = item
        applyPlayQueue(queue, item.id)
    }

    /**
     * Opens playback from a catalog section and asynchronously attaches the section queue so the
     * player can zap to the previous/next channel or title without blocking the UI thread.
     */
    fun openPlayerFromCatalog(item: MediaItemUi, section: AppSection) {
        openPlayer(item)
        queueLoadJob?.cancel()
        queueLoadJob = viewModelScope.launch {
            val sectionSnapshot = section
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    container.mediaRepository.queueForItem(item.subscriptionId, item, sectionSnapshot)
                }.getOrDefault(emptyList())
            }
            if (_activePlayerItem.value?.id == item.id && loaded.isNotEmpty()) {
                applyPlayQueue(loaded, item.id)
            }
        }
    }

    fun openFromCatalog(item: MediaItemUi, section: AppSection) {
        val isXtreamSeriesContainer =
            item.mediaType == MediaType.SERIES &&
                com.example.core.network.XtreamClient.extractSeriesIdFromUrl(item.streamUrl) != null
        if (isXtreamSeriesContainer) {
            openSeriesOrPlay(item)
        } else {
            openPlayerFromCatalog(item, section)
        }
    }

    fun navigatePlayQueue(delta: Int) {
        val queue = _playQueue.value
        val nextIndex = _playerQueueIndex.value + delta
        if (nextIndex !in queue.indices) return
        val nextItem = queue[nextIndex]
        _playerQueueIndex.value = nextIndex
        _activePlayerItem.value = nextItem

        // Seamlessly re-center the sliding window when zapping near the edges of large catalogs (8,000+)
        val nearStart = delta < 0 && nextIndex < 20
        val nearEnd = delta > 0 && nextIndex > queue.lastIndex - 20
        if ((nearStart || nearEnd) && queue.size >= 400) {
            val sectionSnapshot = _currentSection.value
            queueLoadJob?.cancel()
            queueLoadJob = viewModelScope.launch {
                val recentered = withContext(Dispatchers.IO) {
                    runCatching {
                        container.mediaRepository.queueForItem(nextItem.subscriptionId, nextItem, sectionSnapshot)
                    }.getOrDefault(emptyList())
                }
                if (_activePlayerItem.value?.id == nextItem.id && recentered.isNotEmpty()) {
                    applyPlayQueue(recentered, nextItem.id)
                }
            }
        }
    }

    private fun applyPlayQueue(queue: List<MediaItemUi>, currentId: String) {
        val deduped = queue.distinctBy { it.id }
        val idx = deduped.indexOfFirst { it.id == currentId }
        if (idx >= 0) {
            _playQueue.value = deduped
            _playerQueueIndex.value = idx
        } else {
            val current = _activePlayerItem.value
            if (current != null) {
                _playQueue.value = listOf(current)
                _playerQueueIndex.value = 0
            } else {
                _playQueue.value = emptyList()
                _playerQueueIndex.value = -1
            }
        }
    }

    fun closePlayer() {
        queueLoadJob?.cancel()
        _activePlayerItem.value = null
        _playQueue.value = emptyList()
        _playerQueueIndex.value = -1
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

    fun updateCatalogItem(item: MediaItemUi, title: String, streamUrl: String) {
        viewModelScope.launch {
            runCatching {
                container.mediaRepository.updateItem(item.subscriptionId, item.id, title, streamUrl)
            }.onSuccess {
                _statusBanner.value = "Channel updated."
            }.onFailure { error ->
                _statusBanner.value = error.message ?: "Could not update channel."
            }
        }
    }

    fun deleteCatalogItem(item: MediaItemUi) {
        viewModelScope.launch {
            runCatching {
                container.mediaRepository.deleteItem(item.subscriptionId, item.id)
            }.onSuccess {
                _statusBanner.value = "Channel deleted."
            }.onFailure { error ->
                _statusBanner.value = error.message ?: "Could not delete channel."
            }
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
                    val partialNote = when {
                        syncResult.error != null -> " (Partial sync: ${syncResult.error.code} — ${syncResult.error.title})"
                        !syncResult.completedAllPages -> " (Partial sync: provider stopped before completing all pages.)"
                        else -> ""
                    }
                    val completed = res.copy(
                        syncedLiveCount = syncResult.liveCount,
                        syncedMovieCount = syncResult.movieCount,
                        syncedSeriesCount = syncResult.seriesCount,
                        summaryMessage = "${res.summaryMessage} Loaded ${syncResult.liveCount} live, ${syncResult.movieCount} movies, ${syncResult.seriesCount} series.$partialNote"
                    )
                    _lastVerification.value = completed
                    _isVerifying.value = false
                    _statusBanner.value = completed.summaryMessage
                    refreshKidsIndex(silent = true)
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
                refreshKidsIndex(silent = true)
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
            container.privateVaultRepository.notifyLocalDeleted(id)
            _vaultState.value = _vaultState.value.copy(
                hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds()
            )
            refreshKidsIndex(silent = true)
            _statusBanner.value = "Subscription and isolated database removed."
        }
    }

    fun mergeAllSubscriptions() {
        if (_isMergingSubscriptions.value) return
        viewModelScope.launch {
            _isMergingSubscriptions.value = true
            try {
                val res = container.subscriptionRepository.mergeAllSubscriptionsIntoOne(makeActive = true)
                _statusBanner.value = if (res.sourceCount == 0) {
                    "No subscriptions available to merge."
                } else {
                    getApplication<Application>().getString(
                        com.example.R.string.sub_merge_done,
                        res.sourceCount,
                        res.liveCount,
                        res.movieCount,
                        res.seriesCount,
                        res.skippedDuplicates
                    )
                }
            } catch (t: Throwable) {
                _statusBanner.value = t.message ?: "Failed to merge subscriptions."
            } finally {
                _isMergingSubscriptions.value = false
            }
        }
    }

    // --- Free TV (iptv-org) actions ---
    fun selectFreeTvPack(pack: FreeTvPack) {
        _freeTvFavoritesOnly.value = false
        _freeTvPack.value = pack
        _freeTvError.value = null
        if ((freeTvPackCounts.value[pack.sectionTag] ?: 0) == 0) {
            syncFreeTvPack(pack, silent = true)
        }
    }

    fun toggleFreeTvFavoritesOnly() {
        _freeTvFavoritesOnly.value = !_freeTvFavoritesOnly.value
    }

    fun setFreeTvSearchQuery(query: String) {
        _freeTvSearchQuery.value = query
    }

    fun refreshCurrentFreeTvPack() {
        syncFreeTvPack(_freeTvPack.value, silent = false)
    }

    fun toggleFreeTvFavorite(item: MediaItemUi) {
        viewModelScope.launch {
            container.freeChannelsRepository.toggleFavorite(item)
        }
    }

    private fun syncFreeTvPack(pack: FreeTvPack, silent: Boolean) {
        freeTvSyncJob?.cancel()
        freeTvSyncJob = viewModelScope.launch {
            _isSyncingFreeTv.value = true
            _freeTvError.value = null
            try {
                val res = container.freeChannelsRepository.syncPack(pack, settings.value)
                if (res.error != null) {
                    val msg = "${res.error.title} ${res.error.suggestion}"
                    _freeTvError.value = msg
                    if (!silent) _statusBanner.value = msg
                } else if (!silent) {
                    _statusBanner.value = getApplication<Application>().getString(
                        com.example.R.string.free_tv_synced_ok,
                        res.importedCount
                    )
                }
            } finally {
                _isSyncingFreeTv.value = false
            }
        }
    }

    // --- NISOU KIDS actions ---
    fun setKidsCategory(category: KidsCategory) {
        _kidsCategory.value = category
    }

    fun setKidsFilterMode(mode: KidsFilterMode) {
        _kidsFilterMode.value = mode
    }

    fun setKidsSearchQuery(query: String) {
        _kidsSearchQuery.value = query
    }

    fun refreshKidsIndex(silent: Boolean = false) {
        if (kidsIndexJob?.isActive == true && silent) return
        kidsIndexJob?.cancel()
        kidsIndexJob = viewModelScope.launch {
            _isIndexingKids.value = true
            try {
                val stats = container.kidsRepository.refreshFullIndex()
                if (!silent) {
                    _statusBanner.value = "Indexed ${stats.totalPlayableChannels} kids channels (${stats.totalSources} sources)."
                }
            } catch (t: Throwable) {
                if (!silent) {
                    _statusBanner.value = t.message ?: "Could not refresh NISOU KIDS index."
                }
            } finally {
                _isIndexingKids.value = false
            }
        }
    }

    fun openKidsChannel(card: KidsChannelCardUi) {
        kidsEpgJob?.cancel()
        _selectedKidsChannel.value = card
        _selectedKidsSources.value = emptyList()
        _selectedKidsEpg.value = null
        _isLoadingKidsEpg.value = false
        viewModelScope.launch {
            val sources = container.kidsRepository.getSourcesForChannel(card.canonicalKey)
            if (_selectedKidsChannel.value?.canonicalKey != card.canonicalKey) return@launch
            _selectedKidsSources.value = sources
            val epgCandidate = sources.firstOrNull {
                it.mediaType == MediaType.LIVE &&
                    it.protocolType.equals(ProtocolType.XTREAM.name, ignoreCase = true)
            }
            if (epgCandidate != null) {
                _isLoadingKidsEpg.value = true
                kidsEpgJob = viewModelScope.launch {
                    val info = runCatching {
                        container.kidsRepository.fetchAndCacheEpg(epgCandidate, settings.value)
                    }.getOrNull()
                    if (_selectedKidsChannel.value?.canonicalKey == card.canonicalKey) {
                        _selectedKidsEpg.value = info
                        _isLoadingKidsEpg.value = false
                    }
                }
            }
        }
    }

    fun closeKidsChannel() {
        kidsEpgJob?.cancel()
        _selectedKidsChannel.value = null
        _selectedKidsSources.value = emptyList()
        _selectedKidsEpg.value = null
        _isLoadingKidsEpg.value = false
    }

    fun playKidsSource(source: KidsChannelSourceUi) {
        val queue = _selectedKidsSources.value.map { it.toMediaItemUi() }
        closeKidsChannel()
        openPlayer(source.toMediaItemUi(), queue)
    }

    fun toggleKidsFavorite(card: KidsChannelCardUi) {
        viewModelScope.launch {
            container.kidsRepository.toggleFavorite(card.canonicalKey, card.isFavorite)
            val selected = _selectedKidsChannel.value
            if (selected?.canonicalKey == card.canonicalKey) {
                _selectedKidsChannel.value = selected.copy(isFavorite = !card.isFavorite)
            }
        }
    }

    // --- Private Cloud Vault actions ---
    fun openVaultDialog() {
        val session = container.privateVaultRepository.currentSession()
        _vaultState.value = _vaultState.value.copy(
            session = session,
            isUnlocked = session.isAuthenticated,
            hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds(),
            errorMessage = null,
            statusMessage = null
        )
        _isVaultDialogOpen.value = true
        if (session.isAuthenticated) {
            syncPrivateVault(silent = true)
        }
    }

    fun closeVaultDialog() {
        _isVaultDialogOpen.value = false
    }

    fun loginAndSyncPrivateVault(serverUrl: String, username: String, password: String) {
        viewModelScope.launch {
            _vaultState.value = _vaultState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            when (val res = container.privateVaultRepository.loginAndSync(serverUrl, username, password, settings.value)) {
                is VaultApiResult.Failure -> {
                    _vaultState.value = _vaultState.value.copy(
                        isBusy = false,
                        isUnlocked = if (res.isAuthExpired) false else _vaultState.value.isUnlocked,
                        errorMessage = res.message
                    )
                }
                is VaultApiResult.Success -> {
                    val (session, items) = res.data
                    _vaultState.value = _vaultState.value.copy(
                        session = session,
                        isUnlocked = true,
                        isBusy = false,
                        remoteItems = items,
                        hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds(),
                        statusMessage = "Synced ${items.count { it.isEnabled }} subscription(s).",
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun syncPrivateVault(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) {
                _vaultState.value = _vaultState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            }
            when (val res = container.privateVaultRepository.syncFromServer(settings.value)) {
                is VaultApiResult.Failure -> {
                    if (!silent || res.isAuthExpired) {
                        _vaultState.value = _vaultState.value.copy(
                            isBusy = false,
                            isUnlocked = if (res.isAuthExpired) false else _vaultState.value.isUnlocked,
                            errorMessage = if (silent) null else res.message
                        )
                    }
                }
                is VaultApiResult.Success -> {
                    val items = res.data
                    _vaultState.value = _vaultState.value.copy(
                        session = container.privateVaultRepository.currentSession(),
                        isUnlocked = true,
                        isBusy = false,
                        remoteItems = items,
                        hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds(),
                        statusMessage = if (silent) null else "Synced ${items.count { it.isEnabled }} subscription(s).",
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun saveVaultSubscription(item: VaultSubscriptionItem, isUpdate: Boolean) {
        viewModelScope.launch {
            _vaultState.value = _vaultState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            when (val res = container.privateVaultRepository.saveRemoteSubscription(item, isUpdate, settings.value)) {
                is VaultApiResult.Failure -> {
                    _vaultState.value = _vaultState.value.copy(
                        isBusy = false,
                        isUnlocked = if (res.isAuthExpired) false else _vaultState.value.isUnlocked,
                        errorMessage = res.message
                    )
                }
                is VaultApiResult.Success -> {
                    val items = res.data
                    _vaultState.value = _vaultState.value.copy(
                        session = container.privateVaultRepository.currentSession(),
                        isBusy = false,
                        remoteItems = items,
                        hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds(),
                        statusMessage = "Vault updated and synced.",
                        errorMessage = null
                    )
                }
            }
        }
    }

    fun deleteVaultSubscription(remoteId: String) {
        viewModelScope.launch {
            _vaultState.value = _vaultState.value.copy(isBusy = true, errorMessage = null, statusMessage = null)
            when (val res = container.privateVaultRepository.deleteRemoteSubscription(remoteId, true, settings.value)) {
                is VaultApiResult.Failure -> {
                    _vaultState.value = _vaultState.value.copy(
                        isBusy = false,
                        isUnlocked = if (res.isAuthExpired) false else _vaultState.value.isUnlocked,
                        errorMessage = res.message
                    )
                }
                is VaultApiResult.Success -> {
                    val items = res.data
                    _vaultState.value = _vaultState.value.copy(
                        session = container.privateVaultRepository.currentSession(),
                        isBusy = false,
                        remoteItems = items,
                        hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds(),
                        statusMessage = "Vault subscription deleted.",
                        errorMessage = null
                    )
                    refreshKidsIndex(silent = true)
                }
            }
        }
    }

    fun setVaultAutoSync(enabled: Boolean) {
        container.privateVaultRepository.setAutoSyncOnLaunch(enabled)
        _vaultState.value = _vaultState.value.copy(
            session = container.privateVaultRepository.currentSession()
        )
    }

    fun setVaultShowInMainList(visible: Boolean) {
        container.privateVaultRepository.setShowInMainList(visible)
        _vaultState.value = _vaultState.value.copy(
            session = container.privateVaultRepository.currentSession(),
            hiddenLocalSubIds = container.privateVaultRepository.hiddenLocalSubscriptionIds()
        )
    }

    fun lockPrivateVault() {
        container.privateVaultRepository.lockAndSignOut()
        _vaultState.value = _vaultState.value.copy(
            session = container.privateVaultRepository.currentSession(),
            isUnlocked = false,
            remoteItems = emptyList(),
            statusMessage = null,
            errorMessage = null
        )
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

    fun savePlaybackCompat(
        streamFormat: StreamFormatPreference,
        userAgentPreset: PlayerUserAgentPreset
    ) = viewModelScope.launch {
        container.settingsStore.updatePlaybackCompat(streamFormat, userAgentPreset)
    }

    suspend fun diagnosePlaybackAccount(item: MediaItemUi) =
        container.subscriptionRepository.diagnosePlaybackAccount(item, settings.value)

    suspend fun resolvePlayableItem(item: MediaItemUi): MediaItemUi =
        container.subscriptionRepository.resolvePlayableItem(item, settings.value)

    fun clearCache() = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            val cacheDir = getApplication<Application>().cacheDir
            val imgCache = File(cacheDir, "nisou4k_img_cache")
            if (imgCache.exists()) imgCache.deleteRecursively()
        }
        _statusBanner.value = "Image & temporary caches cleared."
    }

    fun setAutoUpdateEnabled(enabled: Boolean) = viewModelScope.launch {
        container.settingsStore.updateAutoUpdateEnabled(enabled)
        container.updateCoordinator.setAutoUpdateEnabled(enabled)
    }

    fun checkForUpdates() = viewModelScope.launch {
        container.updateCoordinator.checkAndDownloadIfAvailable(
            manual = true,
            reason = "manual",
            autoStartDownload = false
        )
    }

    fun startPendingUpdateDownload() = viewModelScope.launch {
        container.updateCoordinator.startPendingUpdateDownload()
    }

    fun retryUpdateDownload() = viewModelScope.launch {
        container.updateCoordinator.retryPendingDownload()
    }

    fun installReadyUpdate() {
        container.updateCoordinator.installReadyUpdate(_currentSection.value.route)
    }

    fun dismissUpdateDialog() {
        container.updateCoordinator.dismissUpdateDialog()
    }

    fun dismissUpdateBanner() {
        container.updateCoordinator.dismissBanner()
    }

    fun refreshInstallPermissionState() {
        container.updateCoordinator.refreshInstallPermissionState()
    }

    fun syncRemoteConfig() = viewModelScope.launch {
        container.updateCoordinator.syncRemoteConfig(manual = true)
        _statusBanner.value = "Remote config check finished."
    }

    fun clearUpdateLogs() {
        container.updateCoordinator.clearUpdateLogs()
    }

    // --- XMLTV EPG Schedules, Sources & Reminders ---

    fun loadPreviewEpg(item: MediaItemUi?) {
        previewEpgJob?.cancel()
        if (item == null || item.mediaType != MediaType.LIVE) {
            _previewEpgSchedule.value = null
            return
        }
        previewEpgJob = viewModelScope.launch {
            val schedule = runCatching {
                container.epgRepository.getScheduleForChannel(item, limit = 10)
            }.getOrNull()
            if (_previewEpgSchedule.value?.channelTitle != item.title || schedule != null) {
                _previewEpgSchedule.value = schedule
            }
        }
    }

    fun openEpgGuide(channel: MediaItemUi?) {
        dialogEpgJob?.cancel()
        val currentLead = _epgDialogState.value.selectedLeadMinutes
        _epgDialogState.value = EpgDialogState(
            isOpen = true,
            targetChannel = channel,
            schedule = ChannelEpgSchedule(channel?.title.orEmpty()),
            isLoadingSchedule = channel != null,
            selectedLeadMinutes = currentLead
        )
        if (channel == null) return
        dialogEpgJob = viewModelScope.launch {
            val schedule = runCatching {
                container.epgRepository.getScheduleForChannel(channel)
            }.getOrDefault(ChannelEpgSchedule(channel.title))
            _epgDialogState.value = _epgDialogState.value.copy(
                schedule = schedule,
                isLoadingSchedule = false
            )
        }
    }

    fun closeEpgGuide() {
        dialogEpgJob?.cancel()
        _epgDialogState.value = _epgDialogState.value.copy(isOpen = false, isLoadingSchedule = false)
    }

    fun setEpgLeadMinutes(minutes: Int) {
        _epgDialogState.value = _epgDialogState.value.copy(selectedLeadMinutes = minutes.coerceIn(0, 60))
    }

    fun toggleEpgReminder(
        channel: MediaItemUi,
        programme: EpgProgrammeUi,
        notificationsGranted: Boolean
    ) {
        viewModelScope.launch {
            val lead = _epgDialogState.value.selectedLeadMinutes
            when (
                val result = runCatching {
                    container.epgRepository.toggleReminder(channel, programme, lead)
                }.getOrNull()
            ) {
                is EpgReminderActionResult.Scheduled -> {
                    _statusBanner.value = if (notificationsGranted) {
                        getApplication<Application>().getString(
                            com.example.R.string.epg_reminder_set,
                            programme.title
                        )
                    } else {
                        getApplication<Application>().getString(
                            com.example.R.string.epg_notification_denied
                        )
                    }
                }
                EpgReminderActionResult.Cancelled -> {
                    _statusBanner.value = getApplication<Application>().getString(
                        com.example.R.string.epg_reminder_cancelled
                    )
                }
                EpgReminderActionResult.AlreadyStarted -> {
                    _statusBanner.value = getApplication<Application>().getString(
                        com.example.R.string.epg_reminder_started
                    )
                }
                null -> Unit
            }
        }
    }

    fun cancelEpgReminder(reminderId: Long) {
        viewModelScope.launch {
            runCatching { container.epgRepository.cancelReminder(reminderId) }
            _statusBanner.value = getApplication<Application>().getString(
                com.example.R.string.epg_reminder_cancelled
            )
        }
    }

    fun openReminderChannel(reminder: EpgReminderUi) {
        closeEpgGuide()
        viewModelScope.launch {
            val existing = withContext(Dispatchers.IO) {
                runCatching {
                    container.dbManager.databaseFor(reminder.subscriptionId)
                        .mediaItemDao()
                        .getById(reminder.mediaItemId)
                        ?.toUi(reminder.subscriptionId)
                }.getOrNull()
            }
            val item = existing ?: MediaItemUi(
                id = reminder.mediaItemId,
                subscriptionId = reminder.subscriptionId,
                title = reminder.channelTitle,
                streamUrl = reminder.streamUrl,
                logoUrl = reminder.logoUrl,
                category = reminder.category,
                sectionTag = reminder.sectionTag,
                languageTag = reminder.languageTag,
                mediaType = MediaType.LIVE
            )
            openFromCatalog(item, AppSection.LIVE_TV)
        }
    }

    fun addAndSyncEpgSource(label: String, rawUrl: String) {
        viewModelScope.launch {
            val added = container.epgRepository.addCustomSource(label, rawUrl)
            added.onFailure { err ->
                _statusBanner.value = err.message ?: "Invalid XMLTV URL."
            }.onSuccess { sourceId ->
                syncEpgSource(sourceId)
            }
        }
    }

    fun syncEpgSource(sourceId: Long) {
        viewModelScope.launch {
            _epgDialogState.value = _epgDialogState.value.copy(isSyncingSourceId = sourceId)
            val result = container.epgRepository.syncSource(sourceId, settings.value)
            _epgDialogState.value = _epgDialogState.value.copy(isSyncingSourceId = null)
            _statusBanner.value = if (result.error == null) {
                getApplication<Application>().getString(
                    com.example.R.string.epg_source_counts,
                    result.channelCount,
                    result.programCount
                )
            } else {
                result.error
            }
            val target = _epgDialogState.value.targetChannel
            if (target != null && _epgDialogState.value.isOpen) {
                val refreshed = runCatching { container.epgRepository.getScheduleForChannel(target) }
                    .getOrDefault(ChannelEpgSchedule(target.title))
                _epgDialogState.value = _epgDialogState.value.copy(schedule = refreshed)
            }
            if (target != null) loadPreviewEpg(target)
        }
    }

    fun syncActiveXtreamEpg() {
        val active = activeSubscription.value
        if (active == null) {
            _statusBanner.value = getApplication<Application>().getString(com.example.R.string.epg_no_schedule_desc)
            return
        }
        viewModelScope.launch {
            val sourceId = container.epgRepository.ensureAutoXtreamSource(active)
            if (sourceId == null) {
                _statusBanner.value = getApplication<Application>().getString(
                    com.example.R.string.epg_no_schedule_desc
                )
            } else {
                syncEpgSource(sourceId)
            }
        }
    }

    fun deleteEpgSource(sourceId: Long) {
        viewModelScope.launch {
            runCatching { container.epgRepository.deleteSource(sourceId) }
            val target = _epgDialogState.value.targetChannel
            if (target != null) {
                val refreshed = runCatching { container.epgRepository.getScheduleForChannel(target) }
                    .getOrDefault(ChannelEpgSchedule(target.title))
                _epgDialogState.value = _epgDialogState.value.copy(schedule = refreshed)
                loadPreviewEpg(target)
            }
        }
    }

    fun openChannelFromNotification(subId: Long, itemId: String) {
        if (subId <= 0L || itemId.isBlank()) return
        viewModelScope.launch {
            val item = withContext(Dispatchers.IO) {
                runCatching {
                    container.dbManager.databaseFor(subId)
                        .mediaItemDao()
                        .getById(itemId)
                        ?.toUi(subId)
                }.getOrNull()
            }
            if (item != null) {
                openFromCatalog(item, AppSection.LIVE_TV)
            }
        }
    }
}
