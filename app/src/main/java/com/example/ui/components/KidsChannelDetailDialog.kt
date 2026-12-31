package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.core.kids.KidsAccessType
import com.example.core.kids.KidsChannelCardUi
import com.example.core.kids.KidsChannelSourceUi
import com.example.core.kids.KidsEpgInfo
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.RoyalSurfaceElevated
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Detail & multi-source picker modal for a NISOU KIDS channel.
 *
 * - Displays logo, title, language, region, access badge (FTA / Subscription / Global Guide).
 * - Shows on-demand Xtream EPG (Now / Next) when available.
 * - Lists every matching source across saved Xtream / M3U / Stalker subscriptions.
 * - For unmatched Global Directory entries, honestly explains no stream is saved (zero fake links).
 */
@Composable
fun KidsChannelDetailDialog(
    channel: KidsChannelCardUi,
    sources: List<KidsChannelSourceUi>,
    epgInfo: KidsEpgInfo?,
    isLoadingEpg: Boolean,
    onPlaySource: (KidsChannelSourceUi) -> Unit,
    onToggleFavorite: (KidsChannelCardUi) -> Unit,
    onManageSubscriptions: () -> Unit,
    onDismiss: () -> Unit
) {
    val isPreview = LocalInspectionMode.current
    val fallbackPainter = if (isPreview) painterResource(channel.primaryCategory.artRes) else null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 640.dp)
                .border(1.dp, SilverHairline, RoundedCornerShape(28.dp))
                .testTag("kids_channel_detail_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = Color.Transparent
        ) {
            Column(
                modifier = Modifier
                    .background(
                        Brush.verticalGradient(
                            listOf(RoyalSurfaceElevated, RoyalDeep, RoyalMidnight)
                        )
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header with logo, title, metadata & actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF163567))
                            .border(1.5.dp, Color(0x6638BDF8), RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (channel.logoUrl.isNotBlank()) {
                            AsyncImage(
                                model = channel.logoUrl,
                                contentDescription = channel.displayName,
                                contentScale = ContentScale.Fit,
                                placeholder = fallbackPainter,
                                error = fallbackPainter,
                                modifier = Modifier
                                    .size(60.dp)
                                    .padding(4.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Toys,
                                contentDescription = channel.displayName,
                                tint = GoldBright,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = channel.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            KidsPillBadge(
                                text = channel.languageTag,
                                bg = Color(0x3338BDF8),
                                fg = Color(0xFF7DD3FC)
                            )
                            KidsPillBadge(
                                text = channel.region,
                                bg = Color(0x28FFFFFF),
                                fg = TextSecondary
                            )
                        }
                    }

                    Row {
                        IconButton(
                            onClick = { onToggleFavorite(channel) },
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(RoyalSurface)
                                .testTag("kids_detail_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (channel.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (channel.isFavorite) {
                                    stringResource(R.string.detail_favorite_remove)
                                } else {
                                    stringResource(R.string.detail_favorite_add)
                                },
                                tint = if (channel.isFavorite) Color(0xFFFF6B8A) else TextSecondary
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(RoyalSurface)
                                .testTag("kids_detail_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_close),
                                tint = TextPrimary
                            )
                        }
                    }
                }

                // Status badges row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (channel.hasPlayableSource) {
                        KidsPillBadge(
                            text = stringResource(R.string.kids_badge_playable),
                            bg = EmeraldDeep,
                            fg = EmeraldBright
                        )
                    } else {
                        KidsPillBadge(
                            text = stringResource(R.string.kids_badge_guide),
                            bg = Color(0x33FBBF24),
                            fg = GoldBright
                        )
                    }
                    val accessLabel = when (channel.accessType) {
                        KidsAccessType.FREE_TO_AIR -> stringResource(R.string.kids_badge_fta)
                        KidsAccessType.ENCRYPTED_SUBSCRIPTION -> stringResource(R.string.kids_badge_sub)
                        KidsAccessType.DIRECTORY_GUIDE -> stringResource(R.string.kids_badge_guide)
                    }
                    KidsPillBadge(
                        text = accessLabel,
                        bg = Color(0x28A78BFA),
                        fg = Color(0xFFDDD6FE)
                    )
                    KidsPillBadge(
                        text = stringResource(channel.ageGroup.labelRes),
                        bg = Color(0x33FBBF24),
                        fg = GoldBright
                    )
                    KidsPillBadge(
                        text = stringResource(channel.primaryCategory.labelRes),
                        bg = Color(0x22FFFFFF),
                        fg = TextSecondary
                    )
                }

                // EPG Now / Next section for playable channels
                if (channel.hasPlayableSource) {
                    val cachedNow = channel.epgCurrent
                    val cachedNext = channel.epgNext
                    val nowText = epgInfo?.currentTitle?.takeIf { it.isNotBlank() }?.let { t ->
                        val r = epgInfo.currentTimeRange
                        if (r.isNotBlank()) "$r · $t" else t
                    } ?: cachedNow
                    val nextText = epgInfo?.nextTitle?.takeIf { it.isNotBlank() }?.let { t ->
                        val r = epgInfo.nextTimeRange
                        if (r.isNotBlank()) "$r · $t" else t
                    } ?: cachedNext

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = RoyalSurface.copy(alpha = 0.72f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, SilverHairline, RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "EPG",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF7DD3FC)
                                )
                                if (isLoadingEpg) {
                                    Spacer(Modifier.width(4.dp))
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = GoldPrimary
                                    )
                                    Text(
                                        text = stringResource(R.string.kids_epg_loading),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            if (!nowText.isNullOrBlank()) {
                                Text(
                                    text = "${stringResource(R.string.kids_epg_now)}: $nowText",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!nextText.isNullOrBlank()) {
                                Text(
                                    text = "${stringResource(R.string.kids_epg_next)}: $nextText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!isLoadingEpg && nowText.isNullOrBlank() && nextText.isNullOrBlank()) {
                                Text(
                                    text = stringResource(R.string.kids_epg_unavailable),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.kids_sources_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = GoldBright
                    )

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 4.dp)
                    ) {
                        items(sources, key = { it.sourceId }) { src ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = RoyalSurface.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusRing(RoundedCornerShape(16.dp), focusedScale = 1.02f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldDeep),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LiveTv,
                                            contentDescription = null,
                                            tint = EmeraldBright,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = src.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${src.subscriptionName} · ${src.protocolType}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = { onPlaySource(src) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = GoldPrimary,
                                            contentColor = RoyalMidnight
                                        ),
                                        shape = RoundedCornerShape(999.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("kids_play_source_${src.sourceId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(R.string.kids_play_source),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.action_play),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Honest Global Guide card (zero fake streams or DRM bypass)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = RoyalSurface.copy(alpha = 0.78f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, Color(0x44FBBF24), RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = null,
                                    tint = GoldBright
                                )
                                Text(
                                    text = stringResource(R.string.kids_badge_guide),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = GoldBright
                                )
                            }
                            Text(
                                text = stringResource(R.string.kids_guide_only_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                            OutlinedButton(
                                onClick = {
                                    onDismiss()
                                    onManageSubscriptions()
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("kids_guide_manage_subs_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Subscriptions,
                                    contentDescription = null,
                                    tint = GoldBright,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.kids_manage_subs),
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KidsPillBadge(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
