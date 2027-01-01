package com.example.core.model

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.ConnectedTv
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.Toys
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

/**
 * All 22 sections of NISOU4K (includes independent NISOU KIDS hub and Free TV channels).
 */
enum class AppSection(
    val route: String,
    @StringRes val titleRes: Int,
    val icon: ImageVector,
    val group: SectionGroup,
    val catalogFilter: String? = null
) {
    HOME("home", R.string.sec_home, Icons.Rounded.Home, SectionGroup.PRIMARY),
    LIVE_TV("live_tv", R.string.sec_live_tv, Icons.Rounded.LiveTv, SectionGroup.PRIMARY, "LIVE_TV"),
    MOVIES("movies", R.string.sec_movies, Icons.Rounded.Movie, SectionGroup.PRIMARY, "MOVIES"),
    SERIES("series", R.string.sec_series, Icons.Rounded.Tv, SectionGroup.PRIMARY, "SERIES"),
    FREE_TV("free_tv", R.string.sec_free_tv, Icons.Rounded.ConnectedTv, SectionGroup.PRIMARY, "FREE_TV"),

    SPORTS("sports", R.string.sec_sports, Icons.Rounded.SportsSoccer, SectionGroup.CATEGORIES, "SPORTS"),
    KIDS("kids", R.string.sec_kids, Icons.Rounded.ChildCare, SectionGroup.CATEGORIES, "KIDS"),
    NISOU_KIDS("nisou_kids", R.string.sec_nisou_kids, Icons.Rounded.Toys, SectionGroup.CATEGORIES, "NISOU_KIDS"),
    DOCUMENTARIES("documentaries", R.string.sec_documentaries, Icons.Rounded.VideoLibrary, SectionGroup.CATEGORIES, "DOCUMENTARIES"),
    CINEMA("cinema", R.string.sec_cinema, Icons.Rounded.Theaters, SectionGroup.CATEGORIES, "CINEMA"),
    INTERNATIONAL("international", R.string.sec_international, Icons.Rounded.Public, SectionGroup.CATEGORIES, "INTERNATIONAL"),
    ARABIC("arabic", R.string.sec_arabic, Icons.Rounded.Translate, SectionGroup.CATEGORIES, "ARABIC"),
    FRENCH("french", R.string.sec_french, Icons.Rounded.Language, SectionGroup.CATEGORIES, "FRENCH"),

    FAVORITES("favorites", R.string.sec_favorites, Icons.Rounded.Favorite, SectionGroup.LIBRARY),
    HISTORY("history", R.string.sec_history, Icons.Rounded.History, SectionGroup.LIBRARY),
    CONTINUE_WATCHING("continue_watching", R.string.sec_continue, Icons.Rounded.PlayCircle, SectionGroup.LIBRARY),
    DOWNLOADS("downloads", R.string.sec_downloads, Icons.Rounded.Download, SectionGroup.LIBRARY),

    SEARCH("search", R.string.sec_search, Icons.Rounded.Search, SectionGroup.SYSTEM),
    SMART_HUB("smart_hub", R.string.sec_smart_hub, Icons.Rounded.AutoAwesome, SectionGroup.SYSTEM),
    SUBSCRIPTIONS("subscriptions", R.string.sec_subscriptions, Icons.Rounded.Subscriptions, SectionGroup.SYSTEM),
    SETTINGS("settings", R.string.sec_settings, Icons.Rounded.Settings, SectionGroup.SYSTEM),
    HELP("help", R.string.sec_help, Icons.AutoMirrored.Rounded.HelpOutline, SectionGroup.SYSTEM);

    companion object {
        fun fromRoute(route: String?): AppSection =
            entries.firstOrNull { it.route == route } ?: HOME
    }
}

enum class SectionGroup { PRIMARY, CATEGORIES, LIBRARY, SYSTEM }
