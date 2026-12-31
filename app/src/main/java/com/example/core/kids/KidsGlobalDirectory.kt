package com.example.core.kids

/**
 * Curated global reference directory of active kids, cartoon, preschool, educational, and anime
 * television networks across Arabic, French, English, Spanish, German, Italian, Turkish,
 * Portuguese, and International markets.
 *
 * Honesty & Safety Rules:
 * - Zero hardcoded/pirated stream URLs and zero DRM bypasses.
 * - Discontinued linear networks are intentionally excluded from active listings.
 * - Channels only become playable when matched to a real stream in the user's saved subscriptions.
 */
object KidsGlobalDirectory {

    val activeEntries: List<KidsDirectoryEntry> = listOf(
        // === Arabic Kids ===
        entry(
            key = "spacetoon_ar",
            name = "Spacetoon",
            aliases = listOf("spacetoon", "space toon", "spacetoon arabic", "سبيس تون", "سبيستون"),
            primary = KidsCategory.CARTOON_CHANNELS,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.ANIME_ANIMATION),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "mbc3",
            name = "MBC 3",
            aliases = listOf("mbc3", "mbc 3", "mbc three", "إم بي سي 3", "ام بي سي 3"),
            primary = KidsCategory.KIDS_ENTERTAINMENT,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.CARTOON_CHANNELS),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "majid_kids",
            name = "Majid Kids TV",
            aliases = listOf("majid", "majid kids", "majid tv", "ماجد", "قناة ماجد"),
            primary = KidsCategory.KIDS_ENTERTAINMENT,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.CARTOON_CHANNELS),
            lang = "AR", region = "UAE / MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "baraem",
            name = "Baraem",
            aliases = listOf("baraem", "baraem tv", "براعم", "قناة براعم"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.EDUCATIONAL_KIDS),
            lang = "AR", region = "Qatar / MENA", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "jeem_tv",
            name = "Jeem TV",
            aliases = listOf("jeem", "jeem tv", "جيم", "قناة جيم"),
            primary = KidsCategory.EDUCATIONAL_KIDS,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.KIDS_ENTERTAINMENT),
            lang = "AR", region = "Qatar / MENA", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "toyor_aljanah",
            name = "Toyor Al Janah",
            aliases = listOf("toyor al janah", "toyor aljanah", "toyor baby", "طيور الجنة", "طيور بيبي"),
            primary = KidsCategory.KIDS_MUSIC_SHOWS,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.PRESCHOOL_BABY),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "karameesh",
            name = "Karameesh",
            aliases = listOf("karameesh", "karameesh tv", "كراميش", "قناة كراميش"),
            primary = KidsCategory.KIDS_MUSIC_SHOWS,
            extra = setOf(KidsCategory.ARABIC_KIDS),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "wanasah_baby",
            name = "Wanasah Baby",
            aliases = listOf("wanasah baby", "wanasah kids", "وناسة بيبي", "وناسة أطفال"),
            primary = KidsCategory.KIDS_MUSIC_SHOWS,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.PRESCHOOL_BABY),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "almajd_kids",
            name = "Al-Majd Kids",
            aliases = listOf("almajd kids", "al majd kids", "majd kids", "المجد للأطفال", "المجد للاطفال"),
            primary = KidsCategory.EDUCATIONAL_KIDS,
            extra = setOf(KidsCategory.ARABIC_KIDS),
            lang = "AR", region = "MENA", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "atfal_mawaheb",
            name = "Atfal & Mawaheb",
            aliases = listOf("atfal mawaheb", "atfal & mawaheb", "أطفال ومواهب", "اطفال ومواهب"),
            primary = KidsCategory.KIDS_MUSIC_SHOWS,
            extra = setOf(KidsCategory.ARABIC_KIDS),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "sat7_kids",
            name = "SAT-7 Kids",
            aliases = listOf("sat7 kids", "sat-7 kids", "سات 7 كيدز"),
            primary = KidsCategory.EDUCATIONAL_KIDS,
            extra = setOf(KidsCategory.ARABIC_KIDS),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "hodhod_tv",
            name = "Hodhod TV",
            aliases = listOf("hodhod", "hodhod tv", "هدهد", "قناة هدهد"),
            primary = KidsCategory.KIDS_ENTERTAINMENT,
            extra = setOf(KidsCategory.ARABIC_KIDS),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "taha_tv",
            name = "Taha TV",
            aliases = listOf("taha tv", "taha kids", "قناة طه", "طه للأطفال"),
            primary = KidsCategory.KIDS_MUSIC_SHOWS,
            extra = setOf(KidsCategory.ARABIC_KIDS),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),

        // === Disney & Animation ===
        entry(
            key = "disney_channel",
            name = "Disney Channel",
            aliases = listOf("disney channel", "disney ch", "ديزني", "قناة ديزني"),
            primary = KidsCategory.DISNEY_ANIMATION,
            extra = setOf(KidsCategory.CARTOON_CHANNELS, KidsCategory.KIDS_ENTERTAINMENT),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "disney_jr",
            name = "Disney Jr.",
            aliases = listOf("disney jr", "disney junior", "ديزني جونيور"),
            primary = KidsCategory.DISNEY_ANIMATION,
            extra = setOf(KidsCategory.PRESCHOOL_BABY),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "disney_xd",
            name = "Disney XD",
            aliases = listOf("disney xd", "ديزني اكس دي"),
            primary = KidsCategory.DISNEY_ANIMATION,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "INT", region = "US / Select Markets", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "disney_cinema",
            name = "Disney Cinema",
            aliases = listOf("disney cinema", "disney movies", "ديزني سينما"),
            primary = KidsCategory.KIDS_MOVIES_SPECIALS,
            extra = setOf(KidsCategory.DISNEY_ANIMATION),
            lang = "INT", region = "Europe / MENA", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),

        // === Cartoon Networks & Warner Bros. Discovery ===
        entry(
            key = "cartoon_network",
            name = "Cartoon Network",
            aliases = listOf("cartoon network", "cartoon network hd", "cartoon network tv", "كرتون نتورك", "كرتون نتوورك"),
            primary = KidsCategory.CARTOON_NETWORKS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "cartoon_network_ar",
            name = "Cartoon Network Arabic",
            aliases = listOf("cartoon network arabic", "cn arabic", "cn arabia", "cartoon network mena", "كرتون نتورك بالعربية"),
            primary = KidsCategory.CARTOON_NETWORKS,
            extra = setOf(KidsCategory.ARABIC_KIDS, KidsCategory.CARTOON_CHANNELS),
            lang = "AR", region = "MENA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "cartoonito",
            name = "Cartoonito",
            aliases = listOf("cartoonito", "boing fr", "boing france", "كارتونيتو", "كرتونيتو"),
            primary = KidsCategory.CARTOON_NETWORKS,
            extra = setOf(KidsCategory.PRESCHOOL_BABY, KidsCategory.CARTOON_CHANNELS),
            lang = "INT", region = "Global / EMEA", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "boomerang",
            name = "Boomerang",
            aliases = listOf("boomerang", "boomerang tv", "بوميرانج", "بوميرانغ"),
            primary = KidsCategory.CARTOON_NETWORKS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "INT", region = "Select Markets (FR/IT/EMEA)", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),

        // === Nickelodeon ===
        entry(
            key = "nickelodeon",
            name = "Nickelodeon",
            aliases = listOf("nickelodeon", "nick tv", "نيكلوديون", "نيكيلوديون"),
            primary = KidsCategory.NICKELODEON,
            extra = setOf(KidsCategory.CARTOON_CHANNELS, KidsCategory.KIDS_ENTERTAINMENT),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "nick_jr",
            name = "Nick Jr.",
            aliases = listOf("nick jr", "nick junior", "nickjr", "نيك جونيور"),
            primary = KidsCategory.NICKELODEON,
            extra = setOf(KidsCategory.PRESCHOOL_BABY),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "nicktoons",
            name = "Nicktoons",
            aliases = listOf("nicktoons", "nick toons", "نيكتونز"),
            primary = KidsCategory.NICKELODEON,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "teennick",
            name = "TeenNick",
            aliases = listOf("teennick", "teen nick", "تين نيك"),
            primary = KidsCategory.NICKELODEON,
            extra = setOf(KidsCategory.KIDS_ENTERTAINMENT),
            lang = "INT", region = "US / Europe", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),

        // === French Kids ===
        entry(
            key = "gulli",
            name = "Gulli",
            aliases = listOf("gulli", "gulli hd", "gulli fr"),
            primary = KidsCategory.FRENCH_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS, KidsCategory.KIDS_ENTERTAINMENT),
            lang = "FR", region = "France / Africa", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "france4_okoo",
            name = "France 4 / Okoo",
            aliases = listOf("france 4", "okoo", "france4"),
            primary = KidsCategory.FRENCH_KIDS,
            extra = setOf(KidsCategory.EDUCATIONAL_KIDS, KidsCategory.PRESCHOOL_BABY),
            lang = "FR", region = "France", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "canal_j",
            name = "Canal J",
            aliases = listOf("canal j", "canalj"),
            primary = KidsCategory.FRENCH_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "FR", region = "France", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "tiji",
            name = "Tiji",
            aliases = listOf("tiji", "tiji tv"),
            primary = KidsCategory.FRENCH_KIDS,
            extra = setOf(KidsCategory.PRESCHOOL_BABY),
            lang = "FR", region = "France", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "piwi_plus",
            name = "Piwi+",
            aliases = listOf("piwi+", "piwi plus", "piwi"),
            primary = KidsCategory.FRENCH_KIDS,
            extra = setOf(KidsCategory.PRESCHOOL_BABY),
            lang = "FR", region = "France", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "teletoon_plus",
            name = "Télétoon+",
            aliases = listOf("teletoon+", "télétoon+", "teletoon plus", "teletoon"),
            primary = KidsCategory.FRENCH_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "FR", region = "France", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "j_one",
            name = "J-One",
            aliases = listOf("j-one", "jone", "j one"),
            primary = KidsCategory.ANIME_ANIMATION,
            extra = setOf(KidsCategory.FRENCH_KIDS),
            lang = "FR", region = "France", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "mangas_fr",
            name = "Mangas",
            aliases = listOf("mangas tv", "mangas fr", "canal mangas"),
            primary = KidsCategory.ANIME_ANIMATION,
            extra = setOf(KidsCategory.FRENCH_KIDS),
            lang = "FR", region = "France", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),

        // === English / UK / US / CA / AU Kids ===
        entry(
            key = "cbeebies",
            name = "CBeebies",
            aliases = listOf("cbeebies", "bbc cbeebies"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.ENGLISH_KIDS, KidsCategory.EDUCATIONAL_KIDS),
            lang = "EN", region = "UK / Global", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "cbbc",
            name = "CBBC",
            aliases = listOf("cbbc", "bbc cbbc"),
            primary = KidsCategory.ENGLISH_KIDS,
            extra = setOf(KidsCategory.KIDS_ENTERTAINMENT, KidsCategory.EDUCATIONAL_KIDS),
            lang = "EN", region = "UK", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "pbs_kids",
            name = "PBS Kids",
            aliases = listOf("pbs kids", "pbskids"),
            primary = KidsCategory.EDUCATIONAL_KIDS,
            extra = setOf(KidsCategory.ENGLISH_KIDS, KidsCategory.PRESCHOOL_BABY),
            lang = "EN", region = "USA", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "babytv",
            name = "BabyTV",
            aliases = listOf("babytv", "baby tv", "بيبي تي في"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS, KidsCategory.ENGLISH_KIDS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "babyfirst",
            name = "BabyFirst",
            aliases = listOf("babyfirst", "baby first", "babyfirst tv"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.ENGLISH_KIDS, KidsCategory.EDUCATIONAL_KIDS),
            lang = "EN", region = "USA / Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "pop_uk",
            name = "Pop",
            aliases = listOf("pop uk", "pop kids", "pop max"),
            primary = KidsCategory.ENGLISH_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "EN", region = "UK", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "tiny_pop",
            name = "Tiny Pop",
            aliases = listOf("tiny pop", "tinypop"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.ENGLISH_KIDS),
            lang = "EN", region = "UK", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "milkshake",
            name = "Milkshake!",
            aliases = listOf("milkshake", "milkshake tv"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.ENGLISH_KIDS),
            lang = "EN", region = "UK", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "treehouse",
            name = "Treehouse TV",
            aliases = listOf("treehouse", "treehouse tv"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.ENGLISH_KIDS),
            lang = "EN", region = "Canada", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "abc_kids",
            name = "ABC Kids",
            aliases = listOf("abc kids", "abc me", "abc4kids"),
            primary = KidsCategory.ENGLISH_KIDS,
            extra = setOf(KidsCategory.PRESCHOOL_BABY, KidsCategory.EDUCATIONAL_KIDS),
            lang = "EN", region = "Australia", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "moonbug_kids",
            name = "Moonbug Kids",
            aliases = listOf("moonbug", "moonbug kids", "cocomelon", "little baby bum"),
            primary = KidsCategory.KIDS_MUSIC_SHOWS,
            extra = setOf(KidsCategory.PRESCHOOL_BABY, KidsCategory.ENGLISH_KIDS),
            lang = "EN", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),

        // === German / Spanish / Italian / Turkish / Portuguese / International ===
        entry(
            key = "kika",
            name = "KiKA",
            aliases = listOf("kika", "kika hd", "kinderkanal"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.EDUCATIONAL_KIDS, KidsCategory.CARTOON_CHANNELS),
            lang = "DE", region = "Germany", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "super_rtl_toggo",
            name = "Super RTL / Toggo",
            aliases = listOf("super rtl", "toggo", "toggo plus"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "DE", region = "Germany", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "clan_tve",
            name = "Clan TVE",
            aliases = listOf("clan", "clan tve", "rtve clan"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS, KidsCategory.EDUCATIONAL_KIDS),
            lang = "ES", region = "Spain", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "boing_es",
            name = "Boing España",
            aliases = listOf("boing es", "boing spain", "boing"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "ES", region = "Spain / Italy", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "rai_yoyo",
            name = "Rai Yoyo",
            aliases = listOf("rai yoyo", "yoyo"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "IT", region = "Italy", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "rai_gulp",
            name = "Rai Gulp",
            aliases = listOf("rai gulp", "gulp"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "IT", region = "Italy", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "frisbee_it",
            name = "Frisbee",
            aliases = listOf("frisbee", "frisbee tv"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "IT", region = "Italy", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "k2_it",
            name = "K2 Kids",
            aliases = listOf("k2 italy", "k2 kids", "k2 tv"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "IT", region = "Italy", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "trt_cocuk",
            name = "TRT Çocuk",
            aliases = listOf("trt cocuk", "trt çocuk", "trtcocuk"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS, KidsCategory.EDUCATIONAL_KIDS),
            lang = "TR", region = "Turkey", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "minika_cocuk",
            name = "Minika Çocuk",
            aliases = listOf("minika cocuk", "minika çocuk", "minika go", "minikacocuk"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "TR", region = "Turkey", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "canal_panda",
            name = "Canal Panda",
            aliases = listOf("canal panda", "panda kids"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.CARTOON_CHANNELS),
            lang = "PT", region = "Portugal / Spain", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "gloob",
            name = "Gloob",
            aliases = listOf("gloob", "gloobinho"),
            primary = KidsCategory.INTERNATIONAL_KIDS,
            extra = setOf(KidsCategory.KIDS_ENTERTAINMENT),
            lang = "PT", region = "Brazil", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "da_vinci_kids",
            name = "Da Vinci Kids",
            aliases = listOf("da vinci", "da vinci kids", "da vinci learning", "davinci kids"),
            primary = KidsCategory.EDUCATIONAL_KIDS,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "duck_tv",
            name = "Duck TV",
            aliases = listOf("ducktv", "duck tv"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "jimjam",
            name = "JimJam",
            aliases = listOf("jimjam", "jim jam"),
            primary = KidsCategory.PRESCHOOL_BABY,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "fix_and_foxi",
            name = "Fix&Foxi",
            aliases = listOf("fix&foxi", "fix & foxi", "fix and foxi"),
            primary = KidsCategory.CARTOON_CHANNELS,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "zoomoo",
            name = "ZooMoo",
            aliases = listOf("zoomoo", "zoo moo"),
            primary = KidsCategory.EDUCATIONAL_KIDS,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "INT", region = "Global", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        ),
        entry(
            key = "nhk_etele",
            name = "NHK E-Tele",
            aliases = listOf("nhk e-tele", "nhk educational", "e-tele"),
            primary = KidsCategory.EDUCATIONAL_KIDS,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "JA", region = "Japan", access = KidsAccessType.FREE_TO_AIR
        ),
        entry(
            key = "animax",
            name = "Animax",
            aliases = listOf("animax", "aniplus", "kids station"),
            primary = KidsCategory.ANIME_ANIMATION,
            extra = setOf(KidsCategory.INTERNATIONAL_KIDS),
            lang = "INT", region = "Asia / Europe", access = KidsAccessType.ENCRYPTED_SUBSCRIPTION
        )
    )

    private val byKey: Map<String, KidsDirectoryEntry> = activeEntries.associateBy { it.canonicalKey }

    fun findByKey(canonicalKey: String): KidsDirectoryEntry? = byKey[canonicalKey]

    private fun entry(
        key: String,
        name: String,
        aliases: List<String>,
        primary: KidsCategory,
        extra: Set<KidsCategory>,
        lang: String,
        region: String,
        access: KidsAccessType
    ): KidsDirectoryEntry = KidsDirectoryEntry(
        canonicalKey = key,
        displayName = name,
        aliases = aliases,
        primaryCategory = primary,
        secondaryCategories = extra,
        language = lang,
        region = region,
        accessType = access
    )
}
