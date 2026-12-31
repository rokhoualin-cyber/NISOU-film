package com.example.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.AppSection
import com.example.core.model.BuiltInSubscription
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.SubscriptionStatus
import com.example.core.model.SubscriptionSummary
import com.example.ui.components.BroadcastChannelStrip
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MediaTileCard
import com.example.ui.components.MoviePosterCard
import com.example.ui.components.SectionTitleRow
import com.example.core.model.formatDetailDuration
import com.example.ui.components.StatusPill
import com.example.ui.components.tvFocusRing
import com.example.ui.theme.EmeraldAbyss
import com.example.ui.theme.EmeraldBright
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.RoyalDeep
import com.example.ui.theme.RoyalHighlight
import com.example.ui.theme.RoyalMidnight
import com.example.ui.theme.RoyalSurface
import com.example.ui.theme.SilverBright
import com.example.ui.theme.SilverHairline
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import kotlinx.coroutines.delay

private data class HeroSlide(
    val backdropRes: Int,
    val badge: String,
    val targetSection: AppSection,
    val accent: Color,
    val item: MediaItemUi? = null
)

@Composable
fun HomeScreen(
    activeSubscription: SubscriptionSummary?,
    continueWatching: List<MediaItemUi>,
    favorites: List<MediaItemUi>,
    livePreview: List<MediaItemUi>,
    isSyncing: Boolean,
    onNavigate: (AppSection) -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    onSyncLive: () -> Unit,
    movies: List<MediaItemUi> = emptyList(),
    series: List<MediaItemUi> = emptyList(),
    recommendations: List<MediaItemUi> = emptyList(),
    listState: LazyListState = rememberLazyListState()
) {
    val editorialSlides = remember {
        listOf(
            HeroSlide(R.drawable.img_royal_hero, "4K / 8K ROYAL CINEMA", AppSection.CINEMA, GoldPrimary),
            HeroSlide(R.drawable.img_emerald_cinema, "HDR10 · DOLBY READY", AppSection.MOVIES, EmeraldGlow),
            HeroSlide(R.drawable.img_royal_arena, "LIVE ARENA BROADCAST", AppSection.SPORTS, RoyalHighlight)
        )
    }
    // Real featured titles from the user's library rotate in the hero banner; editorial artwork
    // is only used while the catalog is still empty (e.g. first sync or no subscription).
    val featuredSlides = remember(continueWatching, favorites, movies, series, livePreview) {
        val pool = (continueWatching + favorites + series + movies + livePreview)
            .distinctBy { it.id }
            .take(5)
        pool.map { item ->
            val (res, accent, section) = when (item.mediaType) {
                MediaType.MOVIE -> Triple(R.drawable.img_emerald_cinema, GoldPrimary, AppSection.MOVIES)
                MediaType.SERIES -> Triple(R.drawable.img_royal_hero, GoldBright, AppSection.SERIES)
                MediaType.LIVE -> Triple(R.drawable.img_royal_arena, RoyalHighlight, AppSection.LIVE_TV)
            }
            HeroSlide(res, item.mediaType.name, section, accent, item)
        }
    }
    val slides = if (featuredSlides.isNotEmpty()) featuredSlides else editorialSlides
    var slideIndex by remember { mutableIntStateOf(0) }

    LaunchedEffect(slides.size) {
        if (slideIndex > slides.lastIndex) slideIndex = 0
    }
    LaunchedEffect(slides.size) {
        if (slides.size <= 1) return@LaunchedEffect
        while (true) {
            delay(6000L)
            slideIndex = (slideIndex + 1) % slides.size
        }
    }

    val kenBurns = rememberInfiniteTransition(label = "hero_ken_burns")
    val zoom by kenBurns.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "zoom"
    )

    val activeSlide = slides[slideIndex.coerceIn(0, slides.lastIndex)]
    val featuredItem = activeSlide.item
    val featuredResumeFraction = featuredItem?.let { item ->
        if (item.mediaType != MediaType.LIVE && item.resumePositionMs > 2_000L && item.durationMs > 0L) {
            (item.resumePositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
    } ?: 0f

    val editorialPortals = remember {
        listOf(
            Triple(AppSection.LIVE_TV, R.drawable.img_royal_arena, RoyalSurface),
            Triple(AppSection.MOVIES, R.drawable.img_emerald_cinema, EmeraldDeep),
            Triple(AppSection.SERIES, R.drawable.img_royal_hero, RoyalDeep),
            Triple(AppSection.SPORTS, R.drawable.img_royal_arena, EmeraldAbyss),
            Triple(AppSection.CINEMA, R.drawable.img_royal_hero, RoyalSurface),
            Triple(AppSection.DOCUMENTARIES, R.drawable.img_emerald_cinema, EmeraldDeep),
            Triple(AppSection.ARABIC, R.drawable.img_royal_hero, RoyalDeep),
            Triple(AppSection.FRENCH, R.drawable.img_emerald_cinema, RoyalSurface),
            Triple(AppSection.KIDS, R.drawable.img_royal_arena, EmeraldDeep),
            Triple(AppSection.INTERNATIONAL, R.drawable.img_royal_hero, RoyalMidnight)
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen"),
        contentPadding = PaddingValues(bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp)
    ) {
        // FULL-BLEED ANIMATED CINEMATIC HERO STAGE
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp)
            ) {
                Crossfade(targetState = activeSlide, animationSpec = tween(900), label = "hero_bg") { slide ->
                    val previewPainter = if (LocalInspectionMode.current) painterResource(slide.backdropRes) else null
                    val model: Any = slide.item?.logoUrl?.takeIf { it.isNotBlank() }
                        ?: slide.backdropRes
                    AsyncImage(
                        model = model,
                        contentDescription = "NISOU4K Featured Backdrop",
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                            }
                    )
                }

                // Deep Royal Blue -> Emerald cinema vignette
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    RoyalMidnight.copy(alpha = 0.55f),
                                    Color.Transparent,
                                    RoyalDeep.copy(alpha = 0.85f),
                                    RoyalMidnight
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    RoyalMidnight.copy(alpha = 0.90f),
                                    RoyalMidnight.copy(alpha = 0.42f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top floating telemetry bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val (dotColor, statusText) = when (activeSubscription?.status) {
                            SubscriptionStatus.CONNECTED -> StatusConnected to stringResource(R.string.sub_status_connected)
                            SubscriptionStatus.ERROR -> when (activeSubscription.lastErrorCode) {
                                "DNS_ERROR" -> StatusError to stringResource(R.string.sub_status_dns_error)
                                "CONNECT_TIMEOUT", "SOCKET_TIMEOUT", "TIMEOUT" -> StatusWarning to stringResource(R.string.sub_status_timeout)
                                else -> StatusError to stringResource(R.string.sub_status_error)
                            }
                            SubscriptionStatus.TESTING -> StatusWarning to stringResource(R.string.sub_status_testing)
                            SubscriptionStatus.IDLE -> StatusWarning to stringResource(R.string.sub_status_idle)
                            null -> GoldPrimary to stringResource(R.string.empty_no_subscription_title)
                        }
                        StatusPill(label = statusText, dotColor = dotColor)

                        Surface(
                            color = RoyalMidnight.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .border(1.dp, SilverHairline, RoundedCornerShape(999.dp))
                                .tvFocusRing(RoundedCornerShape(999.dp))
                                .clickable { onNavigate(AppSection.SEARCH) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Search, null, tint = GoldPrimary, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.sec_search), color = SilverBright, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }

                    // Bottom Hero Editorial Block
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = when (featuredItem?.mediaType) {
                                    MediaType.MOVIE -> stringResource(R.string.sec_movies).uppercase()
                                    MediaType.SERIES -> stringResource(R.string.sec_series).uppercase()
                                    MediaType.LIVE -> stringResource(R.string.sec_live_tv).uppercase()
                                    null -> activeSlide.badge
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = RoyalMidnight,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(activeSlide.accent)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            if (activeSubscription != null) {
                                Text(
                                    text = if (BuiltInSubscription.isBuiltIn(activeSubscription)) {
                                        BuiltInSubscription.NAME
                                    } else {
                                        "${activeSubscription.type.label} · ${activeSubscription.redactedHost}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SilverBright.copy(alpha = 0.9f)
                                )
                            }
                        }

                        Text(
                            text = featuredItem?.title ?: stringResource(activeSlide.targetSection.titleRes),
                            style = MaterialTheme.typography.displayLarge,
                            color = SilverBright,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = if (featuredItem != null) {
                                val primaryMeta = featuredItem.category.ifBlank { featuredItem.sectionTag }
                                val durationMeta = if (featuredItem.mediaType != MediaType.LIVE && featuredItem.durationMs > 0L) {
                                    " · ${formatDetailDuration(featuredItem.durationMs)}"
                                } else ""
                                "$primaryMeta · ${featuredItem.languageTag}" +
                                    (featuredItem.year?.let { " · $it" }.orEmpty()) + durationMeta
                            } else if (activeSubscription != null) {
                                val totalLoaded = activeSubscription.liveCount + activeSubscription.movieCount + activeSubscription.seriesCount
                                if (activeSubscription.status == SubscriptionStatus.ERROR && totalLoaded == 0) {
                                    if (BuiltInSubscription.isBuiltIn(activeSubscription)) {
                                        stringResource(R.string.sub_not_loaded)
                                    } else {
                                        activeSubscription.lastErrorMessage ?: stringResource(R.string.sub_not_loaded)
                                    }
                                } else if (totalLoaded == 0) {
                                    stringResource(R.string.sub_not_loaded)
                                } else {
                                    "${activeSubscription.liveCount} Live · ${activeSubscription.movieCount} Movies · ${activeSubscription.seriesCount} Series"
                                }
                            } else {
                                stringResource(R.string.empty_no_subscription_desc)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.88f)
                        )

                        if (featuredResumeFraction > 0f) {
                            LinearProgressIndicator(
                                progress = { featuredResumeFraction },
                                color = GoldPrimary,
                                trackColor = SilverHairline.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth(0.62f)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .testTag("home_hero_resume_progress")
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            when {
                                featuredItem != null -> {
                                    Button(
                                        onClick = { onPlay(featuredItem) },
                                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .height(50.dp)
                                            .tvFocusRing(RoundedCornerShape(999.dp))
                                            .testTag("home_hero_play_button")
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(
                                                if (featuredResumeFraction > 0f) R.string.action_resume else R.string.action_play
                                            ),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                activeSubscription == null -> {
                                    Button(
                                        onClick = { onNavigate(AppSection.SUBSCRIPTIONS) },
                                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .height(50.dp)
                                            .tvFocusRing(RoundedCornerShape(999.dp))
                                            .testTag("home_add_subscription_button")
                                    ) {
                                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.action_add_subscription), fontWeight = FontWeight.Bold)
                                    }
                                }
                                else -> {
                                    Button(
                                        onClick = onSyncLive,
                                        enabled = !isSyncing,
                                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = RoyalMidnight),
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .height(50.dp)
                                            .tvFocusRing(RoundedCornerShape(999.dp))
                                            .testTag("home_sync_live_button")
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isSyncing) "Syncing…" else stringResource(R.string.action_refresh))
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = { onNavigate(AppSection.SMART_HUB) },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .height(50.dp)
                                    .tvFocusRing(RoundedCornerShape(999.dp), unfocusedBorder = SilverHairline)
                                    .testTag("home_smart_hub_button")
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = EmeraldBright, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.sec_smart_hub), color = SilverBright)
                            }
                        }

                        // Slide indicator dots
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            slides.forEachIndexed { idx, _ ->
                                val active = idx == slideIndex
                                Box(
                                    modifier = Modifier
                                        .height(5.dp)
                                        .width(if (active) 26.dp else 8.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) GoldPrimary else SilverHairline)
                                        .clickable { slideIndex = idx }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Atmospheric Category / Discover Cards (inspired by cinema gallery mosaic)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitleRow(
                    title = stringResource(R.string.home_discover_title),
                    subtitle = "NISOU4K",
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(editorialPortals) { (section, imgRes, tint) ->
                        val preview = if (LocalInspectionMode.current) painterResource(imgRes) else null
                        Box(
                            modifier = Modifier
                                .width(146.dp)
                                .height(178.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .tvFocusRing(RoundedCornerShape(18.dp), unfocusedBorder = SilverHairline)
                                .clickable { onNavigate(section) }
                                .testTag("quick_cat_${section.route}")
                        ) {
                            AsyncImage(
                                model = imgRes,
                                contentDescription = stringResource(section.titleRes),
                                placeholder = preview,
                                error = preview,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                tint.copy(alpha = 0.25f),
                                                RoyalMidnight.copy(alpha = 0.45f),
                                                RoyalMidnight.copy(alpha = 0.94f)
                                            )
                                        )
                                    )
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(12.dp)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(RoyalMidnight.copy(alpha = 0.7f))
                                    .border(1.dp, GoldPrimary.copy(alpha = 0.55f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(section.icon, null, tint = GoldBright, modifier = Modifier.size(18.dp))
                            }
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(24.dp)
                                        .height(2.5.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(GoldPrimary)
                                )
                                Text(
                                    text = stringResource(section.titleRes).uppercase(),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SilverBright,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Honest Empty State or Real Content Rails
        if (activeSubscription == null) {
            item {
                EmptyStatePanel(
                    title = stringResource(R.string.empty_no_subscription_title),
                    description = stringResource(R.string.empty_no_subscription_desc),
                    actionLabel = stringResource(R.string.action_open_subscriptions),
                    onAction = { onNavigate(AppSection.SUBSCRIPTIONS) },
                    artworkRes = R.drawable.img_emerald_cinema
                )
            }
        } else {
            if (continueWatching.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitleRow(
                            title = stringResource(R.string.sec_continue),
                            trailingAction = {
                                TextButton(onClick = { onNavigate(AppSection.CONTINUE_WATCHING) }) {
                                    Text(stringResource(R.string.action_resume), color = GoldPrimary)
                                }
                            },
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(continueWatching, key = { it.id }) { item ->
                                MediaTileCard(item, onPlay, onToggleFavorite, Modifier.width(260.dp))
                            }
                        }
                    }
                }
            }

            if (recommendations.isNotEmpty()) {
                item {
                    HomePosterRail(
                        title = stringResource(R.string.home_recommended_row),
                        items = recommendations,
                        seeAllLabel = stringResource(R.string.action_view_all),
                        onSeeAll = { onNavigate(AppSection.SMART_HUB) },
                        onPlay = onPlay,
                        onToggleFavorite = onToggleFavorite,
                        testTag = "home_recommended_rail"
                    )
                }
            }

            if (movies.isNotEmpty()) {
                item {
                    HomePosterRail(
                        title = stringResource(R.string.home_movies_row),
                        items = movies,
                        seeAllLabel = stringResource(R.string.action_view_all),
                        onSeeAll = { onNavigate(AppSection.MOVIES) },
                        onPlay = onPlay,
                        onToggleFavorite = onToggleFavorite,
                        testTag = "home_movies_rail"
                    )
                }
            }

            if (series.isNotEmpty()) {
                item {
                    HomePosterRail(
                        title = stringResource(R.string.home_series_row),
                        items = series,
                        seeAllLabel = stringResource(R.string.action_view_all),
                        onSeeAll = { onNavigate(AppSection.SERIES) },
                        onPlay = onPlay,
                        onToggleFavorite = onToggleFavorite,
                        testTag = "home_series_rail"
                    )
                }
            }

            if (favorites.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitleRow(
                            title = stringResource(R.string.sec_favorites),
                            trailingAction = {
                                TextButton(onClick = { onNavigate(AppSection.FAVORITES) }) {
                                    Text(stringResource(R.string.sec_favorites), color = GoldPrimary)
                                }
                            },
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(favorites, key = { it.id }) { item ->
                                MoviePosterCard(item, onPlay, onToggleFavorite, Modifier.width(148.dp))
                            }
                        }
                    }
                }
            }

            if (livePreview.isNotEmpty()) {
                item {
                    SectionTitleRow(
                        title = stringResource(R.string.sec_live_tv),
                        trailingAction = {
                            TextButton(onClick = { onNavigate(AppSection.LIVE_TV) }) {
                                Text(stringResource(R.string.sec_live_tv), color = EmeraldBright)
                            }
                        },
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                itemsIndexed(livePreview.take(6), key = { _, item -> item.id }) { index, item ->
                    BroadcastChannelStrip(
                        channelNumber = index + 1,
                        item = item,
                        onPlay = onPlay,
                        onToggleFavorite = onToggleFavorite,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            } else {
                item {
                    EmptyStatePanel(
                        title = stringResource(R.string.empty_section_title),
                        description = stringResource(R.string.empty_section_desc),
                        actionLabel = stringResource(R.string.action_refresh),
                        onAction = onSyncLive,
                        artworkRes = R.drawable.img_royal_arena
                    )
                }
            }
        }
    }
}

/**
 * Compact cinematic horizontal rail used by the Home screen for recommendations, movies and
 * series. Renders posters only for the visible viewport (LazyRow) and keeps TV focus moving
 * predictably along the row.
 */
@Composable
private fun HomePosterRail(
    title: String,
    items: List<MediaItemUi>,
    seeAllLabel: String,
    onSeeAll: () -> Unit,
    onPlay: (MediaItemUi) -> Unit,
    onToggleFavorite: (MediaItemUi) -> Unit,
    testTag: String
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.testTag(testTag)
    ) {
        SectionTitleRow(
            title = title,
            trailingAction = {
                TextButton(onClick = onSeeAll) {
                    Text(seeAllLabel, color = GoldPrimary, fontWeight = FontWeight.SemiBold)
                }
            },
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items, key = { it.id }) { item ->
                MoviePosterCard(
                    item = item,
                    onPlay = onPlay,
                    onToggleFavorite = onToggleFavorite,
                    modifier = Modifier.width(138.dp)
                )
            }
        }
    }
}
