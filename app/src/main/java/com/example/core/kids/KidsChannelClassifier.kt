package com.example.core.kids

import com.example.core.model.MediaType

data class KidsClassification(
    val canonicalKey: String,
    val displayName: String,
    val primaryCategory: KidsCategory,
    val categories: Set<KidsCategory>,
    val languageTag: String,
    val region: String,
    val accessType: KidsAccessType,
    val ageGroup: KidsAgeGroup = KidsAgeGroup.ALL_AGES
)

/**
 * Deterministic multilingual classifier and canonical deduplicator for NISOU KIDS.
 *
 * - Inspects channel title, category/bouquet, and optional EPG text across AR/EN/FR/ES/DE/IT/TR/PT.
 * - Strictly excludes adult, sports, news, horror, crime, and betting channels.
 * - Merges resolution/quality/country-prefixed variants (e.g. "AR: Spacetoon HD" & "Spacetoon FHD")
 *   under a single canonicalKey while preserving every distinct subscription source.
 */
object KidsChannelClassifier {

    private val NOISE_PREFIX_REGEX = Regex(
        """^\s*(?:\[[^\]]{1,8}\]|\([^\)]{1,8}\)|[A-Z]{2,4}\s*[:|\-–—])\s*"""
    )
    private val QUALITY_SUFFIX_REGEX = Regex(
        """\b(?:4k|8k|uhd|fhd|hd|sd|hevc|h\.?265|h\.?264|raw|vip|backup|multi|sub|50fps|60fps|1080p|720p)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PUNCTUATION_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
    private val MULTI_SPACE_REGEX = Regex("""\s+""")

    // Strict exclusion guards — NEVER let adult, sports, news, horror, or gambling leak into Kids.
    private val HARD_EXCLUDE_TOKENS = listOf(
        "xxx", "18+", "adult", "adults", "adult swim", "porn", "erotic", "playboy", "hustler", "brazzers",
        "onlyfans", "sex ", "sexy", "nsfw", "إباحي", "اباحي", "للكبار", "كبار فقط",
        "sport", "sports", "soccer", "football", "futbol", "foot ", "ufc", "mma", "boxing",
        "formula 1", "motogp", "nba", "nfl", "cricket", "tennis", "golf", "deportes",
        "رياض", "رياضة", "رياضي", "مباريات", "كرة القدم",
        "bbc news", "sky news", "cnn", "fox news", "msnbc", "euronews", "france 24", "france24",
        "al jazeera", "aljazeera", "alarabiya", "al arabiya", "cnews", "bfm", "lci", "noticias",
        "nachrichten", "tgcom", "akhbar", "أخبار", "اخبار", "إخباري", "الجزيرة", "العربية الحدث",
        "horror", "thriller", "slasher", "رعب", "جريمة", "casino", "poker", "betting", "gambling"
    )

    // Positive multilingual indicators when a channel isn't an exact match in KidsGlobalDirectory.
    private val KIDS_POSITIVE_KEYWORDS = listOf(
        "kids", "kidz", "cartoon", "cartoons", "toon", "toons", "animation", "animated", "anime",
        "preschool", "pre-school", "toddler", "baby", "junior", "jr.", "disney", "nickelodeon",
        "nick ", "nickjr", "nicktoons", "spacetoon", "mbc3", "mbc 3", "majid", "baraem", "jeem",
        "toyor", "karameesh", "wanasah baby", "cocomelon", "moonbug", "cbeebies", "cbbc", "pbs kids",
        "da vinci", "ducktv", "duck tv", "jimjam", "zoomoo", "kika", "toggo", "gulli", "tiji", "piwi",
        "teletoon", "télétoon", "okoo", "rai yoyo", "rai gulp", "frisbee", "boing", "clan tve",
        "enfant", "enfants", "jeunesse", "dessin", "dessins", "dessin anim", "dessins anim",
        "niños", "ninos", "infantil", "dibujos", "kinder", "bambini", "ragazzi", "çocuk", "cocuk",
        "criança", "crianca", "infanto", "أطفال", "اطفال", "طفل", "كرتون", "رسوم", "رسوم متحركة",
        "أنمي", "انمي", "براعم", "سبيس تون", "سبيستون", "ماجد", "طيور الجنة", "كراميش", "وناسة بيبي",
        "توم وجيري", "سبونج بوب", "عالم الكرتون", "أفلام أطفال", "مسلسلات أطفال", "تعليمي للأطفال"
    )

    // Stronger keywords that mark Arabic / French / English / International language buckets
    private val AR_MARKERS = listOf("ar:", "ar |", "arabic", "arabia", "mena", "عربي", "العربية", "أطفال", "كرتون")
    private val FR_MARKERS = listOf("fr:", "fr |", "french", "france", "vf", "français", "francais", "jeunesse", "enfant")
    private val EN_MARKERS = listOf("en:", "en |", "uk:", "uk |", "us:", "us |", "usa:", "english", "bbc", "pbs")
    private val ES_MARKERS = listOf("es:", "es |", "spain", "spanish", "esp ", "niños", "infantil", "dibujos")
    private val DE_MARKERS = listOf("de:", "de |", "german", "germany", "kinder", "toggo", "kika")
    private val IT_MARKERS = listOf("it:", "it |", "italy", "italian", "bambini", "ragazzi", "rai yoyo", "rai gulp")
    private val TR_MARKERS = listOf("tr:", "tr |", "turkey", "turkish", "çocuk", "cocuk")
    private val PT_MARKERS = listOf("pt:", "pt |", "br:", "br |", "portugal", "brazil", "brasil", "criança", "gloob")

    private val PRESCHOOL_KEYWORDS = listOf(
        "preschool", "pre-school", "baby", "toddler", "jr", "junior", "cbeebies", "baraem", "براعم",
        "tiji", "piwi", "babytv", "babyfirst", "ducktv", "duck tv", "jimjam", "yoyo", "tiny pop",
        "milkshake", "treehouse", "cocomelon", "بيبي", "براعم", "أطفال صغار"
    )
    private val EDUCATIONAL_KEYWORDS = listOf(
        "educ", "learning", "learn", "school", "science", "da vinci", "pbs kids", "jeem", "جيم",
        "zoomoo", "almajd", "المجد", "nhk e-tele", "okoo", "تعليم", "مدرسة", "علوم", "قصص"
    )
    private val MUSIC_KEYWORDS = listOf(
        "music", "songs", "song", "sing", "nursery", "toyor", "karameesh", "wanasah", "taha",
        "atfal", "mawaheb", "moonbug", "cocomelon", "أناشيد", "اناشيد", "طيور الجنة", "كراميش",
        "وناسة", "أغاني أطفال", "اغاني اطفال", "مواهب"
    )
    private val ANIME_KEYWORDS = listOf(
        "anime", "manga", "mangas", "animax", "aniplus", "j-one", "jone", "crunchyroll", "toonami",
        "naruto", "one piece", "dragon ball", "conan", "أنمي", "انمي", "مانجا", "كونان"
    )

    private val aliasIndex: List<Pair<String, KidsDirectoryEntry>> by lazy {
        KidsGlobalDirectory.activeEntries
            .flatMap { entry ->
                (entry.aliases + entry.displayName).map { normalizeForMatch(it) to entry }
            }
            .filter { it.first.length >= 3 }
            .sortedByDescending { it.first.length }
    }

    /**
     * Returns a [KidsClassification] if the item genuinely belongs in NISOU KIDS,
     * or `null` if it should be excluded (non-kids or adult/sport/news/horror).
     */
    fun classify(
        title: String,
        category: String = "",
        languageHint: String = "",
        mediaType: MediaType = MediaType.LIVE,
        epgText: String = "",
        existingSectionTag: String = ""
    ): KidsClassification? {
        val rawCombined = " ${title.trim()} ${category.trim()} ${epgText.trim()} ".lowercase()
        val normTitle = normalizeForMatch(title)
        if (normTitle.isBlank()) return null

        // 1. Hard exclusion guard (check adult, sports, news, horror, betting FIRST)
        if (isExcluded(rawCombined, normTitle)) return null

        // 2. Try matching curated global active kids directory by normalized title first
        val dirMatch = matchDirectory(normTitle) ?: matchDirectory(normalizeForMatch("$title $category"))

        // 3. Determine if item qualifies as kids content
        val keywordMatch = KIDS_POSITIVE_KEYWORDS.any { rawCombined.contains(it) }
        val sectionTaggedKids = existingSectionTag.equals("KIDS", ignoreCase = true)
        if (dirMatch == null && !keywordMatch && !sectionTaggedKids) {
            return null
        }

        // 4. Detect language & region
        val lang = detectLanguage(rawCombined, languageHint, dirMatch?.language)
        val region = dirMatch?.region ?: inferRegionFromLanguage(lang)

        // 5. Build primary & secondary category set dynamically
        val categories = linkedSetOf<KidsCategory>()
        val primary: KidsCategory

        if (dirMatch != null) {
            primary = if (mediaType != MediaType.LIVE) KidsCategory.KIDS_MOVIES_SPECIALS else dirMatch.primaryCategory
            categories.add(primary)
            categories.addAll(dirMatch.secondaryCategories)
        } else {
            primary = when {
                mediaType != MediaType.LIVE -> KidsCategory.KIDS_MOVIES_SPECIALS
                containsAny(rawCombined, "disney", "ديزني") -> KidsCategory.DISNEY_ANIMATION
                containsAny(rawCombined, "cartoon network", "cartoonito", "boomerang", "كرتون نتورك", "بوميرانج") -> KidsCategory.CARTOON_NETWORKS
                containsAny(rawCombined, "nickelodeon", "nick jr", "nicktoons", "teennick", "نيكلوديون") -> KidsCategory.NICKELODEON
                containsAny(rawCombined, ANIME_KEYWORDS) -> KidsCategory.ANIME_ANIMATION
                containsAny(rawCombined, MUSIC_KEYWORDS) -> KidsCategory.KIDS_MUSIC_SHOWS
                containsAny(rawCombined, PRESCHOOL_KEYWORDS) -> KidsCategory.PRESCHOOL_BABY
                containsAny(rawCombined, EDUCATIONAL_KEYWORDS) -> KidsCategory.EDUCATIONAL_KIDS
                containsAny(rawCombined, "cartoon", "toon", "كرتون", "رسوم", "dessin") -> KidsCategory.CARTOON_CHANNELS
                else -> KidsCategory.KIDS_ENTERTAINMENT
            }
            categories.add(primary)
        }

        // Enrich secondary categories from keywords & media type
        if (mediaType != MediaType.LIVE) categories.add(KidsCategory.KIDS_MOVIES_SPECIALS)
        if (containsAny(rawCombined, "disney", "ديزني")) categories.add(KidsCategory.DISNEY_ANIMATION)
        if (containsAny(rawCombined, "cartoon network", "cartoonito", "boomerang", "كرتون نتورك")) categories.add(KidsCategory.CARTOON_NETWORKS)
        if (containsAny(rawCombined, "nickelodeon", "nick jr", "nicktoons", "نيكلوديون")) categories.add(KidsCategory.NICKELODEON)
        if (containsAny(rawCombined, ANIME_KEYWORDS)) categories.add(KidsCategory.ANIME_ANIMATION)
        if (containsAny(rawCombined, PRESCHOOL_KEYWORDS)) categories.add(KidsCategory.PRESCHOOL_BABY)
        if (containsAny(rawCombined, EDUCATIONAL_KEYWORDS)) categories.add(KidsCategory.EDUCATIONAL_KIDS)
        if (containsAny(rawCombined, MUSIC_KEYWORDS)) categories.add(KidsCategory.KIDS_MUSIC_SHOWS)
        if (containsAny(rawCombined, "cartoon", "toon", "كرتون", "رسوم", "dessin")) categories.add(KidsCategory.CARTOON_CHANNELS)

        when (lang) {
            "AR" -> categories.add(KidsCategory.ARABIC_KIDS)
            "FR" -> categories.add(KidsCategory.FRENCH_KIDS)
            "EN" -> categories.add(KidsCategory.ENGLISH_KIDS)
            else -> categories.add(KidsCategory.INTERNATIONAL_KIDS)
        }

        // 6. Compute canonical key to merge HD/FHD/UHD/country duplicates across subscriptions
        val canonicalKey = when {
            dirMatch != null && mediaType == MediaType.LIVE -> {
                // Keep distinct language variants for multi-market networks (e.g., Disney AR vs Disney FR)
                if (dirMatch.language == "INT" && lang != "INT") "${dirMatch.canonicalKey}_${lang.lowercase()}"
                else dirMatch.canonicalKey
            }
            else -> {
                val baseSlug = normTitle.replace(' ', '_').take(48).ifBlank { "kids_item" }
                if (mediaType == MediaType.LIVE) "ch_${lang.lowercase()}_$baseSlug"
                else "vod_${mediaType.name.lowercase()}_${baseSlug}"
            }
        }

        val displayName = when {
            dirMatch != null && mediaType == MediaType.LIVE -> {
                if (dirMatch.language == "INT" && lang != "INT") "${dirMatch.displayName} ($lang)"
                else dirMatch.displayName
            }
            else -> cleanDisplayTitle(title)
        }

        val accessType = dirMatch?.accessType ?: KidsAccessType.ENCRYPTED_SUBSCRIPTION
        val ageGroup = inferAgeGroup(primary, categories, rawCombined)

        return KidsClassification(
            canonicalKey = canonicalKey,
            displayName = displayName,
            primaryCategory = primary,
            categories = categories,
            languageTag = lang,
            region = region,
            accessType = accessType,
            ageGroup = ageGroup
        )
    }

    private fun inferAgeGroup(
        primary: KidsCategory,
        categories: Set<KidsCategory>,
        rawCombined: String
    ): KidsAgeGroup = when {
        primary == KidsCategory.PRESCHOOL_BABY ||
            KidsCategory.PRESCHOOL_BABY in categories ||
            containsAny(rawCombined, PRESCHOOL_KEYWORDS) -> KidsAgeGroup.PRESCHOOL_2_5
        primary == KidsCategory.ANIME_ANIMATION ||
            KidsCategory.ANIME_ANIMATION in categories ||
            containsAny(rawCombined, "teen", "youth", "toonami", "shonen") -> KidsAgeGroup.YOUTH_10_PLUS
        primary in setOf(
            KidsCategory.CARTOON_CHANNELS,
            KidsCategory.CARTOON_NETWORKS,
            KidsCategory.NICKELODEON,
            KidsCategory.DISNEY_ANIMATION,
            KidsCategory.EDUCATIONAL_KIDS
        ) -> KidsAgeGroup.KIDS_6_9
        else -> KidsAgeGroup.ALL_AGES
    }

    private fun isExcluded(rawCombined: String, normTitle: String): Boolean {
        if (HARD_EXCLUDE_TOKENS.any { token -> rawCombined.contains(token) }) {
            // Allow genuine kids channel explicitly named e.g. "Cartoon Network News" -> no, still excluded.
            // Only special case: "playboy"/"xxx"/"sport"/"news"/"adult swim" always stay out of Kids.
            return true
        }
        // Guard standalone "18" age-rating tags like "(18)" or "[18]"
        if (Regex("""(?:\(|\[|\s)18\s*(?:\)|\]|\+)""").containsMatchIn(rawCombined)) return true
        // Guard standalone "adult" or "info" channels
        if (Regex("""\binfo\b|\bactualité\b|\bactualite\b""").containsMatchIn(normTitle)) return true
        return false
    }

    private fun matchDirectory(normalizedText: String): KidsDirectoryEntry? {
        if (normalizedText.isBlank()) return null
        val padded = " $normalizedText "
        for ((alias, entry) in aliasIndex) {
            if (padded.contains(" $alias ")) {
                return entry
            }
        }
        return null
    }

    fun normalizeForMatch(raw: String): String {
        var s = raw.trim()
        // Strip leading country/bouquet tags like "AR: ", "[FR] ", "UK | "
        repeat(2) {
            s = s.replace(NOISE_PREFIX_REGEX, "")
        }
        s = s.lowercase()
            .replace("أ", "ا").replace("إ", "ا").replace("آ", "ا")
            .replace("é", "e").replace("è", "e").replace("ê", "e").replace("ë", "e")
            .replace("ç", "c").replace("ñ", "n").replace("ö", "o").replace("ü", "u")
        s = s.replace(QUALITY_SUFFIX_REGEX, " ")
        s = s.replace(PUNCTUATION_REGEX, " ")
        s = s.replace(MULTI_SPACE_REGEX, " ").trim()
        return s
    }

    private fun cleanDisplayTitle(raw: String): String {
        return raw.trim()
            .replace(NOISE_PREFIX_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { raw.trim() }
    }

    private fun detectLanguage(rawCombined: String, languageHint: String, dirLang: String?): String {
        val hint = languageHint.trim().uppercase()
        return when {
            rawCombined.contains(Regex("[\u0600-\u06FF]")) || containsAny(rawCombined, AR_MARKERS) -> "AR"
            containsAny(rawCombined, FR_MARKERS) -> "FR"
            containsAny(rawCombined, ES_MARKERS) -> "ES"
            containsAny(rawCombined, DE_MARKERS) -> "DE"
            containsAny(rawCombined, IT_MARKERS) -> "IT"
            containsAny(rawCombined, TR_MARKERS) -> "TR"
            containsAny(rawCombined, PT_MARKERS) -> "PT"
            containsAny(rawCombined, EN_MARKERS) -> "EN"
            dirLang != null && dirLang != "INT" -> dirLang
            hint in setOf("AR", "FR", "EN", "ES", "DE", "IT", "TR", "PT", "JA") -> hint
            else -> "INT"
        }
    }

    private fun inferRegionFromLanguage(lang: String): String = when (lang) {
        "AR" -> "MENA"
        "FR" -> "FR / Francophone"
        "EN" -> "UK / US / Global"
        "ES" -> "Spain / LatAm"
        "DE" -> "Germany / DACH"
        "IT" -> "Italy"
        "TR" -> "Turkey"
        "PT" -> "Portugal / Brazil"
        "JA" -> "Japan / Asia"
        else -> "Global"
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }

    private fun containsAny(haystack: String, needles: List<String>): Boolean =
        needles.any { haystack.contains(it) }
}
