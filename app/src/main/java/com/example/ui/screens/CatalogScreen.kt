package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.AppSection
import com.example.core.model.MediaItemUi
import com.example.core.model.SubscriptionSummary
import com.example.ui.components.BroadcastChannelStrip
import com.example.ui.components.EditorialFeatureRow
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MediaTileCard
import com.example.ui.components.MoviePosterCard
import com.example.ui.components.MovieDetailDialog
import com.example.ui.components.SectionTitleRow
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalHighlight
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusError

private enum class CatalogLayoutKind {
    BROADCAST_DECK,    // Live TV, International, Arabic, French
    POSTER_THEATER,    // Movies, Cinema
    SERIES_GALLERY,    // Series
    ARENA_SPORTS,      // Sports
    EDITORIAL_MAG,     // Documentaries, History, Continue Watching
    VAULT_GRID         // Favorites, Downloads, Kids
}

private const val FILTER_ALL = "__ALL__"
private const val FILTER_FAV = "__FAV__"

private fun sectionSpec(section: AppSection): Triple<CatalogLayoutKind, Int, Color> = when (section) {
    AppSection.LIVE_TV -> Triple(CatalogLayoutKind.BROADCAST_DECK, R.drawable.img_royal_arena, EmeraldGlow)
    AppSection.MOVIES -> Triple(CatalogLayoutKind.POSTER_THEATER, R.drawable.img_emerald_cinema, GoldPrimary)
    AppSection.SERIES -> Triple(CatalogLayoutKind.SERIES_GALLERY, R.drawable.img_royal_hero, GoldBright)
    AppSection.SPORTS -> Triple(CatalogLayoutKind.ARENA_SPORTS, R.drawable.img_royal_arena, RoyalHighlight)
    AppSection.KIDS -> Triple(CatalogLayoutKind.VAULT_GRID, R.drawable.img_emerald_cinema, EmeraldBright)
    AppSection.DOCUMENTARIES -> Triple(CatalogLayoutKind.EDITORIAL_MAG, R.drawable.img_emerald_cinema, SilverBright)
    AppSection.CINEMA -> Triple(CatalogLayoutKind.POSTER_THEATER, R.drawable.img_royal_hero, GoldPrimary)
    AppSection.INTERNATIONAL -> Triple(CatalogLayoutKind.BROADCAST_DECK, R.drawable.img_royal_hero, RoyalHighlight)
    AppSection.ARABIC -> Triple(CatalogLayoutKind.BROADCAST_DECK, R.drawable.img_emerald_cinema, EmeraldGlow)
    AppSection.FRENCH -> Triple(CatalogLayoutKind.BROADCAST_DECK, R.drawable.img_royal_arena, SilverBright)
    AppSection.FAVORITES -> Triple(CatalogLayoutKind.VAULT_GRID, R.drawable.img_royal_hero, GoldBright)
    AppSection.HISTORY -> Triple(CatalogLayoutKind.EDITORIAL_MAG, R.drawable.img_royal_hero, SilverBright)
    AppSection.CONTINUE_WATCHING -> Triple(CatalogLayoutKind.EDITORIAL_MAG, R.drawable.img_emerald_cinema, GoldPrimary)
    AppSection.DOWNLOADS -> Triple(CatalogLayoutKind.VAULT_GRID, R.drawable.img_royal_arena, EmeraldGlow)
    else -> Triple(CatalogLayoutKind.SERIES_GALLERY, R.drawable.img_royal_hero, GoldPrimary)
}

@Composable
fun CatalogScreen(
    section: AppSection,
    activeSubscription: SubscriptionSummary?,
    pagedItems: LazyPagingItems<MediaItemUi>,
    isSyncing: Boolean,
    onRefreshSection: () -> Unit,
    onGoToSubscriptions: () -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit
) {
    val (layoutKind, headerArt, accent) = sectionSpec(section)
    val previewPainter = if (LocalInspectionMode.current) painterResource(headerArt) else null
    val canSync = section !in setOf(
        AppSection.FAVORITES, AppSection.HISTORY, AppSection.CONTINUE_WATCHING, AppSection.DOWNLOADS
    )
    var selectedBouquet by remember(section) { mutableStateOf(FILTER_ALL) }
    var selectedMovie by remember { mutableStateOf<MediaItemUi?>(null) }

    // Snapshot loaded items safely for bouquet chips & hero spotlight
    val snapshotItems = pagedItems.itemSnapshotList.items
    val bouquets = remember(snapshotItems) {
        snapshotItems.mapNotNull { it.category.trim().takeIf { c -> c.isNotBlank() } }
            .distinct()
            .take(18)
    }
    val filteredItems = remember(snapshotItems, selectedBouquet) {
        when (selectedBouquet) {
            FILTER_ALL -> snapshotItems
            FILTER_FAV -> snapshotItems.filter { it.isFavorite }
            else -> snapshotItems.filter { it.category.equals(selectedBouquet, ignoreCase = true) }
        }
    }
    val featuredItem = filteredItems.firstOrNull() ?: snapshotItems.firstOrNull()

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

        val isEmpty = pagedItems.itemCount == 0 && pagedItems.loadState.refresh !is LoadState.Loading
        if (isEmpty) {
            SectionHeroBanner(
                section = section,
                accent = accent,
                headerArt = headerArt,
                featuredItem = null,
                isLive = layoutKind == CatalogLayoutKind.BROADCAST_DECK,
                subtitle = activeSubscription.name,
                canSync = canSync,
                isSyncing = isSyncing,
                previewPainter = previewPainter,
                onRefresh = onRefreshSection,
                onPlay = { item ->
                    if ((section == AppSection.MOVIES || section == AppSection.CINEMA) && item.mediaType == com.example.core.model.MediaType.MOVIE) {
                        selectedMovie = item
                    } else onPlay(item)
                },
                onToggleFavorite = onToggleFavorite
            )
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

        // Featured Hero Stage (tailored to Movies, Live TV, Series & Sports references)
        SectionHeroBanner(
            section = section,
            accent = accent,
            headerArt = headerArt,
            featuredItem = featuredItem,
            isLive = layoutKind == CatalogLayoutKind.BROADCAST_DECK || layoutKind == CatalogLayoutKind.ARENA_SPORTS,
            subtitle = "${activeSubscription.name} · ${filteredItems.size}",
            canSync = canSync,
            isSyncing = isSyncing,
            previewPainter = previewPainter,
            onRefresh = onRefreshSection,
            onPlay = { item ->
                    if ((section == AppSection.MOVIES || section == AppSection.CINEMA) && item.mediaType == com.example.core.model.MediaType.MOVIE) {
                        selectedMovie = item
                    } else onPlay(item)
                },
            onToggleFavorite = onToggleFavorite
        )

        // Interactive Bouquet / Category Filter Chips (real categories from provider!)
        if (bouquets.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    BouquetChip(
                        label = stringResource(R.string.filter_all),
                        selected = selectedBouquet == FILTER_ALL,
                        onClick = { selectedBouquet = FILTER_ALL },
                        tag = "bouquet_chip_all"
                    )
                }
                item {
                    BouquetChip(
                        label = stringResource(R.string.filter_favorites),
                        selected = selectedBouquet == FILTER_FAV,
                        onClick = { selectedBouquet = FILTER_FAV },
                        tag = "bouquet_chip_favorites"
                    )
                }
                items(bouquets, key = { it }) { cat ->
                    BouquetChip(
                        label = cat,
                        selected = selectedBouquet == cat,
                        onClick = { selectedBouquet = cat },
                        tag = "bouquet_chip_${cat.take(12).lowercase().replace(' ', '_')}"
                    )
                }
            }
        }

        // Dispatch genuinely distinct layouts matching the 4 reference experiences
        when (layoutKind) {
            CatalogLayoutKind.BROADCAST_DECK -> {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item {
                        SectionTitleRow(
                            title = stringResource(R.string.live_bouquets_title),
                            subtitle = if (selectedBouquet == FILTER_ALL) "${filteredItems.size}" else selectedBouquet
                        )
                    }
                    itemsIndexed(filteredItems, key = { _, item -> item.id }) { idx, item ->
                        BroadcastChannelStrip(
                            channelNumber = idx + 1,
                            item = item,
                            onPlay = onPlay,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }
            }
            CatalogLayoutKind.POSTER_THEATER -> {
                LazyColumn(
                    contentPadding = PaddingValues(top = 8.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Reference #1: Popular Movies horizontal poster rail
                    if (filteredItems.size >= 3) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SectionTitleRow(
                                    title = stringResource(R.string.movies_popular_row),
                                    subtitle = stringResource(section.titleRes),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    items(filteredItems.take(14), key = { "pop_${it.id}" }) { item ->
                                        MoviePosterCard(item, { selected ->
                                            if (selected.mediaType == com.example.core.model.MediaType.MOVIE) selectedMovie = selected
                                            else onPlay(selected)
                                        }, onToggleFavorite, Modifier.width(150.dp))
                                    }
                                }
                            }
                        }
                    }
                    item {
                        SectionTitleRow(
                            title = stringResource(section.titleRes),
                            subtitle = "${filteredItems.size}",
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    // Manual 3-column responsive rows inside outer LazyColumn to scroll smoothly beneath Popular rail
                    val rows = filteredItems.chunked(3)
                    items(rows, key = { row -> row.first().id }) { rowItems ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            rowItems.forEach { item ->
                                MoviePosterCard(item, { selected ->
                                    if (selected.mediaType == com.example.core.model.MediaType.MOVIE) selectedMovie = selected
                                    else onPlay(selected)
                                }, onToggleFavorite, Modifier.weight(1f))
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            CatalogLayoutKind.EDITORIAL_MAG -> {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        EditorialFeatureRow(item, onPlay, onToggleFavorite)
                    }
                }
            }
            CatalogLayoutKind.ARENA_SPORTS -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 240.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    gridItems(filteredItems, key = { it.id }) { item ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(22.dp))
                                .border(1.dp, RoyalHighlight.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
                                .background(
                                    Brush.linearGradient(listOf(RoyalSurface, EmeraldAbyss))
                                )
                        ) {
                            MediaTileCard(item, onPlay, onToggleFavorite)
                        }
                    }
                }
            }
            CatalogLayoutKind.SERIES_GALLERY, CatalogLayoutKind.VAULT_GRID -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 165.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 140.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    gridItems(filteredItems, key = { it.id }) { item ->
                        if (layoutKind == CatalogLayoutKind.SERIES_GALLERY) {
                            MoviePosterCard(item, onPlay, onToggleFavorite)
                        } else {
                            MediaTileCard(item, onPlay, onToggleFavorite)
                        }
                    }
                }
            }
        }
    }

        selectedMovie?.let { movie ->
            MovieDetailDialog(
                item = movie,
                onPlay = { onPlay(movie); selectedMovie = null },
                onToggleFavorite = { item ->
                    onToggleFavorite(item)
                    selectedMovie = item.copy(isFavorite = !item.isFavorite)
                },
                onDismiss = { selectedMovie = null }
            )
        }
}

@Composable
private fun BouquetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = GoldPrimary,
            selectedLabelColor = RoyalMidnight,
            containerColor = RoyalSurface.copy(alpha = 0.65f),
            labelColor = SilverBright
        ),
        modifier = Modifier.testTag(tag)
    )
}

@Composable
private fun SectionHeroBanner(
    section: AppSection,
    accent: Color,
    headerArt: Int,
    featuredItem: MediaItemUi?,
    isLive: Boolean,
    subtitle: String,
    canSync: Boolean,
    isSyncing: Boolean,
    previewPainter: androidx.compose.ui.graphics.painter.Painter?,
    onRefresh: () -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit
) {
    val bgModel: Any = featuredItem?.logoUrl?.takeIf { it.isNotBlank() } ?: headerArt
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (featuredItem == null) 156.dp else if (section == AppSection.MOVIES || section == AppSection.CINEMA) 292.dp else 216.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
    ) {
        AsyncImage(
            model = bgModel,
            contentDescription = featuredItem?.title ?: stringResource(section.titleRes),
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            RoyalMidnight.copy(alpha = 0.94f),
                            RoyalDeep.copy(alpha = 0.72f),
                            EmeraldDeep.copy(alpha = 0.30f)
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, RoyalMidnight.copy(alpha = 0.85f))
                    )
                )
        )

        if (canSync) {
            IconButton(
                onClick = onRefresh,
                enabled = !isSyncing,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(CircleShape)
                    .background(RoyalMidnight.copy(alpha = 0.72f))
                    .border(1.dp, SilverHairline, CircleShape)
                    .tvFocusRing(CircleShape)
                    .testTag("catalog_refresh_button")
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(color = GoldPrimary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh), tint = GoldPrimary)
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.88f)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (section == AppSection.MOVIES || section == AppSection.CINEMA) {
                Text(
                    text = "NISOU ORIGINALS  ·  PREMIUM CINEMA",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = GoldBright,
                    maxLines = 1
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isLive && featuredItem != null) {
                    Text(
                        text = stringResource(R.string.player_live),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(StatusError)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = stringResource(section.titleRes).uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                featuredItem?.year?.let { yr ->
                    Text(yr.toString(), style = MaterialTheme.typography.labelSmall, color = SilverBright.copy(alpha = 0.85f))
                }
                featuredItem?.languageTag?.takeIf { it.isNotBlank() }?.let { lang ->
                    Text(lang, style = MaterialTheme.typography.labelSmall, color = SilverBright.copy(alpha = 0.85f))
                }
            }

            Text(
                text = featuredItem?.title ?: stringResource(section.titleRes),
                style = if (section == AppSection.MOVIES || section == AppSection.CINEMA) {
                    MaterialTheme.typography.headlineLarge
                } else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = SilverBright,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = featuredItem?.category?.ifBlank { subtitle } ?: subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (featuredItem != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Button(
                        onClick = { onPlay(featuredItem) },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .tvFocusRing(RoundedCornerShape(999.dp))
                            .testTag("catalog_hero_watch_now_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_watch_now), fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(RoyalSurface.copy(alpha = 0.8f))
                            .border(1.dp, SilverHairline, CircleShape)
                            .tvFocusRing(CircleShape)
                            .clickable { onToggleFavorite(featuredItem) }
                            .testTag("catalog_hero_fav_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (featuredItem.isFavorite) Icons.Rounded.Check else Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.filter_favorites),
                            tint = if (featuredItem.isFavorite) EmeraldBright else SilverBright
                        )
                    }
                }
            }
        }
    }
}
