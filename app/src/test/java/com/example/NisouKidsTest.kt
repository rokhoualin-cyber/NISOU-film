package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaItemEntity
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionEntity
import com.example.core.kids.KidsAccessType
import com.example.core.kids.KidsCategory
import com.example.core.kids.KidsChannelClassifier
import com.example.core.kids.KidsChannelSourceUi
import com.example.core.kids.KidsEpgHelper
import com.example.core.kids.KidsGlobalDirectory
import com.example.core.kids.KidsIndexDatabase
import com.example.core.kids.KidsRepository
import com.example.core.model.AppSection
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.VoiceCommandAction
import com.example.core.voice.VoiceCommandParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NisouKidsTest {

    private lateinit var context: Context
    private lateinit var masterDb: MasterDatabase
    private lateinit var kidsDb: KidsIndexDatabase
    private lateinit var dbManager: SubscriptionDatabaseManager
    private lateinit var repository: KidsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        masterDb = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        kidsDb = Room.inMemoryDatabaseBuilder(context, KidsIndexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dbManager = SubscriptionDatabaseManager(context)
        repository = KidsRepository(
            masterDao = masterDb.subscriptionDao(),
            dbManager = dbManager,
            kidsDao = kidsDb.kidsIndexDao()
        )
    }

    @After
    fun tearDown() {
        dbManager.clearAllCaches()
        kidsDb.close()
        masterDb.close()
    }

    @Test
    fun classifier_detectsMultilingualKidsChannelsAndMapsAllExpectedCategories() {
        // Arabic FTA
        val spacetoon = KidsChannelClassifier.classify("AR: Spacetoon HD", category = "Kids")
        assertNotNull(spacetoon)
        assertEquals("spacetoon_ar", spacetoon!!.canonicalKey)
        assertEquals("AR", spacetoon.languageTag)
        assertEquals(KidsAccessType.FREE_TO_AIR, spacetoon.accessType)
        assertTrue(spacetoon.categories.contains(KidsCategory.ARABIC_KIDS))
        assertTrue(spacetoon.categories.contains(KidsCategory.ANIME_ANIMATION))

        // Cartoon Network Arabic resolves to FTA Arabic entry, not generic encrypted CN
        val cnArabic = KidsChannelClassifier.classify("CN Arabic FHD", category = "AR Kids")
        assertNotNull(cnArabic)
        assertEquals("cartoon_network_ar", cnArabic!!.canonicalKey)
        assertEquals(KidsAccessType.FREE_TO_AIR, cnArabic.accessType)

        // French Kids
        val gulli = KidsChannelClassifier.classify("FR | Gulli HD", category = "Jeunesse")
        assertNotNull(gulli)
        assertEquals("FR", gulli!!.languageTag)
        assertTrue(gulli.categories.contains(KidsCategory.FRENCH_KIDS))

        // English Preschool
        val cbeebies = KidsChannelClassifier.classify("UK: CBeebies FHD", category = "Kids")
        assertNotNull(cbeebies)
        assertEquals("EN", cbeebies!!.languageTag)
        assertTrue(cbeebies.categories.contains(KidsCategory.PRESCHOOL_BABY))
        assertTrue(cbeebies.categories.contains(KidsCategory.ENGLISH_KIDS))

        // Spanish, German, Italian, Turkish, Portuguese
        assertEquals("ES", KidsChannelClassifier.classify("ES: Clan TVE HD")!!.languageTag)
        assertEquals("DE", KidsChannelClassifier.classify("DE: KiKA HD")!!.languageTag)
        assertEquals("IT", KidsChannelClassifier.classify("IT: Rai Yoyo HD")!!.languageTag)
        assertEquals("TR", KidsChannelClassifier.classify("TRT Çocuk HD")!!.languageTag)
        assertEquals("PT", KidsChannelClassifier.classify("PT: Canal Panda")!!.languageTag)

        // Disney, Nickelodeon, Music, Educational, VOD Movies
        assertTrue(KidsChannelClassifier.classify("FR: Disney Channel HD")!!.categories.contains(KidsCategory.DISNEY_ANIMATION))
        assertTrue(KidsChannelClassifier.classify("EN: Nick Jr. HD")!!.categories.contains(KidsCategory.NICKELODEON))
        assertTrue(KidsChannelClassifier.classify("طيور الجنة")!!.categories.contains(KidsCategory.KIDS_MUSIC_SHOWS))
        assertTrue(KidsChannelClassifier.classify("Da Vinci Kids")!!.categories.contains(KidsCategory.EDUCATIONAL_KIDS))
        assertTrue(
            KidsChannelClassifier.classify("Toy Story Kids", mediaType = MediaType.MOVIE)!!
                .categories.contains(KidsCategory.KIDS_MOVIES_SPECIALS)
        )
    }

    @Test
    fun classifier_strictlyExcludesAdultSportsNewsHorrorAndBetting() {
        val blocked = listOf(
            "XXX Kids 18+" to "Adult",
            "Adult Swim HD" to "Cartoons",
            "beIN Sports 1 HD" to "Sports",
            "Sky Sports News" to "Kids",
            "رياضة الأطفال" to "Sport",
            "France 24 Arabic" to "News",
            "CNN International" to "Info",
            "Al Jazeera الأخبار" to "News",
            "Kids Horror Night" to "Horror",
            "Poker Casino TV" to "Entertainment"
        )
        for ((title, category) in blocked) {
            assertNull("Should exclude '$title' ($category)", KidsChannelClassifier.classify(title, category))
        }
    }

    @Test
    fun classifier_deduplicatesQualityAndPrefixVariantsIntoSameCanonicalKey() {
        val a = KidsChannelClassifier.classify("AR: Spacetoon HD")
        val b = KidsChannelClassifier.classify("[AR] Spacetoon FHD")
        val c = KidsChannelClassifier.classify("سبيستون 4K")
        assertNotNull(a)
        assertNotNull(b)
        assertNotNull(c)
        assertEquals(a!!.canonicalKey, b!!.canonicalKey)
        assertEquals(b.canonicalKey, c!!.canonicalKey)
    }

    @Test
    fun globalDirectory_hasNoEmptyKeysAndHonestAccessTypes() {
        val keys = KidsGlobalDirectory.activeEntries.map { it.canonicalKey }
        assertTrue(keys.isNotEmpty())
        assertEquals("Canonical keys must be unique", keys.size, keys.toSet().size)
        assertTrue(KidsGlobalDirectory.activeEntries.all { it.displayName.isNotBlank() && it.isActiveMarket })
    }

    @Test
    fun repository_scansMultipleSubscriptionsPreservesAllSourcesAndRefreshesOnNewSub() = runBlocking {
        // Subscription 1: Xtream
        val sub1Id = masterDb.subscriptionDao().insert(
            SubscriptionEntity(
                name = "Xtream Family",
                protocolType = ProtocolType.XTREAM.name,
                encryptedServerUrl = "http://panel1.example.com:8080",
                encryptedUsername = "u1",
                encryptedPassword = "p1",
                encryptedMac = "",
                redactedHost = "panel1.example.com"
            )
        )
        dbManager.databaseFor(sub1Id).mediaItemDao().insertAllIgnore(
            listOf(
                MediaItemEntity(
                    id = "x_1",
                    title = "AR: Spacetoon HD",
                    streamUrl = "http://panel1.example.com:8080/live/u1/p1/101.ts",
                    logoUrl = "https://img.example.com/spacetoon.png",
                    category = "AR Kids",
                    sectionTag = "KIDS",
                    languageTag = "AR",
                    mediaType = "LIVE"
                ),
                MediaItemEntity(
                    id = "x_sport",
                    title = "beIN Sports 1 HD",
                    streamUrl = "http://panel1.example.com:8080/live/u1/p1/999.ts",
                    category = "Sports",
                    sectionTag = "SPORTS",
                    mediaType = "LIVE"
                )
            )
        )

        // Subscription 2: M3U with same channel + custom headers
        val sub2Id = masterDb.subscriptionDao().insert(
            SubscriptionEntity(
                name = "M3U Backup",
                protocolType = ProtocolType.M3U8.name,
                encryptedServerUrl = "http://m3u.example.com/list.m3u8",
                encryptedUsername = "",
                encryptedPassword = "",
                encryptedMac = "",
                redactedHost = "m3u.example.com"
            )
        )
        dbManager.databaseFor(sub2Id).mediaItemDao().insertAllIgnore(
            listOf(
                MediaItemEntity(
                    id = "m_1",
                    title = "Spacetoon FHD [AR]",
                    streamUrl = "http://m3u.example.com/spacetoon.m3u8",
                    category = "Kids",
                    sectionTag = "KIDS",
                    languageTag = "AR",
                    mediaType = "LIVE"
                )
            )
        )

        val extraHeaders = mapOf(
            "${sub2Id}_m_1" to mapOf(
                "User-Agent" to "CustomKidsUA/1.0",
                "Referer" to "https://kids.example.com/",
                "Origin" to "https://kids.example.com"
            )
        )

        val stats1 = repository.refreshFullIndex(extraHeaders)
        assertEquals(1, stats1.totalPlayableChannels)
        assertEquals(2, stats1.totalSources)
        assertEquals(2, stats1.matchedSubscriptions)
        assertTrue(stats1.totalGuideEntries > 0)

        // Both sources preserved and M3U headers round-tripped cleanly
        val sources = repository.getSourcesForChannel("spacetoon_ar")
        assertEquals(2, sources.size)
        val m3uSource = sources.first { it.subscriptionId == sub2Id }
        assertEquals("CustomKidsUA/1.0", m3uSource.httpHeaders["User-Agent"])
        assertEquals("https://kids.example.com/", m3uSource.httpHeaders["Referer"])
        assertEquals("https://kids.example.com", m3uSource.httpHeaders["Origin"])

        // Playback model conversion preserves headers and subscriptionId
        val mediaUi = m3uSource.toMediaItemUi()
        assertEquals(sub2Id, mediaUi.subscriptionId)
        assertEquals("CustomKidsUA/1.0", mediaUi.httpHeaders["User-Agent"])
        assertEquals(MediaType.LIVE, mediaUi.mediaType)

        // Unmatched global directory entry stays honestly non-playable with zero sources
        val guideEntry = kidsDb.kidsIndexDao().getChannel("cbeebies")
        assertNotNull(guideEntry)
        assertFalse(guideEntry!!.hasPlayableSource)
        assertEquals(0, guideEntry.sourceCount)
        assertTrue(repository.getSourcesForChannel("cbeebies").isEmpty())

        // Favorite survives full re-index after adding Subscription 3 (Stalker)
        repository.toggleFavorite("spacetoon_ar", currentFavorite = false)
        val sub3Id = masterDb.subscriptionDao().insert(
            SubscriptionEntity(
                name = "Stalker Portal",
                protocolType = ProtocolType.STALKER.name,
                encryptedServerUrl = "http://stalker.example.com/c/",
                encryptedUsername = "",
                encryptedPassword = "",
                encryptedMac = "00:1A:79:AA:BB:CC",
                redactedHost = "stalker.example.com"
            )
        )
        dbManager.databaseFor(sub3Id).mediaItemDao().insertAllIgnore(
            listOf(
                MediaItemEntity(
                    id = "s_1",
                    title = "MBC 3 HD",
                    streamUrl = "http://stalker.example.com/play/mbc3",
                    category = "Kids",
                    sectionTag = "KIDS",
                    languageTag = "AR",
                    mediaType = "LIVE"
                )
            )
        )

        val stats2 = repository.refreshFullIndex()
        assertEquals(2, stats2.totalPlayableChannels)
        assertEquals(3, stats2.totalSources)
        assertEquals(3, stats2.matchedSubscriptions)
        assertTrue(kidsDb.kidsIndexDao().getChannel("spacetoon_ar")!!.isFavorite)

        // Category count hides empty categories for PLAYABLE_ONLY mode
        val playableCats = repository.observeCategoryCounts(
            com.example.core.kids.KidsFilterMode.PLAYABLE_ONLY
        ).first().map { it.category }
        assertTrue(playableCats.contains(KidsCategory.ALL))
        assertTrue(playableCats.contains(KidsCategory.ARABIC_KIDS))
        assertFalse(playableCats.contains(KidsCategory.FRENCH_KIDS))
    }

    @Test
    fun epgHelper_parsesBase64AndPlainTitlesSafely() {
        val currentB64 = Base64.getEncoder().encodeToString("Tom and Jerry".toByteArray(Charsets.UTF_8))
        val json = """
            {
              "epg_listings": [
                {"title": "$currentB64", "start_timestamp": "1735600000", "stop_timestamp": "1735603600"},
                {"title": "Looney Tunes", "start_timestamp": "1735603600", "stop_timestamp": "1735607200"}
              ]
            }
        """.trimIndent()
        val parsed = KidsEpgHelper.parseShortEpgJson(json)
        assertNotNull(parsed)
        assertEquals("Tom and Jerry", parsed!!.currentTitle)
        assertEquals("Looney Tunes", parsed.nextTitle)
        assertTrue(parsed.hasData)
    }

    @Test
    fun voiceParser_routesNisouKidsSeparatelyFromKids() {
        val nisouKids = VoiceCommandParser.parse("open nisou kids")
        assertTrue(nisouKids is VoiceCommandAction.OpenSection)
        assertEquals(AppSection.NISOU_KIDS, (nisouKids as VoiceCommandAction.OpenSection).section)

        val nisouKidsAr = VoiceCommandParser.parse("افتح نيسو كيدز")
        assertEquals(AppSection.NISOU_KIDS, (nisouKidsAr as VoiceCommandAction.OpenSection).section)

        val legacyKids = VoiceCommandParser.parse("افتح الأطفال")
        assertEquals(AppSection.KIDS, (legacyKids as VoiceCommandAction.OpenSection).section)
    }

    @Test
    fun sourceModel_preservesHeadersForXtreamM3uAndStalker() {
        val src = KidsChannelSourceUi(
            sourceId = "1_a",
            canonicalKey = "gulli",
            subscriptionId = 1L,
            subscriptionName = "Sub",
            protocolType = ProtocolType.M3U8.name,
            mediaItemId = "a",
            title = "Gulli HD",
            streamUrl = "https://example.com/gulli.m3u8",
            logoUrl = "",
            category = "Jeunesse",
            languageTag = "FR",
            mediaType = MediaType.LIVE,
            httpHeaders = mapOf("User-Agent" to "VLC/3.0", "Origin" to "https://example.com")
        )
        val item = src.toMediaItemUi()
        assertEquals("VLC/3.0", item.httpHeaders["User-Agent"])
        assertEquals("https://example.com", item.httpHeaders["Origin"])
        assertEquals(1L, item.subscriptionId)
    }

    @Test
    fun classifier_assignsExpectedAgeGroups() {
        val preschool = KidsChannelClassifier.classify("UK: CBeebies HD", category = "Kids")
        assertEquals(com.example.core.kids.KidsAgeGroup.PRESCHOOL_2_5, preschool!!.ageGroup)

        val cartoon = KidsChannelClassifier.classify("FR: Disney Channel HD", category = "Kids")
        assertEquals(com.example.core.kids.KidsAgeGroup.KIDS_6_9, cartoon!!.ageGroup)

        val anime = KidsChannelClassifier.classify("Anime Action TV", category = "Anime")
        assertEquals(com.example.core.kids.KidsAgeGroup.YOUTH_10_PLUS, anime!!.ageGroup)
    }
}
