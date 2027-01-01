package com.example.core.kids

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.example.core.data.SubscriptionDao
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionEntity
import com.example.core.model.MediaType
import com.example.core.model.ProtocolType
import com.example.core.model.UserSettings
import com.example.core.network.NisouHttpClient
import com.example.core.security.SubscriptionCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Coordinates global multi-subscription scanning, canonical deduplication, Paging 3 queries,
 * on-demand Xtream EPG enrichment, and favorites exclusively for NISOU KIDS.
 *
 * Uses its own isolated database (`nisou4k_kids_index.db`) and never mutates or wipes
 * user subscriptions or existing section databases.
 */
class KidsRepository(
    private val masterDao: SubscriptionDao,
    private val dbManager: SubscriptionDatabaseManager,
    private val kidsDao: KidsIndexDao
) {
    companion object {
        private const val SCAN_BATCH_SIZE = 400
        private const val PAGE_SIZE = 36
        private const val PREFETCH_DISTANCE = 12

        internal fun encodeHeadersJson(headers: Map<String, String>): String {
            if (headers.isEmpty()) return ""
            val obj = JSONObject()
            headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) obj.put(k.trim(), v.trim())
            }
            return if (obj.length() == 0) "" else obj.toString()
        }

        internal fun decodeHeadersJson(raw: String): Map<String, String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return emptyMap()
            return runCatching {
                val obj = JSONObject(trimmed)
                val map = linkedMapOf<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = obj.optString(key).trim()
                    if (key.isNotBlank() && value.isNotBlank()) map[key] = value
                }
                map
            }.getOrDefault(emptyMap())
        }

        private fun encodeCategoriesTokens(categories: Set<KidsCategory>): String =
            categories.joinToString(separator = "|", prefix = "|", postfix = "|") { it.key }

        private fun decodeCategoriesTokens(tokens: String): Set<KidsCategory> =
            tokens.split('|')
                .asSequence()
                .filter { it.isNotBlank() }
                .mapNotNull { key -> KidsCategory.entries.firstOrNull { it.key == key } }
                .toSet()
    }

    val stats: Flow<KidsIndexStats> = combine(
        kidsDao.observePlayableCount(),
        kidsDao.observeSourceCount(),
        kidsDao.observeGuideCount(),
        kidsDao.observeMatchedSubscriptionsCount(),
        kidsDao.observeLastUpdatedAtMs()
    ) { playable, sources, guide, matchedSubs, updatedAt ->
        KidsIndexStats(
            totalPlayableChannels = playable,
            totalSources = sources,
            totalGuideEntries = guide,
            matchedSubscriptions = matchedSubs,
            lastIndexedAtMs = updatedAt ?: 0L
        )
    }

    fun pagedChannels(
        category: KidsCategory,
        mode: KidsFilterMode,
        query: String
    ): Flow<PagingData<KidsChannelCardUi>> {
        val modeKey = when (mode) {
            KidsFilterMode.ALL -> "ALL"
            KidsFilterMode.PLAYABLE_ONLY -> "PLAYABLE"
            KidsFilterMode.GLOBAL_GUIDE -> "GUIDE"
        }
        val cleanQuery = query.trim()
        return Pager(
            config = PagingConfig(
                pageSize = PAGE_SIZE,
                prefetchDistance = PREFETCH_DISTANCE,
                enablePlaceholders = false,
                initialLoadSize = PAGE_SIZE
            ),
            pagingSourceFactory = {
                kidsDao.pagingChannels(
                    categoryKey = category.key,
                    mode = modeKey,
                    query = cleanQuery
                )
            }
        ).flow.map { pagingData ->
            pagingData.map { it.toCardUi() }
        }
    }

    /**
     * Dynamically calculates category counts for the selected filter mode and hides empty
     * categories (always keeping [KidsCategory.ALL] visible).
     */
    fun observeCategoryCounts(mode: KidsFilterMode): Flow<List<KidsCategoryCount>> {
        return kidsDao.observeAllChannelsForStats().map { all ->
            val playableMap = mutableMapOf<KidsCategory, Int>()
            val guideMap = mutableMapOf<KidsCategory, Int>()
            var totalPlayable = 0
            var totalGuide = 0

            for (ch in all) {
                val cats = decodeCategoriesTokens(ch.categoriesTokens)
                if (ch.hasPlayableSource) {
                    totalPlayable++
                    for (c in cats) playableMap[c] = (playableMap[c] ?: 0) + 1
                } else {
                    totalGuide++
                    for (c in cats) guideMap[c] = (guideMap[c] ?: 0) + 1
                }
            }

            KidsCategory.entries
                .sortedBy { it.sortOrder }
                .map { cat ->
                    if (cat == KidsCategory.ALL) {
                        KidsCategoryCount(cat, totalPlayable, totalGuide)
                    } else {
                        KidsCategoryCount(
                            category = cat,
                            playableCount = playableMap[cat] ?: 0,
                            guideCount = guideMap[cat] ?: 0
                        )
                    }
                }
                .filter { count ->
                    if (count.category == KidsCategory.ALL) {
                        true
                    } else when (mode) {
                        KidsFilterMode.ALL -> count.totalCount > 0
                        KidsFilterMode.PLAYABLE_ONLY -> count.playableCount > 0
                        KidsFilterMode.GLOBAL_GUIDE -> count.guideCount > 0
                    }
                }
        }
    }

    /**
     * Scans ALL saved subscriptions in batches on [Dispatchers.IO], classifies multilingual
     * kids channels (strictly excluding adult/sports/news/horror/gambling), merges duplicates
     * into canonical channels while preserving every source, adds unmatched active global
     * directory entries as honest Guide-only cards (zero fake URLs), and atomically swaps
     * the NISOU KIDS index database.
     */
    suspend fun refreshFullIndex(
        extraHeadersBySourceId: Map<String, Map<String, String>> = emptyMap()
    ): KidsIndexStats = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val subscriptions = masterDao.getAllOnce()

        // Preserve user favorites and previously cached headers/EPG across re-index runs
        val existingFavKeys = kidsDao.getFavoriteChannels().map { it.canonicalKey }.toSet()
        val existingSourcesById = kidsDao.getAllSourcesOnce().associateBy { it.sourceId }

        data class ChannelAccumulator(
            val canonicalKey: String,
            var displayName: String,
            var logoUrl: String,
            val primaryCategory: KidsCategory,
            val categories: MutableSet<KidsCategory>,
            val languageTag: String,
            val region: String,
            val accessType: KidsAccessType,
            val ageGroup: KidsAgeGroup,
            val sources: MutableList<KidsSourceEntity>,
            var epgCurrent: String?,
            var epgNext: String?
        )

        val merged = linkedMapOf<String, ChannelAccumulator>()
        val matchedSubIds = mutableSetOf<Long>()

        for (sub in subscriptions) {
            if (com.example.core.data.SubscriptionRepository.isMergedEntity(sub)) continue
            val mediaDao = dbManager.databaseFor(sub.id).mediaItemDao()
            var offset = 0
            while (true) {
                val batch = mediaDao.readBatch(limit = SCAN_BATCH_SIZE, offset = offset)
                if (batch.isEmpty()) break

                for (item in batch) {
                    val mediaType = runCatching { MediaType.valueOf(item.mediaType) }
                        .getOrDefault(MediaType.LIVE)
                    val classification = KidsChannelClassifier.classify(
                        title = item.title,
                        category = item.category,
                        languageHint = item.languageTag,
                        mediaType = mediaType,
                        existingSectionTag = item.sectionTag
                    ) ?: continue

                    val cleanUrl = item.streamUrl.trim()
                    if (cleanUrl.isBlank()) continue

                    val sourceId = "${sub.id}_${item.id}"
                    val prevSource = existingSourcesById[sourceId]
                    val mergedHeaders = extraHeadersBySourceId[sourceId]
                        ?: prevSource?.httpHeadersJson?.let(::decodeHeadersJson)
                        ?: emptyMap()

                    val sourceEntity = KidsSourceEntity(
                        sourceId = sourceId,
                        canonicalKey = classification.canonicalKey,
                        subscriptionId = sub.id,
                        subscriptionName = sub.name,
                        protocolType = sub.protocolType,
                        mediaItemId = item.id,
                        title = item.title.trim(),
                        streamUrl = cleanUrl,
                        logoUrl = item.logoUrl.trim(),
                        category = item.category.trim(),
                        languageTag = classification.languageTag,
                        mediaType = mediaType.name,
                        httpHeadersJson = encodeHeadersJson(mergedHeaders),
                        isFavorite = item.isFavorite || prevSource?.isFavorite == true,
                        epgCurrent = prevSource?.epgCurrent,
                        epgNext = prevSource?.epgNext,
                        updatedAtMs = now
                    )

                    matchedSubIds.add(sub.id)

                    val acc = merged.getOrPut(classification.canonicalKey) {
                        ChannelAccumulator(
                            canonicalKey = classification.canonicalKey,
                            displayName = classification.displayName,
                            logoUrl = sourceEntity.logoUrl,
                            primaryCategory = classification.primaryCategory,
                            categories = linkedSetOf(),
                            languageTag = classification.languageTag,
                            region = classification.region,
                            accessType = classification.accessType,
                            ageGroup = classification.ageGroup,
                            sources = mutableListOf(),
                            epgCurrent = prevSource?.epgCurrent,
                            epgNext = prevSource?.epgNext
                        )
                    }
                    acc.categories.addAll(classification.categories)
                    if (acc.logoUrl.isBlank() && sourceEntity.logoUrl.isNotBlank()) {
                        acc.logoUrl = sourceEntity.logoUrl
                    }
                    if (acc.epgCurrent.isNullOrBlank() && !sourceEntity.epgCurrent.isNullOrBlank()) {
                        acc.epgCurrent = sourceEntity.epgCurrent
                    }
                    if (acc.epgNext.isNullOrBlank() && !sourceEntity.epgNext.isNullOrBlank()) {
                        acc.epgNext = sourceEntity.epgNext
                    }
                    // Deduplicate identical stream URLs within the exact same subscription
                    if (acc.sources.none { it.sourceId == sourceEntity.sourceId }) {
                        acc.sources.add(sourceEntity)
                    }
                }

                if (batch.size < SCAN_BATCH_SIZE) break
                offset += batch.size
            }
        }

        val allSources = mutableListOf<KidsSourceEntity>()
        val allChannels = mutableListOf<KidsChannelEntity>()

        for (acc in merged.values) {
            val isFav = acc.canonicalKey in existingFavKeys || acc.sources.any { it.isFavorite }
            allSources.addAll(acc.sources)
            allChannels.add(
                KidsChannelEntity(
                    canonicalKey = acc.canonicalKey,
                    displayName = acc.displayName,
                    logoUrl = acc.logoUrl,
                    primaryCategory = acc.primaryCategory.key,
                    categoriesTokens = encodeCategoriesTokens(acc.categories),
                    languageTag = acc.languageTag,
                    region = acc.region,
                    accessType = acc.accessType.code,
                    sourceCount = acc.sources.size,
                    isFavorite = isFav,
                    hasPlayableSource = acc.sources.isNotEmpty(),
                    ageGroup = acc.ageGroup.code,
                    epgCurrent = acc.epgCurrent,
                    epgNext = acc.epgNext,
                    updatedAtMs = now
                )
            )
        }

        // Add unmatched active-market global directory entries honestly as Guide-only (zero fake URLs)
        var guideCount = 0
        for (dir in KidsGlobalDirectory.activeEntries) {
            if (!dir.isActiveMarket || merged.containsKey(dir.canonicalKey)) continue
            val categories = linkedSetOf(dir.primaryCategory).apply {
                addAll(dir.secondaryCategories)
                when (dir.language) {
                    "AR" -> add(KidsCategory.ARABIC_KIDS)
                    "FR" -> add(KidsCategory.FRENCH_KIDS)
                    "EN" -> add(KidsCategory.ENGLISH_KIDS)
                    else -> add(KidsCategory.INTERNATIONAL_KIDS)
                }
            }
            allChannels.add(
                KidsChannelEntity(
                    canonicalKey = dir.canonicalKey,
                    displayName = dir.displayName,
                    logoUrl = "",
                    primaryCategory = dir.primaryCategory.key,
                    categoriesTokens = encodeCategoriesTokens(categories),
                    languageTag = dir.language,
                    region = dir.region,
                    accessType = dir.accessType.code,
                    sourceCount = 0,
                    isFavorite = dir.canonicalKey in existingFavKeys,
                    hasPlayableSource = false,
                    ageGroup = when (dir.primaryCategory) {
                        KidsCategory.PRESCHOOL_BABY -> KidsAgeGroup.PRESCHOOL_2_5.code
                        KidsCategory.ANIME_ANIMATION -> KidsAgeGroup.YOUTH_10_PLUS.code
                        KidsCategory.CARTOON_CHANNELS,
                        KidsCategory.CARTOON_NETWORKS,
                        KidsCategory.NICKELODEON,
                        KidsCategory.DISNEY_ANIMATION,
                        KidsCategory.EDUCATIONAL_KIDS -> KidsAgeGroup.KIDS_6_9.code
                        else -> KidsAgeGroup.ALL_AGES.code
                    },
                    epgCurrent = null,
                    epgNext = null,
                    updatedAtMs = now
                )
            )
            guideCount++
        }

        kidsDao.replaceFullIndex(allChannels, allSources, chunkSize = SCAN_BATCH_SIZE)

        KidsIndexStats(
            totalPlayableChannels = merged.size,
            totalSources = allSources.size,
            totalGuideEntries = guideCount,
            matchedSubscriptions = matchedSubIds.size,
            lastIndexedAtMs = now
        )
    }

    suspend fun getSourcesForChannel(canonicalKey: String): List<KidsChannelSourceUi> =
        withContext(Dispatchers.IO) {
            kidsDao.getSourcesForChannel(canonicalKey).map { it.toSourceUi() }
        }

    suspend fun toggleFavorite(canonicalKey: String, currentFavorite: Boolean) =
        withContext(Dispatchers.IO) {
            val next = !currentFavorite
            kidsDao.setChannelFavorite(canonicalKey, next)
            val sources = kidsDao.getSourcesForChannel(canonicalKey)
            for (src in sources) {
                kidsDao.setSourceFavorite(src.sourceId, next)
                runCatching {
                    dbManager.databaseFor(src.subscriptionId).mediaItemDao()
                        .setFavorite(src.mediaItemId, next)
                }
            }
        }

    /**
     * Fetches short EPG (current & next program) on demand for a single selected Xtream LIVE source.
     * Gracefully returns null for M3U, Stalker, VOD, or unreachable panels without spamming APIs.
     */
    suspend fun fetchAndCacheEpg(
        source: KidsChannelSourceUi,
        settings: UserSettings
    ): KidsEpgInfo? = withContext(Dispatchers.IO) {
        if (source.mediaType != MediaType.LIVE) return@withContext null
        if (!source.protocolType.equals(ProtocolType.XTREAM.name, ignoreCase = true)) {
            return@withContext null
        }
        val sub: SubscriptionEntity = masterDao.getById(source.subscriptionId) ?: return@withContext null
        val serverUrl = SubscriptionCrypto.decrypt(sub.encryptedServerUrl)
        val username = SubscriptionCrypto.decrypt(sub.encryptedUsername)
        val password = SubscriptionCrypto.decrypt(sub.encryptedPassword)
        if (serverUrl.isBlank() || username.isBlank() || password.isBlank()) return@withContext null

        val timeoutSec = settings.connectionTimeoutSec.coerceIn(4, 10)
        val client = NisouHttpClient.create(
            timeoutSeconds = timeoutSec,
            customDnsHost = settings.effectiveDnsConfig
        )
        try {
            val info = KidsEpgHelper.fetchShortEpg(
                client = client,
                serverBaseUrl = serverUrl,
                username = username,
                password = password,
                streamUrl = source.streamUrl
            )
            if (info != null && info.hasData) {
                val cur = formatEpgLabel(info.currentTitle, info.currentTimeRange)
                val nxt = formatEpgLabel(info.nextTitle, info.nextTimeRange)
                kidsDao.updateSourceEpg(source.sourceId, cur, nxt)
                kidsDao.updateChannelEpg(source.canonicalKey, cur, nxt)
            }
            info
        } finally {
            runCatching { client.dispatcher.cancelAll() }
            runCatching { client.connectionPool.evictAll() }
            runCatching { client.dispatcher.executorService.shutdown() }
        }
    }

    private fun formatEpgLabel(title: String, range: String): String? {
        if (title.isBlank()) return null
        return if (range.isNotBlank()) "$range · $title" else title
    }

    private fun KidsChannelEntity.toCardUi(): KidsChannelCardUi = KidsChannelCardUi(
        canonicalKey = canonicalKey,
        displayName = displayName,
        logoUrl = logoUrl,
        primaryCategory = KidsCategory.fromKey(primaryCategory),
        categories = decodeCategoriesTokens(categoriesTokens),
        languageTag = languageTag,
        region = region,
        accessType = KidsAccessType.fromCode(accessType),
        sourceCount = sourceCount,
        isFavorite = isFavorite,
        hasPlayableSource = hasPlayableSource,
        ageGroup = KidsAgeGroup.fromCode(ageGroup),
        epgCurrent = epgCurrent,
        epgNext = epgNext
    )

    private fun KidsSourceEntity.toSourceUi(): KidsChannelSourceUi = KidsChannelSourceUi(
        sourceId = sourceId,
        canonicalKey = canonicalKey,
        subscriptionId = subscriptionId,
        subscriptionName = subscriptionName,
        protocolType = protocolType,
        mediaItemId = mediaItemId,
        title = title,
        streamUrl = streamUrl,
        logoUrl = logoUrl,
        category = category,
        languageTag = languageTag,
        mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.LIVE),
        httpHeaders = decodeHeadersJson(httpHeadersJson),
        isFavorite = isFavorite,
        epgCurrent = epgCurrent,
        epgNext = epgNext
    )
}
