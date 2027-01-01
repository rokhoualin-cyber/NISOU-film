package com.example.core.free

import androidx.annotation.StringRes
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.example.R
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.toEntity
import com.example.core.data.toUi
import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.UserSettings
import com.example.core.network.IptvErrorMapper
import com.example.core.network.M3uParser
import com.example.core.network.NisouHttpClient
import com.example.core.security.RedactedLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.InputStreamReader

/**
 * Physically isolated database ID for the dedicated Free TV (iptv-org) channels catalog.
 * Because it is negative and never stored in MasterDatabase, free channels stay strictly
 * separate from user IPTV subscriptions and work offline once cached.
 */
const val FREE_TV_SUB_ID: Long = -100L

enum class FreeTvPack(
    val key: String,
    val url: String,
    val sectionTag: String,
    val defaultLang: String,
    @StringRes val labelRes: Int
) {
    ARABIC(
        key = "arabic",
        url = "https://iptv-org.github.io/iptv/languages/ara.m3u",
        sectionTag = "FREE_ARABIC",
        defaultLang = "AR",
        labelRes = R.string.free_tv_pack_arabic
    ),
    FRENCH(
        key = "french",
        url = "https://iptv-org.github.io/iptv/languages/fra.m3u",
        sectionTag = "FREE_FRENCH",
        defaultLang = "FR",
        labelRes = R.string.free_tv_pack_french
    ),
    SPORTS(
        key = "sports",
        url = "https://iptv-org.github.io/iptv/categories/sports.m3u",
        sectionTag = "FREE_SPORTS",
        defaultLang = "",
        labelRes = R.string.free_tv_pack_sports
    ),
    NEWS(
        key = "news",
        url = "https://iptv-org.github.io/iptv/categories/news.m3u",
        sectionTag = "FREE_NEWS",
        defaultLang = "",
        labelRes = R.string.free_tv_pack_news
    ),
    KIDS(
        key = "kids",
        url = "https://iptv-org.github.io/iptv/categories/kids.m3u",
        sectionTag = "FREE_KIDS",
        defaultLang = "",
        labelRes = R.string.free_tv_pack_kids
    ),
    DOCUMENTARY(
        key = "documentary",
        url = "https://iptv-org.github.io/iptv/categories/documentary.m3u",
        sectionTag = "FREE_DOCUMENTARY",
        defaultLang = "",
        labelRes = R.string.free_tv_pack_documentary
    ),
    ENTERTAINMENT(
        key = "entertainment",
        url = "https://iptv-org.github.io/iptv/categories/entertainment.m3u",
        sectionTag = "FREE_ENTERTAINMENT",
        defaultLang = "",
        labelRes = R.string.free_tv_pack_entertainment
    ),
    MOVIES(
        key = "movies",
        url = "https://iptv-org.github.io/iptv/categories/movies.m3u",
        sectionTag = "FREE_MOVIES",
        defaultLang = "",
        labelRes = R.string.free_tv_pack_movies
    ),
    ALL(
        key = "all",
        url = "https://iptv-org.github.io/iptv/index.m3u",
        sectionTag = "FREE_ALL",
        defaultLang = "",
        labelRes = R.string.free_tv_pack_all
    )
}

data class FreeSyncResult(
    val pack: FreeTvPack,
    val importedCount: Int,
    val error: IptvError? = null
)

/**
 * Streams and caches official, publicly available free-to-air IPTV M3U playlists from iptv-org.
 * Uses bounded batch inserts (zero fixed channel cap) and preserves user favorites across refreshes.
 */
class FreeChannelsRepository(
    private val dbManager: SubscriptionDatabaseManager
) {
    private val dao get() = dbManager.databaseFor(FREE_TV_SUB_ID).mediaItemDao()

    fun observeTotalCount(): Flow<Int> = dao.observeTotalCount()

    fun observePackCounts(): Flow<Map<String, Int>> =
        dao.observeCountsBySection().map { rows ->
            rows.associate { it.category to it.itemCount }
        }

    fun pagedChannels(
        pack: FreeTvPack?,
        favoritesOnly: Boolean,
        searchQuery: String
    ): Flow<PagingData<MediaItemUi>> {
        val sectionFilter = pack?.sectionTag.orEmpty()
        val cleanQuery = searchQuery.trim()
        return Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 12, enablePlaceholders = false),
            pagingSourceFactory = {
                dao.pagingFreeChannels(
                    section = sectionFilter,
                    favoritesOnly = favoritesOnly,
                    query = cleanQuery
                )
            }
        ).flow.map { data -> data.map { it.toUi(FREE_TV_SUB_ID) } }
    }

    suspend fun toggleFavorite(item: MediaItemUi) = withContext(Dispatchers.IO) {
        dao.setFavorite(item.id, !item.isFavorite)
    }

    suspend fun importFromReader(
        pack: FreeTvPack,
        reader: java.io.Reader
    ): Int = withContext(Dispatchers.IO) {
        M3uParser.parseStreaming(
            reader = reader,
            subscriptionId = FREE_TV_SUB_ID,
            batchSize = 400
        ) { batch ->
            val normalized = batch.map { item ->
                val cleanUrl = item.streamUrl.trim()
                val stableFreeId = M3uParser.stableId(FREE_TV_SUB_ID, "${pack.key}|$cleanUrl")
                item.copy(
                    id = stableFreeId,
                    subscriptionId = FREE_TV_SUB_ID,
                    streamUrl = cleanUrl,
                    sectionTag = pack.sectionTag,
                    mediaType = MediaType.LIVE,
                    allowsDownload = false,
                    languageTag = if (pack.defaultLang.isNotBlank()) pack.defaultLang else item.languageTag
                ).toEntity()
            }
            dao.upsertBatchPreservingUserData(normalized)
        }
    }

    suspend fun syncPack(
        pack: FreeTvPack,
        settings: UserSettings,
        dnsBackendOverride: com.example.core.network.DnsLookupBackend? = null
    ): FreeSyncResult = withContext(Dispatchers.IO) {
        val readTimeout = maxOf(settings.connectionTimeoutSec, 45).coerceIn(30, 90)
        val client = NisouHttpClient.create(
            timeoutSeconds = settings.connectionTimeoutSec,
            customDnsHost = settings.effectiveDnsConfig,
            dnsBackendOverride = dnsBackendOverride,
            readTimeoutSeconds = readTimeout,
            forceHttp11 = true,
            disableGzip = true
        )
        try {
            val req = Request.Builder()
                .url(pack.url)
                .header("Connection", "close")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val snippet = NisouHttpClient.extractErrorSnippet(resp)
                    val retryAfter = NisouHttpClient.parseRetryAfterSeconds(resp)
                    RedactedLogger.logHttpEvent("FREE_TV_${pack.key.uppercase()}", pack.url, resp.code, snippet)
                    return@withContext FreeSyncResult(
                        pack = pack,
                        importedCount = 0,
                        error = IptvErrorMapper.fromHttpCode(
                            code = resp.code,
                            contextHint = "Free TV (${pack.key})",
                            serverSnippet = snippet,
                            retryAfterSec = retryAfter
                        )
                    )
                }
                RedactedLogger.logHttpEvent("FREE_TV_${pack.key.uppercase()}", pack.url, resp.code)
                val stream = resp.body?.byteStream()
                    ?: return@withContext FreeSyncResult(pack, 0, IptvError.EmptyResponse())
                val count = InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                    importFromReader(pack, reader)
                }
                if (count == 0) {
                    FreeSyncResult(pack, 0, IptvError.EmptyResponse())
                } else {
                    FreeSyncResult(pack, count, null)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            FreeSyncResult(pack, 0, IptvErrorMapper.fromThrowable(t))
        } finally {
            runCatching { client.dispatcher.cancelAll() }
            runCatching { client.connectionPool.evictAll() }
            runCatching { client.dispatcher.executorService.shutdown() }
        }
    }
}
