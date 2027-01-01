package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.example.R
import com.example.core.data.CATALOG_BOUQUET_ALL
import com.example.core.data.CATALOG_BOUQUET_FAV
import com.example.core.data.SectionBouquetsState
import com.example.core.epg.ChannelEpgSchedule
import com.example.core.model.AppSection
import com.example.core.model.BuiltInSubscription
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.SubscriptionSummary
import com.example.ui.components.EmptyStatePanel
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalHighlight
import com.example.ui.theme.SilverBright

private fun sectionVisualSpec(section: AppSection): Pair<Int, Color> = when (section) {
    AppSection.LIVE_TV -> R.drawable.img_cinema_bg_emerald to EmeraldGlow
    AppSection.MOVIES -> R.drawable.img_cinema_bg_movies to GoldPrimary
    AppSection.SERIES -> R.drawable.img_cinema_bg_royal to GoldBright
    AppSection.SPORTS -> R.drawable.img_cinema_bg_sports to RoyalHighlight
    AppSection.KIDS -> R.drawable.img_nisou_kids_hero to EmeraldBright
    AppSection.DOCUMENTARIES -> R.drawable.img_cinema_bg_emerald to SilverBright
    AppSection.CINEMA -> R.drawable.img_cinema_bg_movies to GoldPrimary
    AppSection.INTERNATIONAL -> R.drawable.img_cinema_bg_royal to RoyalHighlight
    AppSection.ARABIC -> R.drawable.img_cinema_bg_emerald to EmeraldGlow
    AppSection.FRENCH -> R.drawable.img_cinema_bg_royal to SilverBright
    AppSection.FAVORITES -> R.drawable.img_cinema_bg_royal to GoldBright
    AppSection.HISTORY -> R.drawable.img_cinema_bg_movies to SilverBright
    AppSection.CONTINUE_WATCHING -> R.drawable.img_cinema_bg_movies to GoldPrimary
    AppSection.DOWNLOADS -> R.drawable.img_cinema_bg_emerald to EmeraldGlow
    else -> R.drawable.img_cinema_bg_royal to GoldPrimary
}

/**
 * Unified 3-pane vertical IPTV layout across ALL catalog sections (Live TV, Movies, Series,
 * Sports, Kids, Documentaries, Cinema, International, Arabic, French, Favorites, History,
 * Continue Watching, Downloads):
 *
 * Physical LEFT: TV Preview Screen (always on left side regardless of AR/FR/EN)
 * MIDDLE: Vertical list of Channels / Movies / Series for the selected bouquet
 * Physical RIGHT: Vertical column of Bouquets / Categories (adjacent to the Golden Orbit rail)
 *
 * On compact portrait phones (< 600dp), places the TV Preview Screen on top with the two
 * vertical columns side by side (Items on physical LEFT, Bouquets on physical RIGHT).
 */
@Composable
fun CatalogScreen(
    section: AppSection,
    activeSubscription: SubscriptionSummary?,
    pagedItems: LazyPagingItems<MediaItemUi>,
    bouquetsState: SectionBouquetsState = SectionBouquetsState(),
    selectedBouquetKey: String = CATALOG_BOUQUET_ALL,
    onSelectBouquet: (String) -> Unit = {},
    isSyncing: Boolean,
    onRefreshSection: () -> Unit,
    onGoToSubscriptions: () -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    onEditItem: (MediaItemUi, String, String) -> Unit,
    onDeleteItem: (MediaItemUi) -> Unit,
    previewEpgSchedule: ChannelEpgSchedule? = null,
    onSelectedItemChanged: (MediaItemUi?) -> Unit = {},
    onOpenEpgGuide: (MediaItemUi) -> Unit = {}
) {
    val (headerArt, accent) = sectionVisualSpec(section)
    val previewPainter = if (LocalInspectionMode.current) painterResource(headerArt) else null
    val contentLayoutDirection = LocalLayoutDirection.current
    val canSync = section !in setOf(
        AppSection.FAVORITES, AppSection.HISTORY, AppSection.CONTINUE_WATCHING, AppSection.DOWNLOADS
    )
    var selectedItemId by remember(section, selectedBouquetKey) { mutableStateOf<String?>(null) }

    val snapshotItems = pagedItems.itemSnapshotList.items
    val allLabel = stringResource(R.string.filter_all)
    val favLabel = stringResource(R.string.filter_favorites)

    val bouquets = remember(bouquetsState, snapshotItems, allLabel, favLabel) {
        val list = mutableListOf<BouquetOption>()
        if (bouquetsState.totalCount > 0 || bouquetsState.categories.isNotEmpty()) {
            list.add(BouquetOption(CATALOG_BOUQUET_ALL, allLabel, bouquetsState.totalCount))
            if (bouquetsState.favoriteCount > 0) {
                list.add(BouquetOption(CATALOG_BOUQUET_FAV, favLabel, bouquetsState.favoriteCount))
            }
            bouquetsState.categories.forEach { row ->
                list.add(BouquetOption(row.category, row.category, row.itemCount))
            }
        } else {
            list.add(BouquetOption(CATALOG_BOUQUET_ALL, allLabel, snapshotItems.size))
            val favCount = snapshotItems.count { it.isFavorite }
            if (favCount > 0) {
                list.add(BouquetOption(CATALOG_BOUQUET_FAV, favLabel, favCount))
            }
            snapshotItems
                .groupBy { it.category.trim().ifBlank { it.sectionTag.ifBlank { section.name } } }
                .entries
                .forEach { (cat, items) ->
                    list.add(BouquetOption(cat, cat, items.size))
                }
        }
        list
    }

    val effectiveBouquetKey = remember(bouquets, selectedBouquetKey) {
        if (bouquets.any { it.key == selectedBouquetKey }) selectedBouquetKey else CATALOG_BOUQUET_ALL
    }
    val selectedBouquet = bouquets.firstOrNull { it.key == effectiveBouquetKey }
    val selectedBouquetLabel = selectedBouquet?.label ?: allLabel
    val selectedBouquetCount = selectedBouquet?.count ?: snapshotItems.size

    // SQLite PagingSource already filters by bouquet/favorites directly in the database.
    val filteredItems = snapshotItems

    val selectedItem = remember(filteredItems, selectedItemId) {
        filteredItems.firstOrNull { it.id == selectedItemId } ?: filteredItems.firstOrNull()
    }

    val isLiveSection = section in setOf(
        AppSection.LIVE_TV, AppSection.SPORTS, AppSection.INTERNATIONAL, AppSection.ARABIC, AppSection.FRENCH
    ) || selectedItem?.mediaType == MediaType.LIVE

    LaunchedEffect(selectedItem?.id, isLiveSection) {
        onSelectedItemChanged(if (isLiveSection) selectedItem else null)
    }

    val handleItemTap: (MediaItemUi) -> Unit = { item ->
        if (selectedItem?.id == item.id) {
            onPlay(item)
        } else {
            selectedItemId = item.id
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("catalog_${section.route}")
    ) {
        if (activeSubscription == null) {
            Spacer(Modifier.height(12.dp))
            EmptyStatePanel(
                title = stringResource(R.string.empty_no_subscription_title),
                description = stringResource(R.string.empty_no_subscription_desc),
                actionLabel = stringResource(R.string.action_open_subscriptions),
                onAction = onGoToSubscriptions,
                artworkRes = headerArt
            )
            return@Column
        }

        val isEntireSectionEmpty = bouquetsState.totalCount == 0 &&
            pagedItems.itemCount == 0 &&
            pagedItems.loadState.refresh !is LoadState.Loading
        if (isEntireSectionEmpty) {
            val emptyDesc = when (section) {
                AppSection.FAVORITES -> stringResource(R.string.empty_favorites_desc)
                AppSection.HISTORY -> stringResource(R.string.empty_history_desc)
                AppSection.CONTINUE_WATCHING -> stringResource(R.string.empty_continue_desc)
                AppSection.DOWNLOADS -> stringResource(R.string.empty_downloads_desc)
                else -> stringResource(R.string.empty_section_desc)
            }
            EmptyStatePanel(
                title = stringResource(R.string.empty_section_title),
                description = emptyDesc,
                actionLabel = if (canSync) stringResource(R.string.action_refresh) else null,
                onAction = if (canSync) onRefreshSection else null,
                artworkRes = headerArt
            )
            return@Column
        }

        // Always-visible horizontal Bouquets bar at the top for instant D-pad / touch navigation
        BouquetsHorizontalBar(
            bouquets = bouquets,
            selectedKey = effectiveBouquetKey,
            contentLayoutDirection = contentLayoutDirection,
            onSelect = { key ->
                onSelectBouquet(key)
                selectedItemId = null
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 8.dp)
        )

        if (filteredItems.isEmpty() && pagedItems.loadState.refresh !is LoadState.Loading && effectiveBouquetKey != CATALOG_BOUQUET_ALL) {
            EmptyStatePanel(
                title = selectedBouquetLabel,
                description = stringResource(R.string.empty_section_desc),
                actionLabel = stringResource(R.string.bouquet_empty_reset),
                onAction = { onSelectBouquet(CATALOG_BOUQUET_ALL) },
                artworkRes = headerArt
            )
            return@Column
        }

        // Physical LTR shell guarantees TV preview screen stays on the LEFT side across AR/FR/EN
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            val isWide = maxWidth >= 600.dp

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                if (isWide) {
                    // Wide TV / Tablet: [ LEFT: TV Screen ] | [ MIDDLE: Items ] | [ RIGHT: Bouquets ]
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvPreviewPane(
                            section = section,
                            selectedItem = selectedItem,
                            bouquetLabel = selectedBouquetLabel,
                            subscriptionName = BuiltInSubscription.displayName(activeSubscription),
                            accent = accent,
                            headerArt = headerArt,
                            previewPainter = previewPainter,
                            isLive = isLiveSection,
                            canSync = canSync,
                            isSyncing = isSyncing,
                            contentLayoutDirection = contentLayoutDirection,
                            onRefresh = onRefreshSection,
                            onOpenPlayer = onPlay,
                            onToggleFavorite = onToggleFavorite,
                            previewEpg = if (previewEpgSchedule?.channelTitle == selectedItem?.title) previewEpgSchedule else null,
                            onOpenEpgGuide = onOpenEpgGuide,
                            modifier = Modifier
                                .weight(1.32f)
                                .fillMaxHeight()
                        )
                        ItemsVerticalColumn(
                            items = filteredItems,
                            selectedItemId = selectedItem?.id,
                            bouquetLabel = selectedBouquetLabel,
                            totalCount = selectedBouquetCount,
                            contentLayoutDirection = contentLayoutDirection,
                            bottomPaddingDp = 24,
                            onPreviewOrPlay = handleItemTap,
                            onDirectPlay = onPlay,
                            onToggleFavorite = onToggleFavorite,
                            onEditItem = onEditItem,
                            onDeleteItem = onDeleteItem,
                            modifier = Modifier
                                .weight(1.12f)
                                .fillMaxHeight()
                        )
                        BouquetVerticalColumn(
                            bouquets = bouquets,
                            selectedKey = effectiveBouquetKey,
                            contentLayoutDirection = contentLayoutDirection,
                            bottomPaddingDp = 24,
                            onSelect = { key ->
                                onSelectBouquet(key)
                                selectedItemId = null
                            },
                            modifier = Modifier
                                .weight(0.76f)
                                .fillMaxHeight()
                        )
                    }
                } else {
                    // Compact Phone: [ TOP: TV Preview Screen ] + [ BOTTOM: Items (Left) | Bouquets (Right) ]
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvPreviewPane(
                            section = section,
                            selectedItem = selectedItem,
                            bouquetLabel = selectedBouquetLabel,
                            subscriptionName = BuiltInSubscription.displayName(activeSubscription),
                            accent = accent,
                            headerArt = headerArt,
                            previewPainter = previewPainter,
                            isLive = isLiveSection,
                            canSync = canSync,
                            isSyncing = isSyncing,
                            contentLayoutDirection = contentLayoutDirection,
                            onRefresh = onRefreshSection,
                            onOpenPlayer = onPlay,
                            onToggleFavorite = onToggleFavorite,
                            previewEpg = if (previewEpgSchedule?.channelTitle == selectedItem?.title) previewEpgSchedule else null,
                            onOpenEpgGuide = onOpenEpgGuide,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ItemsVerticalColumn(
                                items = filteredItems,
                                selectedItemId = selectedItem?.id,
                                bouquetLabel = selectedBouquetLabel,
                                totalCount = selectedBouquetCount,
                                contentLayoutDirection = contentLayoutDirection,
                                bottomPaddingDp = 124,
                                isCompact = true,
                                onPreviewOrPlay = handleItemTap,
                                onDirectPlay = onPlay,
                                onToggleFavorite = onToggleFavorite,
                                onEditItem = onEditItem,
                                onDeleteItem = onDeleteItem,
                                modifier = Modifier
                                    .weight(1.22f)
                                    .fillMaxHeight()
                            )
                            BouquetVerticalColumn(
                                bouquets = bouquets,
                                selectedKey = effectiveBouquetKey,
                                contentLayoutDirection = contentLayoutDirection,
                                bottomPaddingDp = 124,
                                onSelect = { key ->
                                    onSelectBouquet(key)
                                    selectedItemId = null
                                },
                                modifier = Modifier
                                    .weight(0.78f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }
        }
    }
}
