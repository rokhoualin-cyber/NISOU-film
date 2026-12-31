package com.example.core.kids

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.example.R
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType

/**
 * All 15 dynamic internal categories inside NISOU KIDS.
 * Empty categories are automatically hidden in the UI (except ALL).
 */
enum class KidsCategory(
    val key: String,
    @StringRes val labelRes: Int,
    @DrawableRes val artRes: Int,
    val sortOrder: Int
) {
    ALL("ALL", R.string.kids_cat_all, R.drawable.img_nisou_kids_hero, 0),
    CARTOON_CHANNELS("CARTOON_CHANNELS", R.string.kids_cat_cartoon_channels, R.drawable.img_nisou_kids_cartoon, 1),
    KIDS_ENTERTAINMENT("KIDS_ENTERTAINMENT", R.string.kids_cat_entertainment, R.drawable.img_nisou_kids_cartoon, 2),
    PRESCHOOL_BABY("PRESCHOOL_BABY", R.string.kids_cat_preschool_baby, R.drawable.img_nisou_kids_preschool, 3),
    EDUCATIONAL_KIDS("EDUCATIONAL_KIDS", R.string.kids_cat_educational, R.drawable.img_nisou_kids_preschool, 4),
    DISNEY_ANIMATION("DISNEY_ANIMATION", R.string.kids_cat_disney, R.drawable.img_nisou_kids_hero, 5),
    CARTOON_NETWORKS("CARTOON_NETWORKS", R.string.kids_cat_cartoon_networks, R.drawable.img_nisou_kids_cartoon, 6),
    NICKELODEON("NICKELODEON", R.string.kids_cat_nickelodeon, R.drawable.img_nisou_kids_cartoon, 7),
    ANIME_ANIMATION("ANIME_ANIMATION", R.string.kids_cat_anime, R.drawable.img_nisou_kids_anime, 8),
    ARABIC_KIDS("ARABIC_KIDS", R.string.kids_cat_arabic, R.drawable.img_nisou_kids_hero, 9),
    FRENCH_KIDS("FRENCH_KIDS", R.string.kids_cat_french, R.drawable.img_nisou_kids_cartoon, 10),
    ENGLISH_KIDS("ENGLISH_KIDS", R.string.kids_cat_english, R.drawable.img_nisou_kids_preschool, 11),
    INTERNATIONAL_KIDS("INTERNATIONAL_KIDS", R.string.kids_cat_international, R.drawable.img_nisou_kids_hero, 12),
    KIDS_MUSIC_SHOWS("KIDS_MUSIC_SHOWS", R.string.kids_cat_music_shows, R.drawable.img_nisou_kids_preschool, 13),
    KIDS_MOVIES_SPECIALS("KIDS_MOVIES_SPECIALS", R.string.kids_cat_movies_specials, R.drawable.img_nisou_kids_anime, 14);

    companion object {
        fun fromKey(key: String?): KidsCategory =
            entries.firstOrNull { it.key == key } ?: ALL
    }
}

enum class KidsAccessType(val code: String) {
    /** Generally broadcast free-to-air in its home market (still played only via an authorized/saved URL). */
    FREE_TO_AIR("FTA"),
    /** Pay-TV / encrypted network — requires a valid user-owned IPTV subscription source. */
    ENCRYPTED_SUBSCRIPTION("SUB"),
    /** Reference entry in the global kids guide when no saved subscription currently carries it. */
    DIRECTORY_GUIDE("GUIDE");

    companion object {
        fun fromCode(code: String?): KidsAccessType =
            entries.firstOrNull { it.code == code } ?: ENCRYPTED_SUBSCRIPTION
    }
}

enum class KidsFilterMode {
    ALL,
    PLAYABLE_ONLY,
    GLOBAL_GUIDE
}

enum class KidsAgeGroup(val code: String, @StringRes val labelRes: Int) {
    PRESCHOOL_2_5("PRESCHOOL_2_5", R.string.kids_age_preschool),
    KIDS_6_9("KIDS_6_9", R.string.kids_age_kids),
    YOUTH_10_PLUS("YOUTH_10_PLUS", R.string.kids_age_youth),
    ALL_AGES("ALL_AGES", R.string.kids_age_all);

    companion object {
        fun fromCode(code: String?): KidsAgeGroup =
            entries.firstOrNull { it.code == code } ?: ALL_AGES
    }
}

data class KidsDirectoryEntry(
    val canonicalKey: String,
    val displayName: String,
    val aliases: List<String>,
    val primaryCategory: KidsCategory,
    val secondaryCategories: Set<KidsCategory> = emptySet(),
    val language: String,
    val region: String,
    val accessType: KidsAccessType,
    val isActiveMarket: Boolean = true
)

data class KidsEpgInfo(
    val currentTitle: String = "",
    val currentTimeRange: String = "",
    val nextTitle: String = "",
    val nextTimeRange: String = ""
) {
    val hasData: Boolean get() = currentTitle.isNotBlank() || nextTitle.isNotBlank()
}

data class KidsChannelSourceUi(
    val sourceId: String,
    val canonicalKey: String,
    val subscriptionId: Long,
    val subscriptionName: String,
    val protocolType: String,
    val mediaItemId: String,
    val title: String,
    val streamUrl: String,
    val logoUrl: String,
    val category: String,
    val languageTag: String,
    val mediaType: MediaType,
    val httpHeaders: Map<String, String> = emptyMap(),
    val isFavorite: Boolean = false,
    val epgCurrent: String? = null,
    val epgNext: String? = null
) {
    fun toMediaItemUi(): MediaItemUi = MediaItemUi(
        id = mediaItemId,
        subscriptionId = subscriptionId,
        title = title,
        streamUrl = streamUrl,
        logoUrl = logoUrl,
        category = category,
        sectionTag = "KIDS",
        languageTag = languageTag,
        mediaType = mediaType,
        isFavorite = isFavorite,
        httpHeaders = httpHeaders
    )
}

data class KidsChannelCardUi(
    val canonicalKey: String,
    val displayName: String,
    val logoUrl: String,
    val primaryCategory: KidsCategory,
    val categories: Set<KidsCategory>,
    val languageTag: String,
    val region: String,
    val accessType: KidsAccessType,
    val sourceCount: Int,
    val isFavorite: Boolean,
    val hasPlayableSource: Boolean,
    val ageGroup: KidsAgeGroup = KidsAgeGroup.ALL_AGES,
    val epgCurrent: String? = null,
    val epgNext: String? = null
)

data class KidsCategoryCount(
    val category: KidsCategory,
    val playableCount: Int,
    val guideCount: Int
) {
    val totalCount: Int get() = playableCount + guideCount
}

data class KidsIndexStats(
    val totalPlayableChannels: Int = 0,
    val totalSources: Int = 0,
    val totalGuideEntries: Int = 0,
    val matchedSubscriptions: Int = 0,
    val lastIndexedAtMs: Long = 0L
)
