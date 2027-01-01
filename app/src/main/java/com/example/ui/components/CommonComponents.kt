package com.example.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.AppSection
import com.example.core.model.BackdropStyle
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalHighlight
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.SilverPrimary

/**
 * Resolves the curated 16:9 cinematic wallpaper drawable for the selected theme style.
 */
fun backdropStyleDrawable(style: BackdropStyle): Int = when (style) {
    BackdropStyle.OBSIDIAN_GOLD -> R.drawable.img_cinema_bg_royal
    BackdropStyle.MIDNIGHT_SAPPHIRE -> R.drawable.img_cinema_bg_movies
    BackdropStyle.CINEMA_ONYX -> R.drawable.img_cinema_bg_emerald
}

/**
 * Resolves the dynamic full-bleed cinematic wallpaper based on the active section and theme style.
 */
private fun resolveCinemaWallpaper(
    currentSection: AppSection?,
    backdropStyle: BackdropStyle
): Int = when (currentSection) {
    AppSection.SPORTS -> R.drawable.img_cinema_bg_sports
    AppSection.MOVIES,
    AppSection.CINEMA,
    AppSection.SERIES,
    AppSection.DOCUMENTARIES -> R.drawable.img_cinema_bg_movies
    AppSection.NISOU_KIDS,
    AppSection.KIDS -> R.drawable.img_nisou_kids_hero
    AppSection.LIVE_TV,
    AppSection.ARABIC,
    AppSection.FRENCH,
    AppSection.INTERNATIONAL,
    AppSection.FREE_TV -> R.drawable.img_cinema_bg_emerald
    else -> backdropStyleDrawable(backdropStyle)
}

/**
 * Full-bleed living 2027 cinematic wallpaper backdrop with gentle Ken-Burns drift,
 * smooth section crossfades, and luminous royal-sapphire / emerald atmospheric glass tint.
 */
@Composable
fun RoyalAmbientBackdrop(
    currentSection: AppSection? = null,
    backdropStyle: BackdropStyle = BackdropStyle.OBSIDIAN_GOLD,
    modifier: Modifier = Modifier
) {
    val wallpaperRes = resolveCinemaWallpaper(currentSection, backdropStyle)

    Box(modifier = modifier.fillMaxSize()) {
        // Base luminous gradient cached once per size change (zero per-frame allocations)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val baseBrush = Brush.linearGradient(
                        colors = listOf(RoyalMidnight, RoyalDeep, EmeraldAbyss),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                    onDrawBehind { drawRect(brush = baseBrush) }
                }
        )

        // Full-bleed 16:9 modern cinema wallpaper with smooth section crossfade (no 60fps zoom churn)
        Crossfade(
            targetState = wallpaperRes,
            animationSpec = tween(durationMillis = 420),
            label = "cinema_wallpaper_crossfade"
        ) { resId ->
            val previewPainter = if (LocalInspectionMode.current) painterResource(resId) else null
            AsyncImage(
                model = resId,
                contentDescription = null,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Cached luminous atmospheric glass scrim (vivid artwork, crisp contrast, 0% idle GPU churn)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val verticalScrim = Brush.verticalGradient(
                        colors = listOf(
                            RoyalMidnight.copy(alpha = 0.28f),
                            RoyalDeep.copy(alpha = 0.20f),
                            RoyalMidnight.copy(alpha = 0.44f)
                        )
                    )
                    val topCenter = Offset(size.width * 0.22f, size.height * 0.20f)
                    val topGlow = Brush.radialGradient(
                        colors = listOf(RoyalHighlight.copy(alpha = 0.16f), Color.Transparent),
                        center = topCenter,
                        radius = size.maxDimension * 0.55f
                    )
                    val bottomCenter = Offset(size.width * 0.80f, size.height * 0.74f)
                    val bottomGlow = Brush.radialGradient(
                        colors = listOf(EmeraldGlow.copy(alpha = 0.14f), Color.Transparent),
                        center = bottomCenter,
                        radius = size.maxDimension * 0.50f
                    )
                    val goldCenter = Offset(size.width * 0.50f, size.height * 0.16f)
                    val goldGlow = Brush.radialGradient(
                        colors = listOf(GoldPrimary.copy(alpha = 0.10f), Color.Transparent),
                        center = goldCenter,
                        radius = size.maxDimension * 0.42f
                    )
                    onDrawBehind {
                        drawRect(brush = verticalScrim)
                        drawRect(brush = topGlow)
                        drawRect(brush = bottomGlow)
                        drawRect(brush = goldGlow)
                    }
                }
        )
    }
}

@Composable
fun NisouLogoMark(size: Dp = 40.dp) {
    androidx.compose.foundation.Image(
        painter = painterResource(R.drawable.ic_royal_nisou4k),
        contentDescription = "NISOU4K",
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(size)
    )
}

@Composable
fun NisouBrandWordmark(compact: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NisouLogoMark(if (compact) 30.dp else 40.dp)
        Column {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "NISOU",
                        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = SilverBright
                    )
                    Text(
                        text = "4K",
                        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = GoldPrimary
                    )
                }
            }
            if (!compact) {
                Text(
                    text = "ROYAL CINEMA",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldGlow
                )
            }
        }
    }
}

@Composable
fun EmptyStatePanel(
    title: String,
    description: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    artworkRes: Int = R.drawable.img_emerald_cinema,
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) painterResource(artworkRes) else null
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 18.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(RoyalSurface.copy(alpha = 0.58f), EmeraldDeep.copy(alpha = 0.56f))
                )
            )
            .border(1.dp, SilverHairline, RoundedCornerShape(28.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AsyncImage(
                model = artworkRes,
                contentDescription = title,
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .fillMaxWidth(0.8f)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.dp, GoldPrimary.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = SilverBright,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 480.dp)
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GoldPrimary,
                        contentColor = RoyalMidnight
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .tvFocusRing(RoundedCornerShape(999.dp))
                        .testTag("empty_state_action_button")
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun SectionTitleRow(
    title: String,
    subtitle: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.verticalGradient(listOf(GoldBright, EmeraldGlow)))
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = SilverBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        trailingAction?.invoke()
    }
}

@Composable
fun StatusPill(
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = RoyalMidnight.copy(alpha = 0.72f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.border(1.dp, SilverHairline, RoundedCornerShape(999.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = SilverBright,
                maxLines = 1
            )
        }
    }
}

/**
 * Tall 2:3 theater poster card tailored for Movies & Cinema sections.
 */
@Composable
fun MoviePosterCard(
    item: MediaItemUi,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.verticalGradient(listOf(RoyalSurface, EmeraldAbyss))
            )
            .tvFocusRing(RoundedCornerShape(20.dp), unfocusedBorder = SilverHairline)
            .clickable { onPlay(item) }
            .testTag("poster_card_${item.id.take(8)}")
    ) {
        if (item.logoUrl.isNotBlank()) {
            AsyncImage(
                model = item.logoUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Rounded.Movie,
                contentDescription = null,
                tint = GoldPrimary.copy(alpha = 0.55f),
                modifier = Modifier
                    .size(44.dp)
                    .align(Alignment.Center)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Transparent, RoyalMidnight.copy(alpha = 0.82f))
                    )
                )
        )
        // Top badges
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (item.year != null) {
                Text(
                    text = "${item.year}",
                    style = MaterialTheme.typography.labelSmall,
                    color = RoyalMidnight,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(GoldPrimary)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            } else {
                Spacer(Modifier.width(1.dp))
            }
            IconButton(onClick = { onToggleFavorite(item) }) {
                Icon(
                    if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = item.title,
                    tint = if (item.isFavorite) GoldBright else SilverBright,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        // Bottom poster caption
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = SilverBright,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = item.languageTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldBright
                )
                Text("•", color = SilverPrimary.copy(alpha = 0.5f))
                Text(
                    text = item.category.ifBlank { "CINEMA" },
                    style = MaterialTheme.typography.labelSmall,
                    color = SilverPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.resumePositionMs > 0L && item.durationMs > 0L) {
                LinearProgressIndicator(
                    progress = { (item.resumePositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) },
                    color = GoldPrimary,
                    trackColor = SilverHairline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

/**
 * Wide broadcast strip card tailored for Live TV, Sports, International, Arabic & French channels.
 */
@Composable
fun BroadcastChannelStrip(
    channelNumber: Int,
    item: MediaItemUi,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(82.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(RoyalSurface.copy(alpha = 0.66f), EmeraldDeep.copy(alpha = 0.56f))
                )
            )
            .tvFocusRing(RoundedCornerShape(18.dp), focusedScale = 1.018f, unfocusedBorder = SilverHairline)
            .clickable { onPlay(item) }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = channelNumber.toString().padStart(2, '0'),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = GoldPrimary.copy(alpha = 0.9f),
            modifier = Modifier.width(34.dp)
        )
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(RoyalMidnight.copy(alpha = 0.85f))
                .border(1.dp, SilverHairline, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (item.logoUrl.isNotBlank()) {
                AsyncImage(
                    model = item.logoUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Rounded.LiveTv, null, tint = EmeraldBright, modifier = Modifier.size(26.dp))
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(EmeraldGlow)
                )
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = SilverBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "${item.category.ifBlank { "LIVE BROADCAST" }} · ${item.languageTag}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        IconButton(onClick = { onToggleFavorite(item) }) {
            Icon(
                if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = item.title,
                tint = if (item.isFavorite) GoldBright else SilverPrimary
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(GoldPrimary.copy(alpha = 0.16f))
                .border(1.dp, GoldPrimary.copy(alpha = 0.6f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PlayArrow, null, tint = GoldBright, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Sleek channel logo tile card for Live TV bouquet grids, styled strictly in NISOU4K Royal/Emerald/Gold/Silver colors.
 */
@Composable
fun LiveLogoTileCard(
    item: MediaItemUi,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(RoyalSurface.copy(alpha = 0.68f), EmeraldDeep.copy(alpha = 0.58f))
                )
            )
            .tvFocusRing(RoundedCornerShape(18.dp), unfocusedBorder = SilverHairline)
            .clickable { onPlay(item) }
            .padding(10.dp)
            .testTag("live_tile_${item.id.take(8)}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(RoyalMidnight.copy(alpha = 0.85f))
                .border(1.dp, SilverHairline, RoundedCornerShape(14.dp))
        ) {
            if (item.logoUrl.isNotBlank()) {
                AsyncImage(
                    model = item.logoUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp)
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.LiveTv,
                    contentDescription = null,
                    tint = EmeraldBright,
                    modifier = Modifier
                        .size(34.dp)
                        .align(Alignment.Center)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(EmeraldGlow)
            )
            IconButton(
                onClick = { onToggleFavorite(item) },
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Icon(
                    imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = item.title,
                    tint = if (item.isFavorite) GoldBright else SilverPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = SilverBright,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Text(
                text = item.category.ifBlank { item.languageTag },
                style = MaterialTheme.typography.labelSmall,
                color = GoldPrimary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Widescreen 16:9 card used for Series, Home rails, Documentaries, and Continue Watching.
 */
@Composable
fun MediaTileCard(
    item: MediaItemUi,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLive = item.mediaType == MediaType.LIVE
    val fallbackIcon = when (item.mediaType) {
        MediaType.LIVE -> Icons.Rounded.LiveTv
        MediaType.MOVIE -> Icons.Rounded.Movie
        MediaType.SERIES -> Icons.Rounded.Tv
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(RoyalSurface.copy(alpha = 0.66f), EmeraldDeep.copy(alpha = 0.56f))
                )
            )
            .tvFocusRing(shape = RoundedCornerShape(18.dp), unfocusedBorder = SilverHairline)
            .clickable { onPlay(item) }
            .testTag("media_card_${item.id.take(8)}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(RoyalMidnight)
        ) {
            if (item.logoUrl.isNotBlank()) {
                AsyncImage(
                    model = item.logoUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = GoldPrimary.copy(alpha = 0.7f),
                    modifier = Modifier
                        .size(38.dp)
                        .align(Alignment.Center)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, RoyalMidnight.copy(alpha = 0.75f)))
                    )
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (isLive) "LIVE" else item.languageTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isLive) Color.White else RoyalMidnight,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isLive) EmeraldGlow else SilverBright)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            IconButton(
                onClick = { onToggleFavorite(item) },
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Icon(
                    if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = item.title,
                    tint = if (item.isFavorite) GoldBright else SilverBright,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (!isLive && item.resumePositionMs > 0L && item.durationMs > 0L) {
                val pct = (item.resumePositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { pct },
                    color = GoldPrimary,
                    trackColor = SilverHairline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .align(Alignment.BottomCenter)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = SilverBright,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.PlayArrow, null, tint = GoldPrimary, modifier = Modifier.size(14.dp))
                Text(
                    text = buildString {
                        append(item.category.ifBlank { item.sectionTag })
                        if (item.year != null) append(" · ${item.year}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Editorial Magazine Row used for Documentaries, Continue Watching, and Vault History.
 */
@Composable
fun EditorialFeatureRow(
    item: MediaItemUi,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(106.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(EmeraldSurface.copy(alpha = 0.54f), RoyalSurface.copy(alpha = 0.66f))
                )
            )
            .tvFocusRing(RoundedCornerShape(20.dp), focusedScale = 1.018f, unfocusedBorder = SilverHairline)
            .clickable { onPlay(item) }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(16f / 10f)
                .clip(RoundedCornerShape(14.dp))
                .background(RoyalMidnight)
        ) {
            if (item.logoUrl.isNotBlank()) {
                AsyncImage(
                    model = item.logoUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Rounded.Movie, null, tint = GoldPrimary, modifier = Modifier.align(Alignment.Center))
            }
            if (item.resumePositionMs > 0L && item.durationMs > 0L) {
                LinearProgressIndicator(
                    progress = { (item.resumePositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) },
                    color = GoldPrimary,
                    trackColor = SilverHairline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = SilverBright,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${item.category.ifBlank { item.sectionTag }} · ${item.languageTag}${item.year?.let { " · $it" }.orEmpty()}",
                style = MaterialTheme.typography.bodySmall,
                color = EmeraldBright,
                maxLines = 1
            )
        }
        IconButton(onClick = { onToggleFavorite(item) }) {
            Icon(
                if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = item.title,
                tint = if (item.isFavorite) GoldBright else SilverPrimary
            )
        }
    }
}
