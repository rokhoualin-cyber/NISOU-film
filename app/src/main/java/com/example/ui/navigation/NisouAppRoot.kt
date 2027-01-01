package com.example.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import com.example.R
import com.example.core.model.AppSection
import com.example.player.PlayerScreen
import com.example.ui.components.EpgScheduleDialog
import com.example.ui.components.ExitConfirmDialog
import com.example.ui.components.KidsChannelDetailDialog
import com.example.ui.components.MovieDetailDialog
import com.example.ui.components.NisouBrandWordmark
import com.example.ui.components.PrivateVaultDialog
import com.example.ui.components.RoyalAmbientBackdrop
import com.example.ui.components.SeriesDetailDialog
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.components.UpdateStatusBanner
import com.example.ui.screens.CatalogScreen
import com.example.ui.screens.FreeTvScreen
import com.example.ui.screens.HelpSupportScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.NisouKidsScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SmartHubScreen
import com.example.ui.screens.SubscriptionsScreen
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun NisouAppRoot(
    viewModel: MainViewModel,
    onRequestPip: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHost = remember { SnackbarHostState() }
    // Hoisted so returning to Home keeps the user's exact browsing position.
    val homeListState = rememberLazyListState()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pendingTvPairingJson by viewModel.pendingTvPairingJson.collectAsStateWithLifecycle()
    val subscriptions by viewModel.visibleSubscriptions.collectAsStateWithLifecycle()
    val vaultState by viewModel.vaultState.collectAsStateWithLifecycle()
    val isVaultDialogOpen by viewModel.isVaultDialogOpen.collectAsStateWithLifecycle()
    val kidsStats by viewModel.kidsStats.collectAsStateWithLifecycle()
    val kidsCategoryCounts by viewModel.kidsCategoryCounts.collectAsStateWithLifecycle()
    val kidsCategory by viewModel.kidsCategory.collectAsStateWithLifecycle()
    val kidsFilterMode by viewModel.kidsFilterMode.collectAsStateWithLifecycle()
    val kidsSearchQuery by viewModel.kidsSearchQuery.collectAsStateWithLifecycle()
    val isIndexingKids by viewModel.isIndexingKids.collectAsStateWithLifecycle()
    val kidsPagedChannels = viewModel.kidsPagedChannels.collectAsLazyPagingItems()
    val selectedKidsChannel by viewModel.selectedKidsChannel.collectAsStateWithLifecycle()
    val selectedKidsSources by viewModel.selectedKidsSources.collectAsStateWithLifecycle()
    val selectedKidsEpg by viewModel.selectedKidsEpg.collectAsStateWithLifecycle()
    val isLoadingKidsEpg by viewModel.isLoadingKidsEpg.collectAsStateWithLifecycle()
    val activeSub by viewModel.activeSubscription.collectAsStateWithLifecycle()
    val currentSection by viewModel.currentSection.collectAsStateWithLifecycle()
    val activePlayerItem by viewModel.activePlayerItem.collectAsStateWithLifecycle()
    val playQueue by viewModel.playQueue.collectAsStateWithLifecycle()
    val playerQueueIndex by viewModel.playerQueueIndex.collectAsStateWithLifecycle()
    val selectedSeries by viewModel.selectedSeries.collectAsStateWithLifecycle()
    val seriesInfo by viewModel.seriesInfo.collectAsStateWithLifecycle()
    val isLoadingSeries by viewModel.isLoadingSeries.collectAsStateWithLifecycle()
    val seriesError by viewModel.seriesError.collectAsStateWithLifecycle()
    val searchFilters by viewModel.searchFilters.collectAsStateWithLifecycle()
    val searchResults = viewModel.searchResults.collectAsLazyPagingItems()
    val continueWatching by viewModel.homeContinueWatching.collectAsStateWithLifecycle()
    val favorites by viewModel.homeFavorites.collectAsStateWithLifecycle()
    val livePreview by viewModel.homeLivePreview.collectAsStateWithLifecycle()
    val homeMovies by viewModel.homeMovies.collectAsStateWithLifecycle()
    val homeSeries by viewModel.homeSeries.collectAsStateWithLifecycle()
    val movieDetail by viewModel.movieDetail.collectAsStateWithLifecycle()
    val movieDetailMeta by viewModel.movieDetailMeta.collectAsStateWithLifecycle()
    val isLoadingMovieDetail by viewModel.isLoadingMovieDetail.collectAsStateWithLifecycle()
    val recommendations by viewModel.smartRecommendations.collectAsStateWithLifecycle()
    val history by viewModel.historyItems.collectAsStateWithLifecycle()
    val isVerifying by viewModel.isVerifying.collectAsStateWithLifecycle()
    val isMergingSubscriptions by viewModel.isMergingSubscriptions.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val lastVerification by viewModel.lastVerification.collectAsStateWithLifecycle()
    val dnsDiagnosticsBySub by viewModel.dnsDiagnosticsBySub.collectAsStateWithLifecycle()
    val testingDnsSubId by viewModel.testingDnsSubId.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val catalogBouquetsState by viewModel.catalogBouquetsState.collectAsStateWithLifecycle()
    val selectedCatalogBouquet by viewModel.selectedCatalogBouquet.collectAsStateWithLifecycle()
    val epgSources by viewModel.epgSources.collectAsStateWithLifecycle()
    val epgReminders by viewModel.epgReminders.collectAsStateWithLifecycle()
    val epgDialogState by viewModel.epgDialogState.collectAsStateWithLifecycle()
    val previewEpgSchedule by viewModel.previewEpgSchedule.collectAsStateWithLifecycle()
    val freeTvPack by viewModel.freeTvPack.collectAsStateWithLifecycle()
    val freeTvFavoritesOnly by viewModel.freeTvFavoritesOnly.collectAsStateWithLifecycle()
    val freeTvSearchQuery by viewModel.freeTvSearchQuery.collectAsStateWithLifecycle()
    val isSyncingFreeTv by viewModel.isSyncingFreeTv.collectAsStateWithLifecycle()
    val freeTvError by viewModel.freeTvError.collectAsStateWithLifecycle()
    val freeTvTotalCount by viewModel.freeTvTotalCount.collectAsStateWithLifecycle()
    val freeTvPackCounts by viewModel.freeTvPackCounts.collectAsStateWithLifecycle()
    val freeTvPagedChannels = viewModel.freeTvPagedChannels.collectAsLazyPagingItems()
    val pagedItems = viewModel.pagedSectionItems.collectAsLazyPagingItems()

    var lastVoiceFeedback by remember { mutableStateOf<String?>(null) }
    var railRestoreFocusSignal by remember { mutableIntStateOf(0) }
    var showExitConfirmDialog by remember { mutableStateOf(false) }
    val appLayoutDirection = LocalLayoutDirection.current

    val voiceRecognizerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val spoken = matches?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            lastVoiceFeedback = viewModel.handleVoiceCommand(spoken)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchSpeech(context, settings.language.code, voiceRecognizerLauncher::launch) { msg ->
                lastVoiceFeedback = msg
            }
        } else {
            lastVoiceFeedback = context.getString(R.string.voice_permission_needed)
        }
    }

    fun triggerVoice() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchSpeech(context, settings.language.code, voiceRecognizerLauncher::launch) { msg ->
                lastVoiceFeedback = msg
            }
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHost.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    BackHandler(enabled = true) {
        if (showExitConfirmDialog) {
            showExitConfirmDialog = false
            return@BackHandler
        }
        if (epgDialogState.isOpen) {
            viewModel.closeEpgGuide()
            return@BackHandler
        }
        if (isVaultDialogOpen) {
            viewModel.closeVaultDialog()
            return@BackHandler
        }
        if (movieDetail != null && activePlayerItem == null) {
            viewModel.closeMovieDetail()
            return@BackHandler
        }
        if (selectedKidsChannel != null && activePlayerItem == null) {
            viewModel.closeKidsChannel()
            return@BackHandler
        }
        if (selectedSeries != null && activePlayerItem == null) {
            viewModel.closeSeriesDetail()
            return@BackHandler
        }
        if (activePlayerItem != null || currentSection != AppSection.HOME) {
            val returningFromPlayer = activePlayerItem != null
            viewModel.navigateBack()
            if (!returningFromPlayer) {
                railRestoreFocusSignal++
            }
            return@BackHandler
        }
        showExitConfirmDialog = true
    }

    // Fullscreen Video Player takes over cleanly when active
    activePlayerItem?.let { item ->
        val queueHasPrevious = playerQueueIndex > 0 && playQueue.size > 1
        val queueHasNext = playerQueueIndex in 0 until playQueue.lastIndex
        val queueLabel = if (playQueue.size > 1 && playerQueueIndex in playQueue.indices) {
            "${playerQueueIndex + 1} / ${playQueue.size}"
        } else null
        PlayerScreen(
            item = item,
            settings = settings,
            onClose = { viewModel.closePlayer() },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onPersistProgress = { playedItem, pos, dur ->
                viewModel.recordPlaybackProgress(playedItem, pos, dur)
            },
            onRequestPip = onRequestPip,
            onDiagnoseAccount = { viewModel.diagnosePlaybackAccount(it) },
            onResolveStreamUrl = { viewModel.resolvePlayableItem(it) },
            hasPrevious = queueHasPrevious,
            hasNext = queueHasNext,
            onPrevious = { viewModel.navigatePlayQueue(-1) },
            onNext = { viewModel.navigatePlayQueue(1) },
            queuePositionLabel = queueLabel
        )
        return
    }

    val screenContent: @Composable () -> Unit = {
        Crossfade(
            targetState = currentSection,
            animationSpec = tween(260),
            label = "nisou_section_transition"
        ) { sec ->
            when (sec) {
                AppSection.HOME -> HomeScreen(
                    activeSubscription = activeSub,
                    continueWatching = continueWatching,
                    favorites = favorites,
                    livePreview = livePreview,
                    movies = homeMovies,
                    series = homeSeries,
                    recommendations = recommendations,
                    isSyncing = isSyncing,
                    onNavigate = viewModel::navigateTo,
                    onPlay = viewModel::openFromHome,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onSyncLive = { viewModel.syncSectionOnDemand(AppSection.LIVE_TV) },
                    listState = homeListState
                )
                AppSection.SEARCH -> SearchScreen(
                    filters = searchFilters,
                    results = searchResults,
                    hasActiveSubscription = activeSub != null,
                    onUpdateFilters = viewModel::updateSearchFilters,
                    onRequestVoice = ::triggerVoice,
                    onGoToSubscriptions = { viewModel.navigateTo(AppSection.SUBSCRIPTIONS) },
                    onPlay = viewModel::openFromHome,
                    onToggleFavorite = viewModel::toggleFavorite
                )
                AppSection.SUBSCRIPTIONS -> SubscriptionsScreen(
                    subscriptions = subscriptions,
                    initialTvPairingJson = pendingTvPairingJson,
                    onPairingLinkConsumed = viewModel::consumePairingLink,
                    isVerifying = isVerifying,
                    lastVerification = lastVerification,
                    dnsDiagnosticsBySub = dnsDiagnosticsBySub,
                    testingDnsSubId = testingDnsSubId,
                    onSaveAndVerify = { id, name, type, url, user, pass, mac, makeActive ->
                        viewModel.saveAndVerifySubscription(id, name, type, url, user, pass, mac, makeActive, true)
                    },
                    onVerify = viewModel::verifySubscription,
                    onTestDns = viewModel::testDnsForSubscription,
                    onActivate = viewModel::activateSubscription,
                    onDelete = viewModel::deleteSubscription,
                    isMerging = isMergingSubscriptions,
                    onMergeAll = viewModel::mergeAllSubscriptions
                )
                AppSection.FREE_TV -> FreeTvScreen(
                    selectedPack = freeTvPack,
                    favoritesOnly = freeTvFavoritesOnly,
                    searchQuery = freeTvSearchQuery,
                    isSyncing = isSyncingFreeTv,
                    errorMessage = freeTvError,
                    totalCount = freeTvTotalCount,
                    packCounts = freeTvPackCounts,
                    pagedChannels = freeTvPagedChannels,
                    onSelectPack = viewModel::selectFreeTvPack,
                    onToggleFavoritesOnly = viewModel::toggleFreeTvFavoritesOnly,
                    onSearchQueryChange = viewModel::setFreeTvSearchQuery,
                    onRefreshPack = viewModel::refreshCurrentFreeTvPack,
                    onPlay = { item -> viewModel.openPlayerFromCatalog(item, AppSection.FREE_TV) },
                    onToggleFavorite = viewModel::toggleFreeTvFavorite,
                    onOpenEpgGuide = viewModel::openEpgGuide
                )
                AppSection.SMART_HUB -> SmartHubScreen(
                    recommendations = recommendations,
                    continueWatching = continueWatching,
                    history = history,
                    hasActiveSubscription = activeSub != null,
                    lastVoiceFeedback = lastVoiceFeedback,
                    onVoiceCommandSubmit = { cmd -> lastVoiceFeedback = viewModel.handleVoiceCommand(cmd) },
                    onRequestMicVoice = ::triggerVoice,
                    onNavigate = viewModel::navigateTo,
                    onPlay = viewModel::openFromHome,
                    onToggleFavorite = viewModel::toggleFavorite
                )
                AppSection.NISOU_KIDS -> NisouKidsScreen(
                    stats = kidsStats,
                    categories = kidsCategoryCounts,
                    selectedCategory = kidsCategory,
                    filterMode = kidsFilterMode,
                    searchQuery = kidsSearchQuery,
                    isIndexing = isIndexingKids,
                    pagedChannels = kidsPagedChannels,
                    onSelectCategory = viewModel::setKidsCategory,
                    onSelectFilterMode = viewModel::setKidsFilterMode,
                    onSearchQueryChange = viewModel::setKidsSearchQuery,
                    onRefresh = { viewModel.refreshKidsIndex(silent = false) },
                    onChannelClick = viewModel::openKidsChannel,
                    onToggleFavorite = viewModel::toggleKidsFavorite,
                    onManageSubscriptions = { viewModel.navigateTo(AppSection.SUBSCRIPTIONS) }
                )
                AppSection.SETTINGS -> SettingsScreen(
                    settings = settings,
                    updateState = updateState,
                    onLanguageChange = viewModel::setLanguage,
                    onBackdropChange = viewModel::setBackdrop,
                    onQualityChange = viewModel::setQuality,
                    onSaveNetwork = viewModel::saveNetworkSettings,
                    onSavePlayer = viewModel::savePlayerSettings,
                    onSavePlaybackCompat = viewModel::savePlaybackCompat,
                    onOpenSubscriptions = { viewModel.navigateTo(AppSection.SUBSCRIPTIONS) },
                    onOpenFavorites = { viewModel.navigateTo(AppSection.FAVORITES) },
                    onClearCache = viewModel::clearCache,
                    onCheckUpdates = viewModel::checkForUpdates,
                    onToggleAutoUpdate = viewModel::setAutoUpdateEnabled,
                    onInstallUpdate = viewModel::installReadyUpdate,
                    onRetryUpdate = viewModel::retryUpdateDownload,
                    onSyncRemoteConfig = viewModel::syncRemoteConfig,
                    onClearUpdateLogs = viewModel::clearUpdateLogs,
                    onOpenPrivateVault = viewModel::openVaultDialog
                )
                AppSection.HELP -> HelpSupportScreen()
                else -> CatalogScreen(
                    section = sec,
                    activeSubscription = activeSub,
                    pagedItems = pagedItems,
                    bouquetsState = catalogBouquetsState,
                    selectedBouquetKey = selectedCatalogBouquet,
                    onSelectBouquet = viewModel::selectCatalogBouquet,
                    isSyncing = isSyncing,
                    onRefreshSection = { viewModel.syncSectionOnDemand(sec) },
                    onGoToSubscriptions = { viewModel.navigateTo(AppSection.SUBSCRIPTIONS) },
                    onPlay = { item -> viewModel.openFromCatalog(item, sec) },
                    onToggleFavorite = viewModel::toggleFavorite,
                    onEditItem = viewModel::updateCatalogItem,
                    onDeleteItem = viewModel::deleteCatalogItem,
                    previewEpgSchedule = previewEpgSchedule,
                    onSelectedItemChanged = viewModel::loadPreviewEpg,
                    onOpenEpgGuide = viewModel::openEpgGuide
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Dynamic full-bleed 2027 cinematic wallpaper backdrop reacting to section & selected theme
        RoyalAmbientBackdrop(
            currentSection = currentSection,
            backdropStyle = settings.backdropStyle
        )

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWideOrTv = maxWidth >= 600.dp

            if (isWideOrTv) {
                // Physical RIGHT-SIDE Golden Orbit Navigation Rail for Android TV & Tablets
                // Screen content keeps full app RTL/LTR direction while rail stays anchored on physical right.
                Scaffold(
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHost) }
                ) { innerPadding ->
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(end = 98.dp)
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides appLayoutDirection) {
                                    screenContent()
                                }
                            }
                            GoldenOrbitRightRail(
                                currentSection = currentSection,
                                contentLayoutDirection = appLayoutDirection,
                                onSelect = viewModel::navigateTo,
                                restoreFocusSignal = railRestoreFocusSignal,
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            } else {
                // Modern Phone Shell: Sleek Royal Glass Drawer (all 21 sections) + Floating Pill Bottom Nav
                val drawerState = rememberDrawerState(DrawerValue.Closed)
                val bottomItems = listOf(
                    AppSection.HOME,
                    AppSection.LIVE_TV,
                    AppSection.MOVIES,
                    AppSection.SMART_HUB,
                    AppSection.SUBSCRIPTIONS
                )
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerContainerColor = Color.Transparent,
                            modifier = Modifier
                                .width(296.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            RoyalMidnight.copy(alpha = 0.88f),
                                            RoyalDeep.copy(alpha = 0.86f),
                                            EmeraldAbyss.copy(alpha = 0.88f)
                                        )
                                    )
                                )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.safeDrawing)
                                    .padding(horizontal = 14.dp, vertical = 14.dp)
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                                    NisouBrandWordmark()
                                }
                                HorizontalDivider(color = SilverHairline, modifier = Modifier.padding(vertical = 8.dp))
                                GoldenOrbitDrawerList(
                                    currentSection = currentSection,
                                    onSelect = { sec ->
                                        viewModel.navigateTo(sec)
                                        scope.launch { drawerState.close() }
                                    }
                                )
                            }
                        }
                    }
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Scaffold(
                            containerColor = Color.Transparent,
                            contentWindowInsets = WindowInsets.safeDrawing,
                            snackbarHost = { SnackbarHost(snackbarHost) },
                            topBar = {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .statusBarsPadding()
                                        .padding(horizontal = 14.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    IconButton(
                                        onClick = { scope.launch { drawerState.open() } },
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(RoyalSurface.copy(alpha = 0.72f))
                                            .border(1.dp, SilverHairline, CircleShape)
                                            .testTag("open_sections_drawer_button")
                                    ) {
                                        Icon(Icons.Rounded.Menu, contentDescription = "Sections menu", tint = GoldPrimary)
                                    }
                                    NisouBrandWordmark(compact = true)
                                    Spacer(Modifier.size(48.dp))
                                }
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                screenContent()
                            }
                        }

                        // Floating Royal Glass Pill Bottom Navigation Bar
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .fillMaxWidth()
                                .height(66.dp)
                                .shadow(20.dp, RoundedCornerShape(999.dp), ambientColor = RoyalMidnight, spotColor = EmeraldGlow)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            RoyalMidnight.copy(alpha = 0.78f),
                                            RoyalDeep.copy(alpha = 0.76f),
                                            EmeraldDeep.copy(alpha = 0.76f)
                                        )
                                    )
                                )
                                .border(1.dp, SilverHairline, RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            bottomItems.forEach { sec ->
                                val selected = currentSection == sec
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (selected) GoldPrimary else Color.Transparent)
                                        .clickable { viewModel.navigateTo(sec) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("nav_bottom_${sec.route}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = sec.icon,
                                            contentDescription = stringResource(sec.titleRes),
                                            tint = if (selected) RoyalMidnight else SilverBright.copy(alpha = 0.8f),
                                            modifier = Modifier.size(22.dp)
                                        )
                                        if (selected) {
                                            Text(
                                                text = stringResource(sec.titleRes),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = RoyalMidnight,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Non-intrusive Auto-Update Banner (hidden when up to date or while update dialog is open)
        UpdateStatusBanner(
            state = updateState,
            onInstall = viewModel::installReadyUpdate,
            onRetry = viewModel::retryUpdateDownload,
            onDismiss = viewModel::dismissUpdateBanner,
            onDownload = viewModel::startPendingUpdateDownload,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp)
        )

        // Elegant TV-friendly OTA Update Dialog (only shown when a newer verified release exists)
        UpdateAvailableDialog(
            state = updateState,
            onUpdateNow = viewModel::startPendingUpdateDownload,
            onInstall = viewModel::installReadyUpdate,
            onRetry = viewModel::retryUpdateDownload,
            onLater = viewModel::dismissUpdateDialog
        )

        // Luxury Exit Confirmation Dialog (prevents accidental exit on Back press)
        if (showExitConfirmDialog) {
            ExitConfirmDialog(
                onStay = { showExitConfirmDialog = false },
                onConfirmExit = {
                    showExitConfirmDialog = false
                    (context as? Activity)?.finish()
                }
            )
        }

        // Series Seasons & Episodes Modal Sheet
        selectedSeries?.let { series ->
            SeriesDetailDialog(
                seriesItem = series,
                seriesInfo = seriesInfo,
                isLoading = isLoadingSeries,
                errorMessage = seriesError,
                onPlayEpisode = { episode, queue -> viewModel.openPlayer(episode, queue) },
                onDismiss = viewModel::closeSeriesDetail
            )
        }

        // Cinematic Movie Detail Sheet
        movieDetail?.let { movie ->
            MovieDetailDialog(
                item = movie,
                meta = movieDetailMeta,
                isLoadingMeta = isLoadingMovieDetail,
                onDismiss = viewModel::closeMovieDetail,
                onPlay = viewModel::playMovieFromDetail,
                onToggleFavorite = viewModel::toggleFavorite
            )
        }

        // NISOU KIDS Channel Detail & Multi-Source Picker Dialog
        selectedKidsChannel?.let { kidsChannel ->
            KidsChannelDetailDialog(
                channel = kidsChannel,
                sources = selectedKidsSources,
                epgInfo = selectedKidsEpg,
                isLoadingEpg = isLoadingKidsEpg,
                onPlaySource = viewModel::playKidsSource,
                onToggleFavorite = viewModel::toggleKidsFavorite,
                onManageSubscriptions = { viewModel.navigateTo(AppSection.SUBSCRIPTIONS) },
                onDismiss = viewModel::closeKidsChannel
            )
        }

        // Private Cloud Vault & Admin Control Panel
        if (isVaultDialogOpen) {
            PrivateVaultDialog(
                state = vaultState,
                onLoginAndSync = viewModel::loginAndSyncPrivateVault,
                onSyncNow = { viewModel.syncPrivateVault(silent = false) },
                onSaveItem = viewModel::saveVaultSubscription,
                onDeleteItem = viewModel::deleteVaultSubscription,
                onToggleAutoSync = viewModel::setVaultAutoSync,
                onToggleShowInMain = viewModel::setVaultShowInMainList,
                onLockSignOut = viewModel::lockPrivateVault,
                onDismiss = viewModel::closeVaultDialog
            )
        }

        // XMLTV EPG Schedule, Program Reminders & Sources Dialog
        if (epgDialogState.isOpen) {
            EpgScheduleDialog(
                state = epgDialogState,
                sources = epgSources,
                reminders = epgReminders,
                onSelectLeadMinutes = viewModel::setEpgLeadMinutes,
                onToggleReminder = viewModel::toggleEpgReminder,
                onCancelReminder = viewModel::cancelEpgReminder,
                onWatchChannel = { ch -> viewModel.openFromCatalog(ch, AppSection.LIVE_TV) },
                onWatchReminder = viewModel::openReminderChannel,
                onAddSource = viewModel::addAndSyncEpgSource,
                onSyncSource = viewModel::syncEpgSource,
                onSyncXtreamAuto = viewModel::syncActiveXtreamEpg,
                onDeleteSource = viewModel::deleteEpgSource,
                onDismiss = viewModel::closeEpgGuide
            )
        }
    }
}


private fun launchSpeech(
    context: android.content.Context,
    languageCode: String,
    launcher: (Intent) -> Unit,
    onFallback: (String) -> Unit
) {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        val localeTag = when (languageCode) {
            "ar" -> "ar-SA"
            "fr" -> "fr-FR"
            else -> Locale.ENGLISH.toLanguageTag()
        }
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
        putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.voice_hint))
    }
    try {
        launcher(intent)
    } catch (_: Throwable) {
        onFallback(context.getString(R.string.voice_not_supported))
    }
}
