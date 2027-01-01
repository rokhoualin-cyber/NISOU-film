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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConnectedTv
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import com.example.R
import com.example.core.free.FreeTvPack
import com.example.core.model.MediaItemUi
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.StatusPill
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError

@Composable
fun FreeTvScreen(
    selectedPack: FreeTvPack,
    favoritesOnly: Boolean,
    searchQuery: String,
    isSyncing: Boolean,
    errorMessage: String?,
    totalCount: Int,
    packCounts: Map<String, Int>,
    pagedChannels: LazyPagingItems<MediaItemUi>,
    onSelectPack: (FreeTvPack) -> Unit,
    onToggleFavoritesOnly: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRefreshPack: () -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    onOpenEpgGuide: (MediaItemUi) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("free_tv_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(RoyalSurface.copy(alpha = 0.72f), EmeraldDeep.copy(alpha = 0.68f))
                        )
                    )
                    .border(1.dp, EmeraldGlow.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(EmeraldGlow.copy(alpha = 0.16f))
                                .border(1.dp, EmeraldGlow.copy(alpha = 0.65f), RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ConnectedTv,
                                contentDescription = null,
                                tint = EmeraldBright,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.free_tv_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = SilverBright
                            )
                            Text(
                                text = stringResource(R.string.free_tv_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldBright
                            )
                        }
                        Button(
                            onClick = onRefreshPack,
                            enabled = !isSyncing,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldPrimary,
                                contentColor = RoyalMidnight
                            ),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("free_tv_refresh_button")
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    color = RoyalMidnight,
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.free_tv_refresh),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = stringResource(R.string.free_tv_count_badge, totalCount),
                            dotColor = if (totalCount > 0) StatusConnected else GoldPrimary
                        )
                        Text(
                            text = stringResource(R.string.free_tv_source_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = SilverBright.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Pack Filter Chips
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                item {
                    FilterChip(
                        selected = favoritesOnly,
                        onClick = onToggleFavoritesOnly,
                        label = {
                            Text(
                                text = stringResource(R.string.sec_favorites),
                                maxLines = 1
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (favoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GoldPrimary,
                            selectedLabelColor = RoyalMidnight,
                            selectedLeadingIconColor = RoyalMidnight,
                            containerColor = RoyalDeep.copy(alpha = 0.85f),
                            labelColor = SilverBright
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("free_tv_favorites_chip")
                    )
                }
                items(FreeTvPack.entries, key = { it.key }) { pack ->
                    val count = packCounts[pack.sectionTag] ?: 0
                    val isSelected = !favoritesOnly && selectedPack == pack
                    val label = stringResource(pack.labelRes)
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectPack(pack) },
                        label = {
                            Text(
                                text = if (count > 0) "$label ($count)" else label,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = EmeraldGlow,
                            selectedLabelColor = RoyalMidnight,
                            containerColor = RoyalDeep.copy(alpha = 0.85f),
                            labelColor = SilverBright
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("free_tv_pack_${pack.key}")
                    )
                }
            }
        }

        // Search Bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                placeholder = {
                    Text(
                        text = stringResource(R.string.free_tv_search_hint),
                        color = SilverBright.copy(alpha = 0.6f)
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = GoldPrimary)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_cancel),
                                tint = SilverBright
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = GoldPrimary,
                    unfocusedBorderColor = SilverHairline,
                    focusedTextColor = SilverBright,
                    unfocusedTextColor = SilverBright,
                    cursorColor = GoldPrimary,
                    focusedContainerColor = RoyalMidnight.copy(alpha = 0.72f),
                    unfocusedContainerColor = RoyalMidnight.copy(alpha = 0.56f)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("free_tv_search_input")
            )
        }

        // Error Banner (when network sync fails)
        if (!errorMessage.isNullOrBlank()) {
            item {
                Surface(
                    color = StatusError.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, StatusError.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = SilverBright,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = onRefreshPack,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StatusError,
                                contentColor = RoyalMidnight
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.free_tv_refresh), maxLines = 1)
                        }
                    }
                }
            }
        }

        // Channel Rows / States
        if (isSyncing && pagedChannels.itemCount == 0) {
            item {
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
                        CircularProgressIndicator(color = GoldPrimary)
                        Text(
                            text = stringResource(R.string.free_tv_syncing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = GoldBright
                        )
                    }
                }
            }
        } else if (pagedChannels.itemCount == 0 && pagedChannels.loadState.refresh !is LoadState.Loading) {
            item {
                EmptyStatePanel(
                    title = if (favoritesOnly) {
                        stringResource(R.string.free_tv_empty_fav_title)
                    } else {
                        stringResource(R.string.free_tv_empty_title)
                    },
                    description = if (favoritesOnly) {
                        stringResource(R.string.free_tv_empty_fav_desc)
                    } else {
                        stringResource(R.string.free_tv_empty_desc)
                    },
                    actionLabel = stringResource(R.string.free_tv_refresh),
                    onAction = onRefreshPack,
                    artworkRes = R.drawable.img_royal_hero
                )
            }
        } else {
            items(
                count = pagedChannels.itemCount,
                key = pagedChannels.itemKey { it.id }
            ) { index ->
                val item = pagedChannels[index] ?: return@items
                FreeChannelRow(
                    item = item,
                    onPlay = { onPlay(item) },
                    onToggleFavorite = { onToggleFavorite(item) },
                    onOpenEpg = { onOpenEpgGuide(item) }
                )
            }
        }
    }
}

@Composable
private fun FreeChannelRow(
    item: MediaItemUi,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenEpg: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(RoyalDeep.copy(alpha = 0.66f), EmeraldAbyss.copy(alpha = 0.60f))
                )
            )
            .tvFocusRing(RoundedCornerShape(18.dp), focusedScale = 1.015f)
            .clickable(onClick = onPlay)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("free_tv_item_${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(RoyalMidnight.copy(alpha = 0.85f))
                .border(1.dp, SilverHairline, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (item.logoUrl.isNotBlank()) {
                AsyncImage(
                    model = item.logoUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = EmeraldBright,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = SilverBright,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(StatusConnected)
                )
                Text(
                    text = listOfNotNull(
                        item.category.takeIf { it.isNotBlank() },
                        item.languageTag.takeIf { it.isNotBlank() }
                    ).joinToString(" · ").ifBlank { stringResource(R.string.free_tv_live_label) },
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onOpenEpg,
            modifier = Modifier.testTag("free_tv_epg_${item.id}")
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = stringResource(R.string.epg_button_guide),
                tint = SilverBright
            )
        }
        IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier.testTag("free_tv_fav_${item.id}")
        ) {
            Icon(
                imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = stringResource(R.string.sec_favorites),
                tint = if (item.isFavorite) GoldPrimary else SilverBright
            )
        }
        IconButton(
            onClick = onPlay,
            modifier = Modifier
                .clip(CircleShape)
                .background(GoldPrimary.copy(alpha = 0.16f))
                .testTag("free_tv_play_${item.id}")
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = item.title,
                tint = GoldPrimary
            )
        }
    }
}
