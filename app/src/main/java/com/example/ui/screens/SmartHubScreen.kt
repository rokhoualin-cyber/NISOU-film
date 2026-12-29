package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.AppSection
import com.example.core.model.MediaItemUi
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MediaTileCard
import com.example.ui.components.SectionTitleRow
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.CyanOptical
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianOutlineSoft
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid

@Composable
fun SmartHubScreen(
    recommendations: List<MediaItemUi>,
    continueWatching: List<MediaItemUi>,
    history: List<MediaItemUi>,
    hasActiveSubscription: Boolean,
    lastVoiceFeedback: String?,
    onVoiceCommandSubmit: (String) -> Unit,
    onRequestMicVoice: () -> Unit,
    onNavigate: (AppSection) -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit
) {
    val bannerPreview = if (LocalInspectionMode.current) painterResource(R.drawable.img_emerald_cinema) else null
    var commandText by remember { mutableStateOf("") }

    val discoveryShortcuts = listOf(
        AppSection.SPORTS,
        AppSection.CINEMA,
        AppSection.ARABIC,
        AppSection.FRENCH,
        AppSection.DOCUMENTARIES,
        AppSection.KIDS
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("smart_hub_screen"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // Smart Hub Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(26.dp))
            ) {
                AsyncImage(
                    model = R.drawable.img_emerald_cinema,
                    contentDescription = stringResource(R.string.sec_smart_hub),
                    placeholder = bannerPreview,
                    error = bannerPreview,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(ObsidianVoid.copy(alpha = 0.9f), ObsidianVoid.copy(alpha = 0.45f))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(22.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = GoldPrimary, modifier = Modifier.size(22.dp))
                        Text(
                            text = stringResource(R.string.sec_smart_hub),
                            style = MaterialTheme.typography.headlineLarge,
                            color = Color.White
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.smart_hub_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Multilingual Voice & Text Assistant Bar (100% Local, Zero Paid API)
        item {
            Surface(
                color = ObsidianSurface.copy(alpha = 0.9f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = commandText,
                            onValueChange = { commandText = it },
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.voice_hint)) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("smart_hub_command_input")
                        )
                        IconButton(
                            onClick = {
                                if (commandText.isNotBlank()) {
                                    onVoiceCommandSubmit(commandText)
                                    commandText = ""
                                }
                            },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(12.dp))
                        ) {
                            Icon(Icons.Rounded.Send, contentDescription = "Run command", tint = CyanOptical)
                        }
                        Button(
                            onClick = onRequestMicVoice,
                            colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = ObsidianVoid),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .tvFocusRing(RoundedCornerShape(14.dp))
                                .testTag("smart_hub_mic_button")
                        ) {
                            Icon(Icons.Rounded.Mic, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_voice_search))
                        }
                    }
                    if (!lastVoiceFeedback.isNullOrBlank()) {
                        Text(
                            text = lastVoiceFeedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = GoldPrimary
                        )
                    }
                }
            }
        }

        // Quick Discovery Chips
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitleRow(title = stringResource(R.string.smart_hub_filters))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(discoveryShortcuts) { sec ->
                        Surface(
                            color = ObsidianSurface,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .tvFocusRing(RoundedCornerShape(14.dp), unfocusedBorder = ObsidianOutlineSoft)
                                .clickable { onNavigate(sec) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(sec.icon, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                                Text(stringResource(sec.titleRes), color = Color.White, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }

        if (!hasActiveSubscription) {
            item {
                EmptyStatePanel(
                    title = stringResource(R.string.empty_no_subscription_title),
                    description = stringResource(R.string.empty_no_subscription_desc),
                    actionLabel = stringResource(R.string.action_open_subscriptions),
                    onAction = { onNavigate(AppSection.SUBSCRIPTIONS) }
                )
            }
        } else {
            if (continueWatching.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitleRow(title = stringResource(R.string.sec_continue))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(continueWatching, key = { it.id }) { item ->
                                MediaTileCard(item, onPlay, onToggleFavorite, Modifier.width(220.dp))
                            }
                        }
                    }
                }
            }

            if (recommendations.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitleRow(title = stringResource(R.string.smart_hub_recs))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(recommendations, key = { it.id }) { item ->
                                MediaTileCard(item, onPlay, onToggleFavorite, Modifier.width(220.dp))
                            }
                        }
                    }
                }
            } else if (history.isEmpty()) {
                item {
                    EmptyStatePanel(
                        title = stringResource(R.string.empty_section_title),
                        description = stringResource(R.string.empty_history_desc)
                    )
                }
            }
        }
    }
}
