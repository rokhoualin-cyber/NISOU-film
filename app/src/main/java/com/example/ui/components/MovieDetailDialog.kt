package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.core.model.MediaItemUi
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline

@Composable
fun MovieDetailDialog(
    item: MediaItemUi,
    onPlay: () -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    onDismiss: () -> Unit
) {
    val watchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { watchFocusRequester.requestFocus() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = RoyalMidnight,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
                .border(1.dp, GoldPrimary.copy(alpha = 0.55f), RoundedCornerShape(26.dp))
                .testTag("movie_detail_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(RoyalDeep)
                ) {
                    if (item.logoUrl.isNotBlank()) {
                        AsyncImage(
                            model = item.logoUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        RoyalMidnight.copy(alpha = 0.18f),
                                        RoyalDeep.copy(alpha = 0.58f),
                                        RoyalMidnight
                                    )
                                )
                            )
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(14.dp)
                            .clip(CircleShape)
                            .background(RoyalMidnight.copy(alpha = 0.78f))
                            .border(1.dp, SilverHairline, CircleShape)
                            .tvFocusRing(CircleShape)
                            .testTag("movie_detail_close_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = SilverBright)
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 26.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "NISOU ORIGINALS  ·  FEATURED FILM",
                            style = MaterialTheme.typography.labelSmall,
                            color = GoldBright,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.headlineLarge,
                            color = SilverBright,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item.year?.let {
                                Text(it.toString(), color = SilverBright, style = MaterialTheme.typography.labelMedium)
                            }
                            Text("•", color = GoldPrimary)
                            Text(
                                item.category.ifBlank { "MOVIE" },
                                color = GoldBright,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                            if (item.languageTag.isNotBlank()) {
                                Text("•", color = GoldPrimary)
                                Text(item.languageTag, color = SilverBright, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(RoyalMidnight, RoyalSurface.copy(alpha = 0.92f)))
                        )
                        .padding(horizontal = 26.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "READY TO WATCH",
                        color = GoldBright,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Open this title in the NISOU4K player. Playback uses the selected subscription source.",
                        color = SilverBright.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { onToggleFavorite(item) },
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(RoyalSurface)
                                .border(1.dp, GoldPrimary.copy(alpha = 0.6f), CircleShape)
                                .tvFocusRing(CircleShape)
                                .testTag("movie_detail_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (item.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Toggle favorite",
                                tint = if (item.isFavorite) GoldBright else SilverBright
                            )
                        }
                        Button(
                            onClick = onPlay,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldPrimary,
                                contentColor = RoyalMidnight
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(watchFocusRequester)
                                .height(54.dp)
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .testTag("movie_detail_watch_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("WATCH NOW", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}
