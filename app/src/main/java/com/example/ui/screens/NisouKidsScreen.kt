package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import com.example.R
import com.example.core.kids.KidsAccessType
import com.example.core.kids.KidsCategory
import com.example.core.kids.KidsCategoryCount
import com.example.core.kids.KidsChannelCardUi
import com.example.core.kids.KidsFilterMode
import com.example.core.kids.KidsIndexStats
import com.example.ui.components.KidsPillBadge
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Independent cinematic global kids hub: NISOU KIDS.
 *
 * - Own logo identity, cartoon hero & category backdrops.
 * - Aggregates kids channels from ALL saved Xtream, M3U/M3U8, and Stalker subscriptions.
 * - Dynamic 15 categories (empty ones hidden automatically except ALL).
 * - Paging 3 adaptive grid supporting both touch phones and Android TV D-pad remotes.
 */
@Composable
fun NisouKidsScreen(
    stats: KidsIndexStats,
    categories: List<KidsCategoryCount>,
    selectedCategory: KidsCategory,
    filterMode: KidsFilterMode,
    searchQuery: String,
    isIndexing: Boolean,
    pagedChannels: LazyPagingItems<KidsChannelCardUi>,
    onSelectCategory: (KidsCategory) -> Unit,
    onSelectFilterMode: (KidsFilterMode) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onChannelClick: (KidsChannelCardUi) -> Unit,
    onToggleFavorite: (KidsChannelCardUi) -> Unit,
    onManageSubscriptions: () -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 158.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("nisou_kids_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 108.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Cinematic NISOU KIDS Hero Banner
        item(span = { GridItemSpan(maxLineSpan) }, key = "kids_hero") {
            NisouKidsHeroBanner(
                stats = stats,
                isIndexing = isIndexing,
                onRefresh = onRefresh
            )
        }

        // 2. Search Bar & Filter Pills
        item(span = { GridItemSpan(maxLineSpan) }, key = "kids_controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.kids_search_hint),
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.sec_search),
                            tint = Color(0xFF7DD3FC)
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChange("") },
                                modifier = Modifier.testTag("kids_search_clear_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = stringResource(R.string.action_clear),
                                    tint = TextSecondary
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFF38BDF8),
                        unfocusedBorderColor = SilverHairline,
                        focusedContainerColor = RoyalSurface.copy(alpha = 0.78f),
                        unfocusedContainerColor = RoyalSurface.copy(alpha = 0.56f),
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = GoldPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("kids_search_input")
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val modes = listOf(
                        KidsFilterMode.ALL to R.string.kids_filter_all,
                        KidsFilterMode.PLAYABLE_ONLY to R.string.kids_filter_playable,
                        KidsFilterMode.GLOBAL_GUIDE to R.string.kids_filter_guide
                    )
                    items(modes, key = { it.first.name }) { (mode, labelRes) ->
                        val selected = filterMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectFilterMode(mode) },
                            label = {
                                Text(
                                    text = stringResource(labelRes),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Color(0xFF38BDF8),
                                selectedLabelColor = RoyalMidnight,
                                containerColor = RoyalSurface.copy(alpha = 0.7f),
                                labelColor = TextPrimary
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("kids_filter_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }

        // 3. Dynamic 15 Cartoon Category Cards (empty categories hidden automatically except ALL)
        if (categories.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "kids_categories_rail") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(categories, key = { it.category.key }) { catCount ->
                        val isSelected = selectedCategory == catCount.category
                        val visibleCount = when (filterMode) {
                            KidsFilterMode.ALL -> catCount.totalCount
                            KidsFilterMode.PLAYABLE_ONLY -> catCount.playableCount
                            KidsFilterMode.GLOBAL_GUIDE -> catCount.guideCount
                        }
                        KidsCategoryArtCard(
                            catCount = catCount,
                            visibleCount = visibleCount,
                            selected = isSelected,
                            onClick = { onSelectCategory(catCount.category) }
                        )
                    }
                }
            }
        }

        // 4. Indexing Banner or Empty State or Paged Kids Channel Grid
        if (isIndexing && pagedChannels.itemCount == 0) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "kids_indexing_state") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = Color(0xFF38BDF8))
                        Text(
                            text = stringResource(R.string.kids_indexing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }
            }
        } else if (pagedChannels.itemCount == 0 && pagedChannels.loadState.refresh !is LoadState.Loading) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "kids_empty_state") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = RoyalSurface.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SilverHairline, RoundedCornerShape(22.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Toys,
                            contentDescription = null,
                            tint = GoldBright,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = stringResource(R.string.kids_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.kids_empty_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onRefresh,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF38BDF8),
                                    contentColor = RoyalMidnight
                                ),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("kids_empty_refresh_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.kids_btn_actualiser), fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = onManageSubscriptions,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = GoldPrimary,
                                    contentColor = RoyalMidnight
                                ),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("kids_empty_subs_button")
                            ) {
                                Icon(Icons.Rounded.Subscriptions, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.kids_manage_subs), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        } else {
            items(
                count = pagedChannels.itemCount,
                key = pagedChannels.itemKey { it.canonicalKey }
            ) { index ->
                val card = pagedChannels[index]
                if (card != null) {
                    KidsChannelGridCard(
                        card = card,
                        onClick = { onChannelClick(card) },
                        onToggleFavorite = { onToggleFavorite(card) }
                    )
                }
            }
        }

        if (pagedChannels.loadState.append is LoadState.Loading) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "kids_append_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = GoldPrimary,
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun NisouKidsHeroBanner(
    stats: KidsIndexStats,
    isIndexing: Boolean,
    onRefresh: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(178.dp)
            .clip(RoundedCornerShape(26.dp))
            .border(1.5.dp, Color(0x5538BDF8), RoundedCornerShape(26.dp))
    ) {
        Image(
            painter = painterResource(R.drawable.img_nisou_kids_hero),
            contentDescription = stringResource(R.string.sec_nisou_kids),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xE8061430),
                            Color(0xB809234A),
                            Color(0x440D3B66)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF38BDF8), Color(0xFFA855F7))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "NISOU KIDS",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Black,
                            color = GoldBright
                        )
                        Text(
                            text = stringResource(R.string.kids_tagline),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Button(
                    onClick = onRefresh,
                    enabled = !isIndexing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF38BDF8),
                        contentColor = RoyalMidnight,
                        disabledContainerColor = Color(0x8838BDF8),
                        disabledContentColor = RoyalMidnight
                    ),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("kids_refresh_button")
                ) {
                    if (isIndexing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = RoyalMidnight
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.kids_btn_actualiser),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.kids_btn_actualiser),
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KidsPillBadge(
                    text = stringResource(R.string.kids_stats_playable, stats.totalPlayableChannels),
                    bg = EmeraldDeep.copy(alpha = 0.92f),
                    fg = EmeraldBright
                )
                KidsPillBadge(
                    text = stringResource(R.string.kids_stats_sources, stats.totalSources),
                    bg = Color(0xCC1E3A8A),
                    fg = Color(0xFF93C5FD)
                )
                KidsPillBadge(
                    text = stringResource(R.string.kids_stats_guide, stats.totalGuideEntries),
                    bg = Color(0xCC4C1D95),
                    fg = Color(0xFFDDD6FE)
                )
            }
        }
    }
}

@Composable
private fun KidsCategoryArtCard(
    catCount: KidsCategoryCount,
    visibleCount: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val borderColor = if (selected) GoldBright else Color(0x44FFFFFF)
    Box(
        modifier = Modifier
            .width(156.dp)
            .height(86.dp)
            .tvFocusRing(
                shape = RoundedCornerShape(18.dp),
                focusedScale = 1.05f,
                unfocusedBorder = borderColor
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("kids_category_${catCount.category.key.lowercase()}")
    ) {
        Image(
            painter = painterResource(catCount.category.artRes),
            contentDescription = stringResource(catCount.category.labelRes),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (selected) {
                        Brush.verticalGradient(
                            listOf(Color(0x880B1F42), Color(0xDF062923))
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(Color(0x66040B1A), Color(0xD8040B1A))
                        )
                    }
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(11.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                KidsPillBadge(
                    text = visibleCount.toString(),
                    bg = if (selected) GoldPrimary else Color(0x88000000),
                    fg = if (selected) RoyalMidnight else TextPrimary
                )
            }
            Text(
                text = stringResource(catCount.category.labelRes),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Bold,
                color = if (selected) GoldBright else TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun KidsChannelGridCard(
    card: KidsChannelCardUi,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val isPreview = LocalInspectionMode.current
    val fallbackPainter = if (isPreview) painterResource(card.primaryCategory.artRes) else null

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = RoyalSurface.copy(alpha = 0.82f),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusRing(
                shape = RoundedCornerShape(20.dp),
                focusedScale = 1.04f,
                unfocusedBorder = if (card.hasPlayableSource) Color(0x4434D399) else SilverHairline
            )
            .clickable(onClick = onClick)
            .testTag("kids_channel_${card.canonicalKey}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF0E2A5C), Color(0xFF10344A), Color(0xFF1B2358))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (card.logoUrl.isNotBlank()) {
                    AsyncImage(
                        model = card.logoUrl,
                        contentDescription = card.displayName,
                        contentScale = ContentScale.Fit,
                        placeholder = fallbackPainter,
                        error = fallbackPainter,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp)
                    )
                } else {
                    Icon(
                        imageVector = if (card.hasPlayableSource) Icons.Rounded.Toys else Icons.Rounded.Public,
                        contentDescription = card.displayName,
                        tint = if (card.hasPlayableSource) Color(0xFF7DD3FC) else GoldBright.copy(alpha = 0.85f),
                        modifier = Modifier.size(38.dp)
                    )
                }

                // Top-start status badge
                KidsPillBadge(
                    text = if (card.hasPlayableSource) {
                        stringResource(R.string.kids_badge_playable)
                    } else {
                        stringResource(R.string.kids_badge_guide)
                    },
                    bg = if (card.hasPlayableSource) EmeraldDeep.copy(alpha = 0.92f) else Color(0xCC3B2A06),
                    fg = if (card.hasPlayableSource) EmeraldBright else GoldBright,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )

                // Top-end favorite button (>= 48.dp touch target)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .minimumInteractiveComponentSize()
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(RoyalMidnight.copy(alpha = 0.65f))
                        .clickable(onClick = onToggleFavorite)
                        .testTag("kids_fav_${card.canonicalKey}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (card.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (card.isFavorite) {
                            stringResource(R.string.detail_favorite_remove)
                        } else {
                            stringResource(R.string.detail_favorite_add)
                        },
                        tint = if (card.isFavorite) Color(0xFFFF6B8A) else TextPrimary.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Bottom-start language badge
                KidsPillBadge(
                    text = card.languageTag,
                    bg = Color(0xAA000000),
                    fg = Color(0xFF7DD3FC),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                )

                // Bottom-end source count or FTA/SUB badge
                val bottomEndLabel = when {
                    card.sourceCount > 1 -> stringResource(R.string.kids_source_count, card.sourceCount)
                    card.sourceCount == 1 -> stringResource(R.string.kids_source_count_one)
                    card.accessType == KidsAccessType.FREE_TO_AIR -> stringResource(R.string.kids_badge_fta)
                    else -> stringResource(R.string.kids_badge_sub)
                }
                KidsPillBadge(
                    text = bottomEndLabel,
                    bg = if (card.sourceCount > 0) Color(0xCC0C4A6E) else Color(0xAA312E81),
                    fg = TextPrimary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = card.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val subLine = card.epgCurrent?.takeIf { it.isNotBlank() }
                        ?: "${stringResource(card.primaryCategory.labelRes)} · ${card.region}"
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    KidsPillBadge(
                        text = stringResource(card.ageGroup.labelRes),
                        bg = Color(0x33FBBF24),
                        fg = GoldBright
                    )
                }
            }
        }
    }
}
