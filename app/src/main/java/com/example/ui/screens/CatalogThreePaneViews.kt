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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.epg.ChannelEpgSchedule
import com.example.core.model.AppSection
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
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
import com.example.ui.theme.RoyalSurfaceElevated
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.SilverPrimary
import com.example.ui.theme.StatusError

internal data class BouquetOption(
    val key: String,
    val label: String,
    val count: Int
)

/**
 * Physical LEFT TV Preview Screen pane styled strictly in NISOU4K Royal Blue / Deep Emerald / Gold / Silver colors.
 */
@Composable
internal fun TvPreviewPane(
    section: AppSection,
    selectedItem: MediaItemUi?,
    bouquetLabel: String,
    subscriptionName: String,
    accent: Color,
    headerArt: Int,
    previewPainter: Painter?,
    isLive: Boolean,
    canSync: Boolean,
    isSyncing: Boolean,
    contentLayoutDirection: LayoutDirection,
    onRefresh: () -> Unit,
    onOpenPlayer: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    previewEpg: ChannelEpgSchedule? = null,
    onOpenEpgGuide: ((MediaItemUi) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val bgModel: Any = selectedItem?.logoUrl?.takeIf { it.isNotBlank() } ?: headerArt

    CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(22.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(RoyalSurface.copy(alpha = 0.68f), EmeraldAbyss.copy(alpha = 0.72f))
                    )
                )
                .border(1.2.dp, GoldPrimary.copy(alpha = 0.42f), RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
                .testTag("tv_preview_pane"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // TV Screen Frame
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(RoyalMidnight)
                    .border(1.5.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .tvFocusRing(RoundedCornerShape(16.dp))
                    .clickable(enabled = selectedItem != null) {
                        selectedItem?.let(onOpenPlayer)
                    }
                    .testTag("tv_preview_screen_box")
            ) {
                AsyncImage(
                    model = bgModel,
                    contentDescription = selectedItem?.title ?: stringResource(section.titleRes),
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = if (isLive && selectedItem?.logoUrl?.isNotBlank() == true) {
                        ContentScale.Fit
                    } else {
                        ContentScale.Crop
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (isLive && selectedItem?.logoUrl?.isNotBlank() == true) 18.dp else 0.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    RoyalMidnight.copy(alpha = 0.18f),
                                    Color.Transparent,
                                    RoyalMidnight.copy(alpha = 0.82f)
                                )
                            )
                        )
                )

                // Top status row inside TV screen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isLive && selectedItem != null) {
                            Text(
                                text = stringResource(R.string.player_live),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(StatusError)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Text(
                            text = stringResource(section.titleRes).uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = GoldBright,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(RoyalMidnight.copy(alpha = 0.72f))
                                .border(1.dp, SilverHairline, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (canSync) {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !isSyncing,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(RoyalMidnight.copy(alpha = 0.72f))
                                .border(1.dp, SilverHairline, CircleShape)
                                .testTag("catalog_refresh_button")
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(color = GoldPrimary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.action_refresh), tint = GoldPrimary)
                            }
                        }
                    }
                }

                // Center Play Icon Overlay on TV Screen
                if (selectedItem != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(GoldPrimary.copy(alpha = 0.9f))
                            .border(2.dp, RoyalMidnight, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.action_watch_now),
                            tint = RoyalMidnight,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            // Selected Item Metadata Panel beneath TV Screen
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = selectedItem?.title ?: stringResource(section.titleRes),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = SilverBright,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = bouquetLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = EmeraldBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    selectedItem?.languageTag?.takeIf { it.isNotBlank() }?.let { lang ->
                        Text(
                            text = lang,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = RoyalMidnight,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(SilverBright)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    selectedItem?.year?.let { yr ->
                        Text(
                            text = yr.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = GoldBright
                        )
                    }
                }
                Text(
                    text = subscriptionName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (selectedItem != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onOpenPlayer(selectedItem) },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .tvFocusRing(RoundedCornerShape(999.dp))
                            .testTag("catalog_hero_watch_now_button")
                    ) {
                        Icon(Icons.Rounded.Fullscreen, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_watch_now), fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Surface(
                        color = RoyalSurfaceElevated,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(48.dp)
                            .border(1.dp, SilverHairline, CircleShape)
                            .tvFocusRing(CircleShape)
                            .clickable { onToggleFavorite(selectedItem) }
                            .testTag("catalog_hero_fav_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (selectedItem.isFavorite) Icons.Rounded.Check else Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.filter_favorites),
                                tint = if (selectedItem.isFavorite) EmeraldBright else SilverBright
                            )
                        }
                    }
                    if (isLive && onOpenEpgGuide != null) {
                        Surface(
                            color = RoyalSurfaceElevated,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .border(1.dp, GoldPrimary.copy(alpha = 0.55f), CircleShape)
                                .tvFocusRing(CircleShape)
                                .clickable { onOpenEpgGuide(selectedItem) }
                                .testTag("catalog_epg_guide_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = stringResource(R.string.epg_button_guide),
                                    tint = GoldBright
                                )
                            }
                        }
                    }
                }

                if (isLive && previewEpg != null && previewEpg.hasData) {
                    val nowMs = System.currentTimeMillis()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(RoyalMidnight.copy(alpha = 0.72f))
                            .border(1.dp, GoldPrimary.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
                            .clickable(enabled = onOpenEpgGuide != null) {
                                onOpenEpgGuide?.invoke(selectedItem)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("catalog_preview_epg_card"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        previewEpg.now?.let { nowProg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.epg_now_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = RoyalMidnight,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(GoldPrimary)
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                                Text(
                                    text = nowProg.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SilverBright,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            LinearProgressIndicator(
                                progress = { nowProg.progressAt(nowMs) },
                                color = EmeraldBright,
                                trackColor = RoyalSurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                        }
                        previewEpg.next?.let { nextProg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.epg_next_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldBright
                                )
                                Text(
                                    text = nextProg.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SilverPrimary.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Visible horizontal row of Bouquets / Categories placed across the top of CatalogScreen so
 * both Android TV remotes (D-pad Left/Right) and phone users can immediately see and pick any bouquet.
 */
@Composable
internal fun BouquetsHorizontalBar(
    bouquets: List<BouquetOption>,
    selectedKey: String,
    contentLayoutDirection: LayoutDirection,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(RoyalDeep.copy(alpha = 0.70f), EmeraldAbyss.copy(alpha = 0.66f))
                    )
                )
                .border(1.dp, GoldPrimary.copy(alpha = 0.38f), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("bouquets_horizontal_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(end = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .height(18.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(GoldPrimary)
                )
                Text(
                    text = stringResource(R.string.bouquets_row_label),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = GoldBright,
                    maxLines = 1
                )
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(bouquets, key = { it.key }) { option ->
                    val selected = option.key == selectedKey
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) {
                                    Brush.horizontalGradient(listOf(GoldPrimary, GoldBright))
                                } else {
                                    Brush.horizontalGradient(
                                        listOf(RoyalSurface.copy(alpha = 0.78f), EmeraldDeep.copy(alpha = 0.56f))
                                    )
                                }
                            )
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) GoldBright else SilverHairline,
                                shape = RoundedCornerShape(999.dp)
                            )
                            .tvFocusRing(RoundedCornerShape(999.dp))
                            .minimumInteractiveComponentSize()
                            .clickable { onSelect(option.key) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("bouquet_chip_${option.key.take(16).lowercase().replace(' ', '_')}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) RoyalMidnight else SilverBright,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = option.count.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) GoldPrimary else EmeraldBright,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) RoyalMidnight else RoyalMidnight.copy(alpha = 0.72f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Vertical column of Bouquets / Categories.
 */
@Composable
internal fun BouquetVerticalColumn(
    bouquets: List<BouquetOption>,
    selectedKey: String,
    contentLayoutDirection: LayoutDirection,
    bottomPaddingDp: Int,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(RoyalDeep.copy(alpha = 0.68f), EmeraldAbyss.copy(alpha = 0.62f))
                    )
                )
                .border(1.dp, SilverHairline, RoundedCornerShape(20.dp))
                .padding(8.dp)
                .testTag("bouquet_vertical_column")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(GoldPrimary)
                )
                Text(
                    text = stringResource(R.string.live_bouquets_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = GoldBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomPaddingDp.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(bouquets, key = { it.key }) { option ->
                    val selected = option.key == selectedKey
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) {
                                    Brush.horizontalGradient(listOf(GoldPrimary, GoldBright))
                                } else {
                                    Brush.horizontalGradient(listOf(RoyalSurface.copy(alpha = 0.65f), EmeraldDeep.copy(alpha = 0.45f)))
                                }
                            )
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) GoldBright else SilverHairline,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .tvFocusRing(RoundedCornerShape(14.dp))
                            .clickable { onSelect(option.key) }
                            .padding(horizontal = 10.dp, vertical = 12.dp)
                            .testTag("bouquet_row_${option.key.take(16).lowercase().replace(' ', '_')}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) RoyalMidnight else SilverBright,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = option.count.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) GoldPrimary else EmeraldBright,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) RoyalMidnight else RoyalMidnight.copy(alpha = 0.72f))
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Vertical column of Channels / Movies / Series inside the currently selected Bouquet.
 */
@Composable
internal fun ItemsVerticalColumn(
    items: List<MediaItemUi>,
    selectedItemId: String?,
    bouquetLabel: String,
    totalCount: Int = items.size,
    contentLayoutDirection: LayoutDirection,
    bottomPaddingDp: Int,
    isCompact: Boolean = false,
    onPreviewOrPlay: (MediaItemUi) -> Unit,
    onDirectPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    onEditItem: (MediaItemUi, String, String) -> Unit,
    onDeleteItem: (MediaItemUi) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingItem by remember { mutableStateOf<MediaItemUi?>(null) }
    var deletingItem by remember { mutableStateOf<MediaItemUi?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editUrl by remember { mutableStateOf("") }
    CompositionLocalProvider(LocalLayoutDirection provides contentLayoutDirection) {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(RoyalDeep.copy(alpha = 0.66f), RoyalMidnight.copy(alpha = 0.68f))
                    )
                )
                .border(1.dp, SilverHairline, RoundedCornerShape(20.dp))
                .padding(8.dp)
                .testTag("items_vertical_column")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(16.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(EmeraldGlow)
                    )
                    Text(
                        text = bouquetLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = SilverBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = totalCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = GoldBright
                )
            }

            LazyColumn(
                contentPadding = PaddingValues(top = 4.dp, bottom = bottomPaddingDp.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(items, key = { _, item -> item.id }) { idx, item ->
                    val isSelected = item.id == selectedItemId
                    val fallbackIcon = when (item.mediaType) {
                        MediaType.LIVE -> Icons.Rounded.LiveTv
                        MediaType.MOVIE -> Icons.Rounded.Movie
                        MediaType.SERIES -> Icons.Rounded.Tv
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isSelected) {
                                    Brush.horizontalGradient(
                                        listOf(RoyalSurfaceElevated, EmeraldSurfaceTint)
                                    )
                                } else {
                                    Brush.horizontalGradient(
                                        listOf(RoyalSurface.copy(alpha = 0.50f), EmeraldDeep.copy(alpha = 0.34f))
                                    )
                                }
                            )
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) GoldPrimary else SilverHairline,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .tvFocusRing(RoundedCornerShape(14.dp))
                            .clickable { onPreviewOrPlay(item) }
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                            .testTag("vertical_item_${item.id.take(8)}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isCompact) {
                            Text(
                                text = (idx + 1).toString().padStart(2, '0'),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) GoldBright else SilverPrimary.copy(alpha = 0.72f),
                                modifier = Modifier.width(24.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(if (isCompact) 38.dp else 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(RoyalMidnight.copy(alpha = 0.85f))
                                .border(1.dp, if (isSelected) GoldPrimary.copy(alpha = 0.65f) else SilverHairline, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (item.logoUrl.isNotBlank()) {
                                AsyncImage(
                                    model = item.logoUrl,
                                    contentDescription = item.title,
                                    contentScale = if (item.mediaType == MediaType.LIVE) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(if (item.mediaType == MediaType.LIVE) 4.dp else 0.dp)
                                )
                            } else {
                                Icon(fallbackIcon, null, tint = EmeraldBright, modifier = Modifier.size(if (isCompact) 18.dp else 22.dp))
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = if (isCompact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) GoldBright else SilverBright,
                                maxLines = if (isCompact) 2 else 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                if (item.mediaType == MediaType.LIVE) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldGlow)
                                    )
                                }
                                Text(
                                    text = buildString {
                                        if (isCompact) append("${(idx + 1).toString().padStart(2, '0')} · ")
                                        append(item.languageTag)
                                        item.year?.let { append(" · $it") }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) EmeraldBright else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                                if (isCompact && item.isFavorite) {
                                    Icon(
                                        imageVector = Icons.Rounded.Favorite,
                                        contentDescription = null,
                                        tint = GoldBright,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                        if (!isCompact) {
                            IconButton(onClick = { onToggleFavorite(item) }) {
                                Icon(
                                    imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = item.title,
                                    tint = if (item.isFavorite) GoldBright else SilverPrimary.copy(alpha = 0.72f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = { onDirectPlay(item) }) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.action_watch_now),
                                    tint = if (isSelected) GoldBright else EmeraldBright,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        IconButton(onClick = {
                            editingItem = item
                            editTitle = item.title
                            editUrl = item.streamUrl
                        }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit channel", tint = GoldBright, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { deletingItem = item }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete channel", tint = StatusError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    editingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Edit channel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Channel name") }, singleLine = true)
                    OutlinedTextField(value = editUrl, onValueChange = { editUrl = it }, label = { Text("Stream URL") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onEditItem(item, editTitle, editUrl)
                    editingItem = null
                }, enabled = editTitle.isNotBlank() && editUrl.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingItem = null }) { Text("Cancel") } }
        )
    }
    deletingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = { Text("Delete channel?") },
            text = { Text("Remove ${item.title} from this subscription?") },
            confirmButton = {
                TextButton(onClick = { onDeleteItem(item); deletingItem = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingItem = null }) { Text("Cancel") } }
        )
    }
}

private val EmeraldSurfaceTint = EmeraldDeep.copy(alpha = 0.85f)
