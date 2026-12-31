package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.example.R
import com.example.core.model.MediaItemUi
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MediaTileCard
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.ObsidianVoid
import com.example.ui.viewmodel.SearchFilters

@Composable
fun SearchScreen(
    filters: SearchFilters,
    results: LazyPagingItems<MediaItemUi>,
    hasActiveSubscription: Boolean,
    onUpdateFilters: ((SearchFilters) -> SearchFilters) -> Unit,
    onRequestVoice: () -> Unit,
    onGoToSubscriptions: () -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit
) {
    val languages = listOf("" to "All", "AR" to "العربية", "FR" to "Français", "EN" to "English")
    val sections = listOf(
        "" to "All",
        "SPORTS" to "Sports",
        "CINEMA" to "Cinema",
        "MOVIES" to "Movies",
        "SERIES" to "Series",
        "KIDS" to "Kids",
        "DOCUMENTARIES" to "Docs"
    )
    val years = listOf(0, 2026, 2025, 2024, 2023, 2022)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("search_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.sec_search),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            // Note: Keyboard does NOT auto-open on Android TV — user explicitly taps/selects input.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = filters.query,
                    onValueChange = { q -> onUpdateFilters { it.copy(query = q) } },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.empty_search_prompt)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = GoldPrimary) },
                    trailingIcon = {
                        if (filters.query.isNotEmpty()) {
                            IconButton(onClick = { onUpdateFilters { it.copy(query = "") } }) {
                                Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.action_clear))
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("search_input_field")
                )
                IconButton(
                    onClick = onRequestVoice,
                    modifier = Modifier
                        .tvFocusRing(RoundedCornerShape(14.dp))
                        .testTag("search_voice_button")
                ) {
                    Icon(
                        Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.action_voice_search),
                        tint = GoldPrimary
                    )
                }
            }

            // Language filter chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(languages) { (code, label) ->
                    FilterChip(
                        selected = filters.langFilter == code,
                        onClick = { onUpdateFilters { it.copy(langFilter = code) } },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GoldPrimary,
                            selectedLabelColor = ObsidianVoid
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
            // Section + Year filter chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sections) { (code, label) ->
                    FilterChip(
                        selected = filters.sectionFilter == code,
                        onClick = { onUpdateFilters { it.copy(sectionFilter = code) } },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GoldPrimary,
                            selectedLabelColor = ObsidianVoid
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
                items(years) { yr ->
                    FilterChip(
                        selected = filters.yearFilter == yr,
                        onClick = { onUpdateFilters { it.copy(yearFilter = yr) } },
                        label = { Text(if (yr == 0) "Any Year" else "$yr") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = GoldPrimary,
                            selectedLabelColor = ObsidianVoid
                        ),
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        if (!hasActiveSubscription) {
            EmptyStatePanel(
                title = stringResource(R.string.empty_no_subscription_title),
                description = stringResource(R.string.empty_no_subscription_desc),
                actionLabel = stringResource(R.string.action_open_subscriptions),
                onAction = onGoToSubscriptions,
                artworkRes = com.example.R.drawable.img_royal_arena
            )
        } else if (results.itemCount == 0 && results.loadState.refresh !is LoadState.Loading) {
            EmptyStatePanel(
                title = stringResource(R.string.empty_section_title),
                description = stringResource(R.string.empty_search_prompt),
                artworkRes = com.example.R.drawable.img_royal_hero
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 185.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(
                    count = results.itemCount,
                    key = results.itemKey { it.id }
                ) { index ->
                    val item = results[index]
                    if (item != null) {
                        MediaTileCard(item = item, onPlay = onPlay, onToggleFavorite = onToggleFavorite)
                    }
                }
                if (results.loadState.append is LoadState.Loading) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "search_append_loading") {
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
    }
}
