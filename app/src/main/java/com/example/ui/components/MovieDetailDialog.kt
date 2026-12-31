package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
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
import com.example.core.network.VodInfoResult
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline

/**
 * Cinematic movie detail sheet inspired by modern streaming apps:
 * full-bleed artwork, story/genre/cast metadata, clear play/resume and favorite actions.
 * All metadata beyond the catalog entry is optional and comes from Xtream `get_vod_info`.
 */
@Composable
fun MovieDetailDialog(
    item: MediaItemUi,
    meta: VodInfoResult?,
    isLoadingMeta: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit
) {
    var isFavorite by remember(item.id) { mutableStateOf(item.isFavorite) }
    val backdropModel: Any = meta?.posterUrl?.takeIf { it.isNotBlank() }
        ?: item.logoUrl.takeIf { it.isNotBlank() }
        ?: R.drawable.img_emerald_cinema
    val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_emerald_cinema) else null
    val watchFocus = remember { FocusRequester() }

    val title = meta?.title?.takeIf { it.isNotBlank() } ?: item.title
    val genre = meta?.genre?.takeIf { it.isNotBlank() } ?: item.category
    val year = meta?.year ?: item.year
    val metaDurationMs = meta?.durationMs ?: 0L
    val durationMs = when {
        metaDurationMs > 0L -> metaDurationMs
        item.durationMs > 0L -> item.durationMs
        else -> 0L
    }
    val rating = meta?.rating?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
    val formatLabel = streamFormatLabel(item.streamUrl)
    val resumeFraction = if (durationMs > 0L && item.resumePositionMs > 2_000L) {
        (item.resumePositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    LaunchedEffect(item.id) {
        runCatching { watchFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(RoyalMidnight)
                .testTag("movie_detail_dialog")
        ) {
            AsyncImage(
                model = backdropModel,
                contentDescription = title,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            // Cinematic scrim: light at the top so the artwork reads, solid at the bottom for legibility.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to RoyalMidnight.copy(alpha = 0.30f),
                            0.42f to RoyalDeep.copy(alpha = 0.72f),
                            0.78f to RoyalMidnight.copy(alpha = 0.96f),
                            1.0f to RoyalMidnight
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.sec_movies).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = GoldBright,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(RoyalMidnight.copy(alpha = 0.55f))
                            .border(1.dp, GoldPrimary.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(RoyalMidnight.copy(alpha = 0.72f))
                            .border(1.dp, SilverHairline, CircleShape)
                            .tvFocusRing(CircleShape)
                            .testTag("movie_detail_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = SilverBright
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 180.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = SilverBright,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("movie_detail_title")
                    )

                    // Metadata chips: genre · year · runtime · stream format · rating
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (genre.isNotBlank()) {
                            DetailChip(text = genre.uppercase(), accent = true)
                        }
                        year?.let { DetailChip(text = it.toString()) }
                        if (durationMs > 0L) {
                            DetailChip(text = formatDetailDuration(durationMs))
                        }
                        if (formatLabel.isNotBlank()) {
                            DetailChip(text = formatLabel)
                        }
                        if (rating != null) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(RoyalSurface.copy(alpha = 0.88f))
                                    .border(1.dp, SilverHairline, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = GoldBright,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = rating,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SilverBright,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (isLoadingMeta) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(
                                color = GoldPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.detail_loading_info),
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverBright.copy(alpha = 0.78f)
                            )
                        }
                    }

                    meta?.plot?.takeIf { it.isNotBlank() }?.let { plot ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.detail_story_label),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = GoldBright
                            )
                            Text(
                                text = plot,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SilverBright.copy(alpha = 0.86f),
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    meta?.cast?.takeIf { it.isNotBlank() }?.let { cast ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.detail_cast_label) + ":",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = GoldBright
                            )
                            Text(
                                text = cast,
                                style = MaterialTheme.typography.bodySmall,
                                color = SilverBright.copy(alpha = 0.82f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (resumeFraction > 0f) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(SilverHairline.copy(alpha = 0.5f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(resumeFraction)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(GoldPrimary)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onPlay,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldPrimary,
                                contentColor = RoyalMidnight
                            ),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .focusRequester(watchFocus)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("movie_detail_watch_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    if (resumeFraction > 0f) R.string.action_resume else R.string.action_watch_now
                                ),
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val next = !isFavorite
                                isFavorite = next
                                onToggleFavorite(item.copy(isFavorite = next))
                            },
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("movie_detail_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                tint = if (isFavorite) GoldBright else SilverBright,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    if (isFavorite) R.string.detail_favorite_remove else R.string.detail_favorite_add
                                ),
                                color = SilverBright,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailChip(text: String, accent: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = if (accent) RoyalMidnight else SilverBright,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (accent) GoldPrimary else RoyalSurface.copy(alpha = 0.88f))
            .border(
                width = 1.dp,
                color = if (accent) GoldBright else SilverHairline,
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 9.dp, vertical = 5.dp)
    )
}

/** Returns a factual container label from the stream URL instead of guessing video resolution. */
internal fun streamFormatLabel(streamUrl: String): String {
    val path = streamUrl.substringBefore('?').substringBefore('#').lowercase()
    return when {
        path.endsWith(".m3u8") -> "HLS"
        path.endsWith(".mpd") -> "DASH"
        path.endsWith(".mp4") || path.endsWith(".m4v") -> "MP4"
        path.endsWith(".mkv") -> "MKV"
        path.endsWith(".ts") -> "MPEG-TS"
        path.endsWith(".avi") -> "AVI"
        else -> ""
    }
}

internal fun formatDetailDuration(durationMs: Long): String {
    val totalMinutes = (durationMs / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
}
