package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.MediaItemUi
import com.example.core.network.SeriesInfoResult
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline

@Composable
fun SeriesDetailDialog(
    seriesItem: MediaItemUi,
    seriesInfo: SeriesInfoResult?,
    isLoading: Boolean,
    errorMessage: String?,
    onPlayEpisode: (MediaItemUi, List<MediaItemUi>) -> Unit,
    onDismiss: () -> Unit
) {
    val seasonNumbers = remember(seriesInfo) {
        seriesInfo?.seasons?.keys?.toList()?.sorted().orEmpty()
    }
    var selectedSeason by remember(seasonNumbers) {
        mutableIntStateOf(seasonNumbers.firstOrNull() ?: 1)
    }
    val episodes = seriesInfo?.seasons?.get(selectedSeason).orEmpty()
    val backdropModel: Any = seriesInfo?.coverUrl?.takeIf { it.isNotBlank() }
        ?: seriesItem.logoUrl.takeIf { it.isNotBlank() }
        ?: R.drawable.img_royal_hero
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_royal_hero) else null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = RoyalMidnight,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
                .border(1.dp, GoldPrimary.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                .testTag("series_detail_dialog")
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                // Featured Series Hero Backdrop
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                    ) {
                        AsyncImage(
                            model = backdropModel,
                            contentDescription = seriesItem.title,
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            RoyalMidnight.copy(alpha = 0.35f),
                                            RoyalDeep.copy(alpha = 0.72f),
                                            RoyalMidnight
                                        )
                                    )
                                )
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .clip(CircleShape)
                                .background(RoyalMidnight.copy(alpha = 0.75f))
                                .border(1.dp, SilverHairline, CircleShape)
                                .tvFocusRing(CircleShape)
                                .testTag("series_detail_close_button")
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close), tint = SilverBright)
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = seriesItem.category.ifBlank { "SERIES" }.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = RoyalMidnight,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(GoldPrimary)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                                seriesInfo?.rating?.takeIf { it.isNotBlank() && it != "0" }?.let { rating ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(RoyalSurface.copy(alpha = 0.85f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Icon(Icons.Rounded.Star, null, tint = GoldBright, modifier = Modifier.size(13.dp))
                                        Text(rating, style = MaterialTheme.typography.labelSmall, color = SilverBright)
                                    }
                                }
                                seriesItem.year?.let { yr ->
                                    Text(
                                        text = yr.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SilverBright.copy(alpha = 0.85f)
                                    )
                                }
                            }

                            Text(
                                text = seriesInfo?.title?.ifBlank { seriesItem.title } ?: seriesItem.title,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = SilverBright,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            seriesInfo?.plot?.takeIf { it.isNotBlank() }?.let { plot ->
                                Text(
                                    text = plot,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SilverBright.copy(alpha = 0.82f),
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Primary hero action: continue the episode in progress or start the first one.
                if (!isLoading && episodes.isNotEmpty()) {
                    item {
                        val resumeEp = episodes.firstOrNull { it.mediaItem.resumePositionMs > 2_000L }
                        val targetEp = resumeEp ?: episodes.first()
                        Button(
                            onClick = {
                                onDismiss()
                                onPlayEpisode(targetEp.mediaItem, episodes.map { it.mediaItem })
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldPrimary,
                                contentColor = RoyalMidnight
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .height(50.dp)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("series_detail_primary_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    if (resumeEp != null) R.string.action_resume else R.string.action_watch_now
                                ) + " · S${targetEp.seasonNumber} E${targetEp.episodeNumber}",
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Loading / Error States
                if (isLoading) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = GoldPrimary)
                            Text(
                                text = stringResource(R.string.series_loading_episodes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverBright
                            )
                        }
                    }
                } else if (seasonNumbers.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = errorMessage ?: stringResource(R.string.series_no_episodes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    onDismiss()
                                    onPlayEpisode(seriesItem, emptyList())
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_watch_now), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    // Seasons Selector Row
                    item {
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.series_seasons_label),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = GoldBright
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(seasonNumbers) { sNum ->
                                    val selected = sNum == selectedSeason
                                    val epCount = seriesInfo?.seasons?.get(sNum)?.size ?: 0
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedSeason = sNum },
                                        label = {
                                            Text(
                                                "${stringResource(R.string.series_season_prefix)} $sNum ($epCount)",
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = GoldPrimary,
                                            selectedLabelColor = RoyalMidnight,
                                            containerColor = RoyalSurface.copy(alpha = 0.7f),
                                            labelColor = SilverBright
                                        ),
                                        modifier = Modifier.testTag("series_season_chip_$sNum")
                                    )
                                }
                            }
                            Text(
                                text = "${stringResource(R.string.series_episodes_label)} (${episodes.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = EmeraldBright,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }

                    // Episodes List (matching S.1 E.1 thumbnail + synopsis cards)
                    items(episodes, key = { it.id }) { ep ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(RoyalSurface.copy(alpha = 0.85f), EmeraldDeep.copy(alpha = 0.45f))
                                    )
                                )
                                .border(1.dp, SilverHairline, RoundedCornerShape(16.dp))
                                .tvFocusRing(RoundedCornerShape(16.dp))
                                .clickable {
                                    onDismiss()
                                    onPlayEpisode(ep.mediaItem, episodes.map { it.mediaItem })
                                }
                                .padding(10.dp)
                                .testTag("series_episode_${ep.seasonNumber}_${ep.episodeNumber}"),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(126.dp)
                                    .height(74.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(RoyalDeep)
                            ) {
                                AsyncImage(
                                    model = ep.thumbnailUrl.ifBlank { R.drawable.img_royal_hero },
                                    contentDescription = ep.title,
                                    placeholder = previewPainter,
                                    error = previewPainter,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(RoyalMidnight.copy(alpha = 0.36f))
                                )
                                Text(
                                    text = "S.${ep.seasonNumber} E.${ep.episodeNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = RoyalMidnight,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(GoldPrimary)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = SilverBright,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(28.dp)
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = ep.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SilverBright,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (ep.durationLabel.isNotBlank()) {
                                    Text(
                                        text = ep.durationLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GoldBright
                                    )
                                }
                                val epResume = ep.mediaItem.resumePositionMs
                                val epDuration = ep.mediaItem.durationMs
                                if (epResume > 2_000L && epDuration > 0L) {
                                    val fraction = (epResume.toFloat() / epDuration.toFloat()).coerceIn(0f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(RoyalMidnight.copy(alpha = 0.6f))
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(fraction)
                                                .height(3.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(GoldPrimary)
                                        )
                                    }
                                }
                                if (ep.plot.isNotBlank()) {
                                    Text(
                                        text = ep.plot,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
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
