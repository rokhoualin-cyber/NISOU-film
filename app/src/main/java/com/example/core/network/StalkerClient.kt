package com.example.core.network

import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.VerificationStepResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Stalker Portal / MAG Middleware client supporting flexible MAC normalization,
 * multiple portal API endpoint layouts (/server/load.php, /stalker_portal/server/load.php, /portal.php),
 * handshake token acquisition, get_profile validation, and 2-3 channel fast verification.
 */
class StalkerClient(private val httpClient: OkHttpClient) {
    // Keep portal-issued PHP/session cookies isolated by host + MAC between handshake and API calls.
    private val sessionCookies = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, String>>()

    suspend fun verifyFast(
        rawPortalUrl: String,
        rawMacAddress: String
    ): VerificationStepResult = withContext(Dispatchers.IO) {
        val base = NisouHttpClient.validateUrl(rawPortalUrl).getOrElse {
            return@withContext VerificationStepResult(
                error = IptvError.InvalidUrl(it.message ?: "Invalid Stalker portal URL")
            )
        }
        val usesHttp = base.startsWith("http://", ignoreCase = true)
        val cleanMac = NisouHttpClient.normalizeMacAddress(rawMacAddress)
            ?: return@withContext VerificationStepResult(
                usesPlainHttp = usesHttp,
                error = IptvError.InvalidMac("Invalid MAC format. Use 12 hex digits like 00:1A:79:AA:BB:CC.")
            )

        val candidates = candidateEndpoints(base)
        var resolvedEndpoint: String? = null
        var token: String? = null
        var lastError: IptvError? = null

        for (endpoint in candidates) {
            val (tok, err) = handshake(endpoint, cleanMac)
            if (!tok.isNullOrBlank() && err == null) {
                resolvedEndpoint = endpoint
                token = tok
                break
            }
            lastError = err
            // Stop scanning candidate paths if server itself is unreachable or blocked auth
            if (err is IptvError.DnsFailure || err is IptvError.ConnectionRefused ||
                err is IptvError.ConnectTimeout || err is IptvError.TlsError || err is IptvError.WafBlocked
            ) {
                break
            }
        }

        if (resolvedEndpoint == null || token.isNullOrBlank()) {
            val err = lastError ?: IptvError.StalkerTokenFailure()
            val reachable = err !is IptvError.DnsFailure && err !is IptvError.ConnectionRefused &&
                err !is IptvError.ServerUnavailable && err !is IptvError.ConnectTimeout
            return@withContext VerificationStepResult(
                serverReachable = reachable,
                httpReachable = reachable,
                usesPlainHttp = usesHttp,
                error = err,
                failedStage = if (reachable) "Auth" else "HTTP",
                httpStatusCode = err.httpStatusCode
            )
        }

        // Step 2: Check portal profile to confirm MAC authorization
        val profileUrl = "$resolvedEndpoint?type=stb&action=get_profile&JsHttpRequest=1-xml"
        var (profileBody, profileErr) = executeStalkerGet(profileUrl, cleanMac, token)
        // Some portals invalidate the first handshake token before get_profile. Refresh once,
        // then retry the exact profile request with the newly issued token and session cookies.
        if (profileErr is IptvError.StalkerTokenFailure) {
            val (freshToken, refreshErr) = handshake(resolvedEndpoint, cleanMac)
            if (!freshToken.isNullOrBlank() && refreshErr == null) {
                token = freshToken
                val retry = executeStalkerGet(profileUrl, cleanMac, freshToken)
                profileBody = retry.first
                profileErr = retry.second
            }
        }
        if (profileErr != null) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = false,
                usesPlainHttp = usesHttp,
                error = profileErr,
                failedStage = "Auth",
                httpStatusCode = profileErr.httpStatusCode
            )
        }
        val profileBlocked = profileBody?.contains("\"blocked\":1", true) == true
        if (profileBlocked) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = false,
                usesPlainHttp = usesHttp,
                error = IptvError.SessionExpired(),
                failedStage = "Auth"
            )
        }

        kotlinx.coroutines.delay(250L)

        // Step 3: Probe tiny live sample (max 3 channels)
        val (items, listErr) = fetchChannelsInternal(-1L, resolvedEndpoint, cleanMac, token, maxItems = 3)
        if (listErr != null) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = true,
                usesPlainHttp = usesHttp,
                error = listErr,
                failedStage = "Live",
                httpStatusCode = listErr.httpStatusCode
            )
        }
        if (items.isEmpty()) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = true,
                usesPlainHttp = usesHttp,
                error = IptvError.EmptyResponse("Portal connected, but returned 0 channels."),
                failedStage = "Live"
            )
        }

        val protoNote = if (usesHttp) " (Unencrypted HTTP)" else " (HTTPS)"
        VerificationStepResult(
            serverReachable = true,
            httpReachable = true,
            authValid = true,
            sampleStreamsVerified = items.size,
            usesPlainHttp = usesHttp,
            summaryMessage = "Stalker handshake, MAG profile & ${items.size} sample channels verified$protoNote.",
            httpStatusCode = 200
        )
    }

    suspend fun fetchLiveChannels(
        subscriptionId: Long,
        rawPortalUrl: String,
        rawMacAddress: String,
        maxItems: Int = Int.MAX_VALUE
    ): Pair<List<MediaItemUi>, IptvError?> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<MediaItemUi>()
        val res = fetchTypeStreaming(
            subscriptionId = subscriptionId,
            rawPortalUrl = rawPortalUrl,
            rawMacAddress = rawMacAddress,
            stalkerType = "itv",
            mediaType = MediaType.LIVE,
            categoryPrefix = "STALKER",
            batchSize = 400,
            maxItems = maxItems
        ) { batch -> collected.addAll(batch) }
        collected to res.error
    }

    suspend fun fetchLiveChannelsStreaming(
        subscriptionId: Long,
        rawPortalUrl: String,
        rawMacAddress: String,
        batchSize: Int = 400,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): StalkerSyncResult = withContext(Dispatchers.IO) {
        fetchTypeStreaming(
            subscriptionId = subscriptionId,
            rawPortalUrl = rawPortalUrl,
            rawMacAddress = rawMacAddress,
            stalkerType = "itv",
            mediaType = MediaType.LIVE,
            categoryPrefix = "STALKER",
            batchSize = batchSize,
            maxItems = Int.MAX_VALUE,
            onBatch = onBatch
        )
    }

    suspend fun fetchVodStreaming(
        subscriptionId: Long,
        rawPortalUrl: String,
        rawMacAddress: String,
        batchSize: Int = 400,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): StalkerSyncResult = withContext(Dispatchers.IO) {
        fetchTypeStreaming(
            subscriptionId = subscriptionId,
            rawPortalUrl = rawPortalUrl,
            rawMacAddress = rawMacAddress,
            stalkerType = "vod",
            mediaType = MediaType.MOVIE,
            categoryPrefix = "MOVIES",
            batchSize = batchSize,
            maxItems = Int.MAX_VALUE,
            onBatch = onBatch
        )
    }

    suspend fun fetchSeriesStreaming(
        subscriptionId: Long,
        rawPortalUrl: String,
        rawMacAddress: String,
        batchSize: Int = 400,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): StalkerSyncResult = withContext(Dispatchers.IO) {
        fetchTypeStreaming(
            subscriptionId = subscriptionId,
            rawPortalUrl = rawPortalUrl,
            rawMacAddress = rawMacAddress,
            stalkerType = "series",
            mediaType = MediaType.SERIES,
            categoryPrefix = "SERIES",
            batchSize = batchSize,
            maxItems = Int.MAX_VALUE,
            onBatch = onBatch
        )
    }

    private suspend fun fetchTypeStreaming(
        subscriptionId: Long,
        rawPortalUrl: String,
        rawMacAddress: String,
        stalkerType: String,
        mediaType: MediaType,
        categoryPrefix: String,
        batchSize: Int,
        maxItems: Int,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): StalkerSyncResult {
        val base = NisouHttpClient.validateUrl(rawPortalUrl).getOrElse {
            return StalkerSyncResult(0, false, IptvError.InvalidUrl(it.message ?: "Invalid URL"))
        }
        val cleanMac = NisouHttpClient.normalizeMacAddress(rawMacAddress)
            ?: return StalkerSyncResult(0, false, IptvError.InvalidMac())

        var resolvedEndpoint: String? = null
        var token: String? = null
        var lastError: IptvError? = null

        for (endpoint in candidateEndpoints(base)) {
            val (tok, err) = handshake(endpoint, cleanMac)
            if (!tok.isNullOrBlank() && err == null) {
                resolvedEndpoint = endpoint
                token = tok
                break
            }
            lastError = err
            if (err is IptvError.DnsFailure || err is IptvError.ConnectionRefused ||
                err is IptvError.ConnectTimeout || err is IptvError.TlsError || err is IptvError.WafBlocked
            ) {
                break
            }
        }
        if (resolvedEndpoint == null || token.isNullOrBlank()) {
            return StalkerSyncResult(0, false, lastError ?: IptvError.StalkerTokenFailure())
        }

        val first = fetchPaginatedInternal(
            subscriptionId = subscriptionId,
            endpoint = resolvedEndpoint,
            mac = cleanMac,
            initialToken = token,
            stalkerType = stalkerType,
            mediaType = mediaType,
            categoryPrefix = categoryPrefix,
            batchSize = batchSize,
            maxItems = maxItems,
            onBatch = onBatch
        )
        return first
    }

    /**
     * Resolves a Stalker channel command via type=itv&action=create_link to obtain a fresh
     * tokenized stream URL (required by many Ministra/Stalker panels that return HTTP 456/403 on raw cmd).
     */
    suspend fun resolvePlayableStream(
        rawPortalUrl: String,
        rawMacAddress: String,
        rawCmd: String,
        mediaType: MediaType = MediaType.LIVE
    ): ResolvedStalkerStream? = withContext(Dispatchers.IO) {
        val base = NisouHttpClient.validateUrl(rawPortalUrl).getOrNull() ?: return@withContext null
        val cleanMac = NisouHttpClient.normalizeMacAddress(rawMacAddress) ?: return@withContext null
        var resolvedEndpoint: String? = null
        var token: String? = null
        for (endpoint in candidateEndpoints(base)) {
            val (tok, err) = handshake(endpoint, cleanMac)
            if (!tok.isNullOrBlank() && err == null) {
                resolvedEndpoint = endpoint
                token = tok
                break
            }
            if (err is IptvError.DnsFailure || err is IptvError.ConnectionRefused ||
                err is IptvError.ConnectTimeout || err is IptvError.TlsError || err is IptvError.WafBlocked
            ) {
                break
            }
        }
        val endpoint = resolvedEndpoint ?: return@withContext null
        val tok = token ?: return@withContext null
        val stalkerType = when (mediaType) {
            MediaType.MOVIE -> "vod"
            MediaType.SERIES -> "series"
            MediaType.LIVE -> "itv"
        }
        val encodedCmd = URLEncoder.encode(rawCmd.trim(), "UTF-8")
        val url = "$endpoint?type=$stalkerType&action=create_link&cmd=$encodedCmd&series=&forced_storage=undefined&disable_ad=0&download=0&JsHttpRequest=1-xml"
        var (body, err) = executeStalkerGet(url, cleanMac, tok)
        if (err is IptvError.StalkerTokenFailure) {
            val (refreshedToken, refreshErr) = handshake(endpoint, cleanMac)
            if (!refreshedToken.isNullOrBlank() && refreshErr == null) {
                val retry = executeStalkerGet(url, cleanMac, refreshedToken)
                body = retry.first
                err = retry.second
            }
        }
        if (err != null || body.isNullOrBlank()) return@withContext null
        val cmd = runCatching {
            JSONObject(body).optJSONObject("js")?.optString("cmd")
        }.getOrNull()?.replace(Regex("^ffrt\\s+|^ffmpeg\\s+"), "")?.trim()
        val streamUrl = cmd?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?: return@withContext null

        // Portal session cookies are sensitive and must never be forwarded to a different host.
        // The MAG MAC cookie and Bearer token are deliberately excluded from media requests.
        val portalHost = runCatching { java.net.URL(endpoint).host }.getOrNull()
        val streamHost = runCatching { java.net.URL(streamUrl).host }.getOrNull()
        val safeHeaders = if (!portalHost.isNullOrBlank() && portalHost.equals(streamHost, ignoreCase = true)) {
            val cookieKey = "$portalHost|$cleanMac"
            val cookies = sessionCookies[cookieKey].orEmpty()
            cookies.entries
                .filter { it.key.isNotBlank() }
                .takeIf { it.isNotEmpty() }
                ?.let { entries -> mapOf("Cookie" to entries.joinToString("; ") { "${it.key}=${it.value}" }) }
                .orEmpty()
        } else {
            emptyMap()
        }
        ResolvedStalkerStream(url = streamUrl, httpHeaders = safeHeaders)
    }

    private fun candidateEndpoints(base: String): List<String> {
        val clean = base.trimEnd('/')
        return when {
            clean.endsWith("load.php", true) || clean.endsWith("portal.php", true) -> listOf(clean)
            clean.endsWith("/c", true) -> {
                val root = clean.removeSuffix("/c")
                listOf(
                    "$root/server/load.php",
                    "$root/stalker_portal/server/load.php",
                    "$root/portal.php"
                )
            }
            else -> listOf(
                "$clean/server/load.php",
                "$clean/stalker_portal/server/load.php",
                "$clean/c/server/load.php",
                "$clean/portal.php"
            )
        }
    }

    private suspend fun handshake(endpoint: String, mac: String): Pair<String?, IptvError?> {
        val url = "$endpoint?type=stb&action=handshake&token=&JsHttpRequest=1-xml"
        val (body, err) = NisouHttpClient.withBoundedRetry(maxRetries = 1) {
            executeStalkerGet(url, mac, token = null)
        }
        if (err != null) return null to err
        val token = runCatching {
            JSONObject(body.orEmpty()).optJSONObject("js")?.optString("token")
        }.getOrNull()
        return if (token.isNullOrBlank()) {
            null to IptvError.StalkerTokenFailure("Portal did not return a valid Stalker token.")
        } else {
            token to null
        }
    }

    private suspend fun fetchPaginatedInternal(
        subscriptionId: Long,
        endpoint: String,
        mac: String,
        initialToken: String,
        stalkerType: String,
        mediaType: MediaType,
        categoryPrefix: String,
        batchSize: Int,
        maxItems: Int,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): StalkerSyncResult {
        var token = initialToken
        val effectiveBatch = batchSize.coerceIn(50, 1000)
        val seenIds = HashSet<String>()
        val batch = ArrayList<MediaItemUi>(effectiveBatch)
        var emittedTotal = 0

        suspend fun flushBatch() {
            if (batch.isNotEmpty()) {
                onBatch(batch.toList())
                batch.clear()
            }
        }

        suspend fun getWithTokenRefresh(url: String): Pair<String?, IptvError?> {
            var res = NisouHttpClient.withBoundedRetry(maxRetries = 1) {
                executeStalkerGet(url, mac, token)
            }
            if (res.second is IptvError.StalkerTokenFailure) {
                val (freshToken, freshErr) = handshake(endpoint, mac)
                if (!freshToken.isNullOrBlank() && freshErr == null) {
                    token = freshToken
                    res = executeStalkerGet(url, mac, token)
                }
            }
            return res
        }

        val categoryAction = if (stalkerType == "itv") "get_genres" else "get_categories"
        val categoryMap = runCatching {
            val catUrl = "$endpoint?type=$stalkerType&action=$categoryAction&JsHttpRequest=1-xml"
            val (catBody, catErr) = getWithTokenRefresh(catUrl)
            if (catErr == null && !catBody.isNullOrBlank()) parseStalkerCategoryMapJson(catBody) else emptyMap()
        }.getOrDefault(emptyMap())

        // For Live TV, attempt get_all_channels first; if it reports total_items > received or
        // fails/returns empty, follow get_ordered_list pagination until completion.
        var totalExpected: Int? = null
        var startPage = 1
        if (stalkerType == "itv") {
            val allUrl = "$endpoint?type=itv&action=get_all_channels&JsHttpRequest=1-xml"
            val (body, err) = getWithTokenRefresh(allUrl)
            if (err == null && !body.isNullOrBlank()) {
                val js = runCatching { JSONObject(body).optJSONObject("js") }.getOrNull()
                val dataArray = js?.optJSONArray("data")
                if (dataArray != null && dataArray.length() > 0) {
                    val reportedTotal = js.optInt("total_items", -1).takeIf { it > 0 }
                    totalExpected = reportedTotal
                    for (i in 0 until dataArray.length()) {
                        if (emittedTotal >= maxItems) break
                        val obj = dataArray.optJSONObject(i) ?: continue
                        val rawId = obj.optString("id").ifBlank { "${obj.optString("name")}|${obj.optString("cmd")}" }
                        if (!seenIds.add(rawId)) continue
                        val item = parseStalkerItem(subscriptionId, obj, rawId, mediaType, categoryPrefix, categoryMap) ?: continue
                        batch.add(item)
                        emittedTotal++
                        if (batch.size >= effectiveBatch) flushBatch()
                    }
                    flushBatch()
                    // Complete if we reached maxItems, or total_items was satisfied, or no pagination needed.
                    if (emittedTotal >= maxItems || reportedTotal == null || seenIds.size >= reportedTotal) {
                        return StalkerSyncResult(emittedTotal, completedAllPages = true, error = null)
                    }
                    // Otherwise continue with get_ordered_list to fetch any remaining pages.
                    val pageSize = js.optInt("max_page_items", 14).coerceAtLeast(1)
                    startPage = (seenIds.size / pageSize) + 1
                }
            } else if (err != null && emittedTotal == 0 && maxItems < Int.MAX_VALUE) {
                return StalkerSyncResult(0, completedAllPages = false, error = err)
            }
        }

        // Paginate via get_ordered_list until empty page, zero new IDs, or total_items reached.
        var page = startPage
        var lastError: IptvError? = null
        while (emittedTotal < maxItems) {
            val pageUrl = "$endpoint?type=$stalkerType&action=get_ordered_list&p=$page&JsHttpRequest=1-xml"
            val (body, err) = getWithTokenRefresh(pageUrl)
            if (err != null) {
                lastError = err
                break
            }
            val js = runCatching { JSONObject(body.orEmpty()).optJSONObject("js") }.getOrNull()
            val dataArray = js?.optJSONArray("data")
            if (dataArray == null || dataArray.length() == 0) {
                // Reached the end of available pages cleanly
                flushBatch()
                return if (emittedTotal == 0 && page == 1 && stalkerType == "itv") {
                    StalkerSyncResult(0, completedAllPages = true, error = IptvError.EmptyResponse())
                } else {
                    StalkerSyncResult(emittedTotal, completedAllPages = true, error = null)
                }
            }
            val reportedTotal = js.optInt("total_items", -1).takeIf { it > 0 }
            if (reportedTotal != null) totalExpected = reportedTotal

            var addedThisPage = 0
            for (i in 0 until dataArray.length()) {
                if (emittedTotal >= maxItems) break
                val obj = dataArray.optJSONObject(i) ?: continue
                val rawId = obj.optString("id").ifBlank { "${obj.optString("name")}|${obj.optString("cmd")}" }
                if (!seenIds.add(rawId)) continue
                val item = parseStalkerItem(subscriptionId, obj, rawId, mediaType, categoryPrefix, categoryMap) ?: continue
                batch.add(item)
                emittedTotal++
                addedThisPage++
                if (batch.size >= effectiveBatch) flushBatch()
            }
            flushBatch()

            if (addedThisPage == 0) {
                // Guard against broken panels returning the same page forever
                return StalkerSyncResult(emittedTotal, completedAllPages = true, error = null)
            }
            val expected = totalExpected
            if (expected != null && seenIds.size >= expected) {
                return StalkerSyncResult(emittedTotal, completedAllPages = true, error = null)
            }
            page++
        }
        flushBatch()
        val completed = lastError == null
        return StalkerSyncResult(
            itemCount = emittedTotal,
            completedAllPages = completed,
            error = lastError
        )
    }

    internal fun parseStalkerCategoryMapJson(rawJson: String): Map<String, String> = runCatching {
        val arr = JSONObject(rawJson).optJSONArray("js") ?: return@runCatching emptyMap()
        val map = LinkedHashMap<String, String>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val title = obj.optString("title").ifBlank { obj.optString("name") }.trim()
            if (id.isNotEmpty() && title.isNotEmpty() && !title.equals("all", ignoreCase = true) && id != "*") {
                map[id] = title
            }
        }
        map
    }.getOrDefault(emptyMap())

    private fun parseStalkerItem(
        subscriptionId: Long,
        obj: JSONObject,
        rawId: String,
        mediaType: MediaType,
        categoryPrefix: String,
        categoryMap: Map<String, String> = emptyMap()
    ): MediaItemUi? {
        val name = obj.optString("name").ifBlank { obj.optString("o_name") }.trim()
        val cmd = obj.optString("cmd").replace(Regex("^ffrt\\s+|^ffmpeg\\s+"), "").trim()
        if (name.isEmpty() || cmd.isEmpty()) return null
        val logo = obj.optString("logo").ifBlank { obj.optString("screenshot_uri") }
        val category = obj.optString("category_name").trim()
            .ifBlank { obj.optString("genre_name").trim() }
            .ifBlank { categoryMap[obj.optString("tv_genre_id").trim()].orEmpty() }
            .ifBlank { categoryMap[obj.optString("category_id").trim()].orEmpty() }
            .ifBlank { categoryMap[obj.optString("genre_id").trim()].orEmpty() }
            .ifBlank { categoryPrefix }
        val section = M3uParser.inferSectionTag(category, name, mediaType)
        val lang = M3uParser.inferLanguageTag(category, name)
        val year = obj.optString("year").take(4).toIntOrNull()
        return MediaItemUi(
            id = M3uParser.stableId(subscriptionId, "STALKER_${mediaType.name}_$rawId"),
            subscriptionId = subscriptionId,
            title = name,
            streamUrl = cmd,
            logoUrl = logo,
            category = category,
            sectionTag = section,
            languageTag = lang,
            mediaType = mediaType,
            year = year
        )
    }

    private suspend fun fetchChannelsInternal(
        subscriptionId: Long,
        endpoint: String,
        mac: String,
        token: String,
        maxItems: Int
    ): Pair<List<MediaItemUi>, IptvError?> {
        val collected = mutableListOf<MediaItemUi>()
        val res = fetchPaginatedInternal(
            subscriptionId = subscriptionId,
            endpoint = endpoint,
            mac = mac,
            initialToken = token,
            stalkerType = "itv",
            mediaType = MediaType.LIVE,
            categoryPrefix = "STALKER",
            batchSize = 400,
            maxItems = maxItems
        ) { collected.addAll(it) }
        return collected to res.error
    }

    private fun executeStalkerGet(
        url: String,
        mac: String,
        token: String?
    ): Pair<String?, IptvError?> {
        return try {
            val encodedMac = URLEncoder.encode(mac, "UTF-8")
            val cookieKey = "${java.net.URL(url).host.lowercase()}|$mac"
            val portalCookies = sessionCookies[cookieKey]
            val cookieValues = linkedMapOf(
                "mac" to encodedMac,
                "stb_lang" to "en",
                "timezone" to "UTC"
            )
            portalCookies?.forEach { (name, value) -> cookieValues[name] = value }
            val cookieHeader = cookieValues.entries.joinToString("; ") { (name, value) -> "$name=$value" }
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Cookie", cookieHeader)
                .header("X-User-Agent", "Model: MAG250; Link: WiFi")
                .header("Connection", "close")
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                // Capture session cookies even on 401: the next handshake/profile retry may need them.
                val savedCookies = sessionCookies.computeIfAbsent(cookieKey) {
                    java.util.concurrent.ConcurrentHashMap<String, String>()
                }
                resp.headers("Set-Cookie").forEach { rawCookie ->
                    val pair = rawCookie.substringBefore(';').split('=', limit = 2)
                    if (pair.size == 2 && pair[0].isNotBlank()) {
                        if (rawCookie.contains("max-age=0", ignoreCase = true)) {
                            savedCookies.remove(pair[0].trim())
                        } else {
                            savedCookies[pair[0].trim()] = pair[1].trim()
                        }
                    }
                }
                when {
                    resp.code == 401 -> {
                        com.example.core.security.RedactedLogger.logHttpEvent("STALKER", url, resp.code, "Unauthorized MAC/token")
                        null to IptvError.StalkerTokenFailure("Invalid Stalker token or unauthorized MAC (HTTP 401).", statusCode = 401)
                    }
                    !resp.isSuccessful -> {
                        val snippet = NisouHttpClient.extractErrorSnippet(resp)
                        val retryAfter = NisouHttpClient.parseRetryAfterSeconds(resp)
                        com.example.core.security.RedactedLogger.logHttpEvent("STALKER", url, resp.code, snippet)
                        null to IptvErrorMapper.fromHttpCode(
                            code = resp.code,
                            serverSnippet = snippet,
                            retryAfterSec = retryAfter
                        )
                    }
                    else -> {
                        com.example.core.security.RedactedLogger.logHttpEvent("STALKER", url, resp.code)
                        val txt = resp.body?.string()
                        if (txt.isNullOrBlank()) null to IptvError.EmptyResponse()
                        else txt to null
                    }
                }
            }
        } catch (t: Throwable) {
            null to IptvErrorMapper.fromThrowable(t)
        }
    }
}

data class StalkerSyncResult(
    val itemCount: Int,
    val completedAllPages: Boolean,
    val error: IptvError? = null
)


data class ResolvedStalkerStream(
    val url: String,
    val httpHeaders: Map<String, String> = emptyMap()
)
