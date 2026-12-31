package com.example.core.network

import com.example.core.model.IptvError
import com.example.core.model.MediaItemUi
import com.example.core.model.MediaType
import com.example.core.model.VerificationStepResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Xtream Codes API client with smart URL normalization, HTTP/HTTPS preservation,
 * fast 3-step verification (max 3 live sample channels), and on-demand catalog loading.
 */
class XtreamClient(private val httpClient: OkHttpClient) {

    suspend fun verifyFast(
        rawServerUrl: String,
        rawUsername: String,
        rawPassword: String
    ): VerificationStepResult = withContext(Dispatchers.IO) {
        val parsed = NisouHttpClient.parseXtreamInput(rawServerUrl).getOrElse {
            return@withContext VerificationStepResult(
                error = IptvError.InvalidUrl(it.message ?: "Invalid Xtream server URL")
            )
        }
        val base = parsed.serverBaseUrl
        val username = rawUsername.trim().ifBlank { parsed.username.orEmpty() }
        val password = rawPassword.ifBlank { parsed.password.orEmpty() }
        val usesHttp = base.startsWith("http://", ignoreCase = true)

        if (username.isBlank() || password.isBlank()) {
            return@withContext VerificationStepResult(
                usesPlainHttp = usesHttp,
                error = IptvError.Unauthorized("Username and password are required for Xtream Codes.")
            )
        }

        val apiBase = "$base/player_api.php".toHttpUrlOrNull()
            ?: return@withContext VerificationStepResult(
                usesPlainHttp = usesHttp,
                error = IptvError.InvalidUrl("Malformed Xtream API endpoint.")
            )

        val authUrl = apiBase.newBuilder()
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
            .build()

        var authAttempts = 0
        val (body, authErr) = NisouHttpClient.withBoundedRetry(
            maxRetries = 1,
            onAttempt = { authAttempts = it }
        ) {
            executeGet(authUrl.toString())
        }
        if (authErr != null) {
            val reachable = authErr !is IptvError.DnsFailure &&
                authErr !is IptvError.ServerUnavailable &&
                authErr !is IptvError.ConnectionRefused &&
                authErr !is IptvError.ConnectTimeout
            return@withContext VerificationStepResult(
                serverReachable = reachable,
                httpReachable = reachable,
                usesPlainHttp = usesHttp,
                error = authErr,
                failedStage = if (reachable) "Auth" else "HTTP",
                attemptsUsed = authAttempts.coerceAtLeast(1),
                httpStatusCode = authErr.httpStatusCode
            )
        }
        if (body.isNullOrBlank()) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                usesPlainHttp = usesHttp,
                error = IptvError.EmptyResponse(),
                failedStage = "Auth",
                attemptsUsed = authAttempts.coerceAtLeast(1)
            )
        }

        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return@withContext VerificationStepResult(
                serverReachable = true,
                usesPlainHttp = usesHttp,
                error = IptvError.EmptyResponse(
                    if (body.contains("<html", ignoreCase = true) || body.contains("cloudflare", ignoreCase = true)) {
                        "Server returned an HTML/challenge page instead of Xtream JSON."
                    } else {
                        "Server did not return valid Xtream JSON."
                    }
                ),
                failedStage = "Auth",
                attemptsUsed = authAttempts.coerceAtLeast(1)
            )

        val userInfo = json.optJSONObject("user_info")
        val authFlag = userInfo?.optInt("auth", 0) ?: 0
        val statusText = userInfo?.optString("status", "").orEmpty()
        if (authFlag != 1) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                authValid = false,
                usesPlainHttp = usesHttp,
                error = IptvError.Unauthorized("Authentication failed: invalid Xtream username or password."),
                failedStage = "Auth",
                attemptsUsed = authAttempts.coerceAtLeast(1)
            )
        }
        if (statusText.equals("Expired", true) || statusText.equals("Banned", true)) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                authValid = false,
                usesPlainHttp = usesHttp,
                error = IptvError.SessionExpired(),
                failedStage = "Auth",
                attemptsUsed = authAttempts.coerceAtLeast(1)
            )
        }
        val expEpoch = userInfo?.optString("exp_date")?.toLongOrNull()?.let { it * 1000L }

        // Polite pause before live probe so strict panels don't return HTTP 512
        kotlinx.coroutines.delay(250L)

        // Step 3: Probe tiny live sample (max 3 channels) — stop immediately on confirmation
        val sampleUrl = apiBase.newBuilder()
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
            .addQueryParameter("action", "get_live_streams")
            .build()
        var liveAttempts = 0
        val (streamsBody, streamsErr) = NisouHttpClient.withBoundedRetry(
            maxRetries = 1,
            onAttempt = { liveAttempts = it }
        ) {
            // Read only the first 3 JSON objects from the provider response. Many Xtream
            // panels ignore pagination and return thousands of channels; stopping the reader
            // here prevents downloading/parsing the entire catalog during a quick connection test.
            executeGet(sampleUrl.toString(), maxJsonArrayItems = 3)
        }
        if (streamsErr != null) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = true,
                usesPlainHttp = usesHttp,
                expiryEpochMs = expEpoch,
                error = streamsErr,
                failedStage = "Live",
                attemptsUsed = (authAttempts + liveAttempts).coerceAtLeast(1),
                httpStatusCode = streamsErr.httpStatusCode
            )
        }
        val sampleCount = parseSampleCount(streamsBody, maxSample = 3)
        if (sampleCount == 0) {
            return@withContext VerificationStepResult(
                serverReachable = true,
                httpReachable = true,
                authValid = true,
                usesPlainHttp = usesHttp,
                expiryEpochMs = expEpoch,
                error = IptvError.EmptyResponse("Account authenticated, but server returned 0 live streams."),
                failedStage = "Live",
                attemptsUsed = (authAttempts + liveAttempts).coerceAtLeast(1)
            )
        }

        val protoNote = if (usesHttp) " (Unencrypted HTTP)" else " (HTTPS)"
        VerificationStepResult(
            serverReachable = true,
            httpReachable = true,
            authValid = true,
            sampleStreamsVerified = sampleCount,
            usesPlainHttp = usesHttp,
            expiryEpochMs = expEpoch,
            summaryMessage = "Verified Xtream server, credentials & $sampleCount sample live streams$protoNote.",
            attemptsUsed = (authAttempts + liveAttempts).coerceAtLeast(1),
            httpStatusCode = 200
        )
    }

    suspend fun fetchLiveStreams(
        subscriptionId: Long,
        rawServerUrl: String,
        username: String,
        password: String
    ): Pair<List<MediaItemUi>, IptvError?> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<MediaItemUi>()
        val res = fetchXtreamListStreaming(
            subscriptionId = subscriptionId,
            rawServerUrl = rawServerUrl,
            rawUsername = username,
            rawPassword = password,
            action = "get_live_streams",
            mediaType = MediaType.LIVE,
            categoryPrefix = "LIVE",
            batchSize = 400
        ) { batch -> collected.addAll(batch) }
        collected to res.error
    }

    suspend fun fetchVodStreams(
        subscriptionId: Long,
        rawServerUrl: String,
        username: String,
        password: String
    ): Pair<List<MediaItemUi>, IptvError?> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<MediaItemUi>()
        val res = fetchXtreamListStreaming(
            subscriptionId = subscriptionId,
            rawServerUrl = rawServerUrl,
            rawUsername = username,
            rawPassword = password,
            action = "get_vod_streams",
            mediaType = MediaType.MOVIE,
            categoryPrefix = "MOVIES",
            batchSize = 400
        ) { batch -> collected.addAll(batch) }
        collected to res.error
    }

    suspend fun fetchSeries(
        subscriptionId: Long,
        rawServerUrl: String,
        username: String,
        password: String
    ): Pair<List<MediaItemUi>, IptvError?> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<MediaItemUi>()
        val res = fetchXtreamListStreaming(
            subscriptionId = subscriptionId,
            rawServerUrl = rawServerUrl,
            rawUsername = username,
            rawPassword = password,
            action = "get_series",
            mediaType = MediaType.SERIES,
            categoryPrefix = "SERIES",
            batchSize = 400
        ) { batch -> collected.addAll(batch) }
        collected to res.error
    }

    suspend fun fetchLiveStreamsStreaming(
        subscriptionId: Long,
        rawServerUrl: String,
        username: String,
        password: String,
        batchSize: Int = 400,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): XtreamStreamSyncResult = withContext(Dispatchers.IO) {
        fetchXtreamListStreaming(subscriptionId, rawServerUrl, username, password, "get_live_streams", MediaType.LIVE, "LIVE", batchSize, onBatch)
    }

    suspend fun fetchVodStreamsStreaming(
        subscriptionId: Long,
        rawServerUrl: String,
        username: String,
        password: String,
        batchSize: Int = 400,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): XtreamStreamSyncResult = withContext(Dispatchers.IO) {
        fetchXtreamListStreaming(subscriptionId, rawServerUrl, username, password, "get_vod_streams", MediaType.MOVIE, "MOVIES", batchSize, onBatch)
    }

    suspend fun fetchSeriesStreaming(
        subscriptionId: Long,
        rawServerUrl: String,
        username: String,
        password: String,
        batchSize: Int = 400,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): XtreamStreamSyncResult = withContext(Dispatchers.IO) {
        fetchXtreamListStreaming(subscriptionId, rawServerUrl, username, password, "get_series", MediaType.SERIES, "SERIES", batchSize, onBatch)
    }

    /**
     * Streams the entire Xtream JSON array with NO fixed item cap and NO whole-payload memory buffering.
     * Flushes parsed items in bounded batches directly into [onBatch] so Room inserts progressively
     * with flat heap usage even for catalogs exceeding 100,000 items.
     */
    private suspend fun fetchXtreamListStreaming(
        subscriptionId: Long,
        rawServerUrl: String,
        rawUsername: String,
        rawPassword: String,
        action: String,
        mediaType: MediaType,
        categoryPrefix: String,
        batchSize: Int,
        onBatch: suspend (List<MediaItemUi>) -> Unit
    ): XtreamStreamSyncResult {
        val parsed = NisouHttpClient.parseXtreamInput(rawServerUrl).getOrElse {
            return XtreamStreamSyncResult(0, false, IptvError.InvalidUrl(it.message ?: "Invalid URL"))
        }
        val base = parsed.serverBaseUrl
        val username = rawUsername.trim().ifBlank { parsed.username.orEmpty() }
        val password = rawPassword.ifBlank { parsed.password.orEmpty() }
        val url = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("username", username)
            ?.addQueryParameter("password", password)
            ?.addQueryParameter("action", action)
            ?.build()?.toString()
            ?: return XtreamStreamSyncResult(0, false, IptvError.InvalidUrl("Invalid Xtream endpoint"))

        val categoryAction = when (action) {
            "get_live_streams" -> "get_live_categories"
            "get_vod_streams" -> "get_vod_categories"
            "get_series" -> "get_series_categories"
            else -> null
        }
        val categoryMap = if (categoryAction != null) {
            fetchCategoryMap(base, username, password, categoryAction)
        } else {
            emptyMap()
        }

        val effectiveBatchSize = batchSize.coerceIn(50, 1000)
        var lastError: IptvError? = null
        var emittedTotal = 0

        for (attempt in 0..1) {
            if (attempt > 0) {
                val err = lastError ?: break
                if (!IptvErrorMapper.shouldRetry(err) || emittedTotal > 0) break
                kotlinx.coroutines.delay(IptvErrorMapper.retryDelayMs(err, attempt - 1))
            }
            val request = Request.Builder()
                .url(url)
                .header("Connection", "close")
                .get()
                .build()
            try {
                val attemptResult = httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val snippet = NisouHttpClient.extractErrorSnippet(resp)
                        val retryAfter = NisouHttpClient.parseRetryAfterSeconds(resp)
                        com.example.core.security.RedactedLogger.logHttpEvent("XTREAM", url, resp.code, snippet)
                        return@use XtreamStreamSyncResult(
                            itemCount = emittedTotal,
                            completedAllItems = false,
                            error = IptvErrorMapper.fromHttpCode(
                                code = resp.code,
                                serverSnippet = snippet,
                                retryAfterSec = retryAfter
                            )
                        )
                    }
                    com.example.core.security.RedactedLogger.logHttpEvent("XTREAM", url, resp.code)
                    val body = resp.body
                        ?: return@use XtreamStreamSyncResult(emittedTotal, false, IptvError.EmptyResponse())
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    val batch = ArrayList<MediaItemUi>(effectiveBatchSize)
                    var emittedThisAttempt = 0
                    val streamStats = streamJsonArrayObjects(body.source()) { rawObj ->
                        val obj = runCatching { JSONObject(rawObj) }.getOrNull() ?: return@streamJsonArrayObjects
                        val item = parseXtreamItem(
                            subscriptionId = subscriptionId,
                            baseUrl = base,
                            username = username,
                            password = password,
                            obj = obj,
                            mediaType = mediaType,
                            categoryPrefix = categoryPrefix,
                            categoryMap = categoryMap
                        ) ?: return@streamJsonArrayObjects
                        batch.add(item)
                        emittedThisAttempt++
                        if (batch.size >= effectiveBatchSize) {
                            onBatch(batch.toList())
                            batch.clear()
                        }
                    }
                    if (batch.isNotEmpty()) {
                        onBatch(batch.toList())
                        batch.clear()
                    }
                    emittedTotal += emittedThisAttempt
                    when {
                        !streamStats.validArray -> {
                            val hint = if ("text/html" in contentType) {
                                "Server returned an HTML page instead of $categoryPrefix JSON."
                            } else null
                            XtreamStreamSyncResult(
                                itemCount = emittedTotal,
                                completedAllItems = false,
                                error = IptvError.EmptyResponse(hint)
                            )
                        }
                        !streamStats.reachedClosingBracket -> XtreamStreamSyncResult(
                            itemCount = emittedTotal,
                            completedAllItems = false,
                            error = IptvError.Unknown("Server closed $categoryPrefix stream before completing all items.")
                        )
                        else -> XtreamStreamSyncResult(
                            itemCount = emittedTotal,
                            completedAllItems = true,
                            error = null
                        )
                    }
                }
                if (attemptResult.error == null || attemptResult.completedAllItems) {
                    return attemptResult
                }
                lastError = attemptResult.error
                if (emittedTotal > 0) return attemptResult
            } catch (t: Throwable) {
                lastError = IptvErrorMapper.fromThrowable(t)
                if (emittedTotal > 0) {
                    return XtreamStreamSyncResult(
                        itemCount = emittedTotal,
                        completedAllItems = false,
                        error = lastError
                    )
                }
            }
        }
        return XtreamStreamSyncResult(
            itemCount = emittedTotal,
            completedAllItems = false,
            error = lastError ?: IptvError.EmptyResponse()
        )
    }

    private fun fetchCategoryMap(
        baseUrl: String,
        username: String,
        password: String,
        categoryAction: String
    ): Map<String, String> {
        val catUrl = "$baseUrl/player_api.php".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("username", username)
            ?.addQueryParameter("password", password)
            ?.addQueryParameter("action", categoryAction)
            ?.build()?.toString() ?: return emptyMap()
        val (body, err) = executeGet(catUrl)
        if (err != null || body.isNullOrBlank()) return emptyMap()
        return parseCategoryMapJson(body)
    }

    internal fun parseXtreamItem(
        subscriptionId: Long,
        baseUrl: String,
        username: String,
        password: String,
        obj: JSONObject,
        mediaType: MediaType,
        categoryPrefix: String,
        categoryMap: Map<String, String> = emptyMap()
    ): MediaItemUi? {
        val name = obj.optString("name").ifBlank { obj.optString("title") }.trim()
        if (name.isEmpty()) return null
        val streamId = obj.optString("stream_id").ifBlank { obj.optString("series_id") }.trim()
        if (streamId.isEmpty()) return null
        val ext = obj.optString("container_extension").ifBlank {
            if (mediaType == MediaType.LIVE) "m3u8" else "mp4"
        }.trim()
        val logo = obj.optString("stream_icon").ifBlank { obj.optString("cover") }
        val categoryId = obj.optString("category_id").trim()
        val catId = obj.optString("category_name").trim()
            .ifBlank { categoryMap[categoryId].orEmpty() }
            .ifBlank {
                obj.optJSONArray("category_ids")?.let { arr ->
                    (0 until arr.length()).firstNotNullOfOrNull { idx ->
                        categoryMap[arr.optString(idx).trim()]?.takeIf { it.isNotBlank() }
                    }
                }.orEmpty()
            }
            .ifBlank { categoryPrefix }
        val streamUrl = buildStreamUrl(
            baseUrl = baseUrl,
            mediaType = mediaType,
            username = username,
            password = password,
            streamId = streamId,
            containerExtension = ext
        ) ?: return null
        val section = M3uParser.inferSectionTag(catId, name, mediaType)
        val lang = M3uParser.inferLanguageTag(catId, name)
        val year = obj.optString("year").toIntOrNull()
            ?: obj.optString("releaseDate").take(4).toIntOrNull()

        return MediaItemUi(
            id = M3uParser.stableId(subscriptionId, "${mediaType.name}_$streamId"),
            subscriptionId = subscriptionId,
            title = name,
            streamUrl = streamUrl,
            logoUrl = logo,
            category = catId,
            sectionTag = section,
            languageTag = lang,
            mediaType = mediaType,
            year = year,
            allowsDownload = mediaType == MediaType.MOVIE && (ext == "mp4" || ext == "mkv")
        )
    }

    internal fun parseCategoryMapJson(rawJson: String): Map<String, String> = runCatching {
        val arr = JSONArray(rawJson)
        val map = LinkedHashMap<String, String>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("category_id").ifBlank { obj.optString("id") }.trim()
            val name = obj.optString("category_name").ifBlank { obj.optString("name") }.trim()
            if (id.isNotEmpty() && name.isNotEmpty()) {
                map[id] = name
            }
        }
        map
    }.getOrDefault(emptyMap())

    suspend fun fetchSeriesInfo(
        subscriptionId: Long,
        rawServerUrl: String,
        rawUsername: String,
        rawPassword: String,
        seriesId: String,
        seriesTitle: String,
        fallbackPoster: String = ""
    ): Pair<SeriesInfoResult?, IptvError?> = withContext(Dispatchers.IO) {
        val parsed = NisouHttpClient.parseXtreamInput(rawServerUrl).getOrElse {
            return@withContext null to IptvError.InvalidUrl(it.message ?: "Invalid URL")
        }
        val base = parsed.serverBaseUrl
        val username = rawUsername.trim().ifBlank { parsed.username.orEmpty() }
        val password = rawPassword.ifBlank { parsed.password.orEmpty() }
        val url = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("username", username)
            ?.addQueryParameter("password", password)
            ?.addQueryParameter("action", "get_series_info")
            ?.addQueryParameter("series_id", seriesId)
            ?.build()?.toString()
            ?: return@withContext null to IptvError.InvalidUrl("Invalid Xtream series info endpoint")

        val (body, err) = NisouHttpClient.withBoundedRetry(maxRetries = 1) {
            executeGet(url)
        }
        if (err != null) return@withContext null to err
        if (body.isNullOrBlank()) return@withContext null to IptvError.EmptyResponse()

        val result = parseSeriesInfoJson(
            subscriptionId = subscriptionId,
            baseUrl = base,
            username = username,
            password = password,
            seriesTitle = seriesTitle,
            fallbackPoster = fallbackPoster,
            rawJson = body
        ) ?: return@withContext null to IptvError.EmptyResponse("Could not parse series episodes JSON.")
        result to null
    }

    /**
     * Loads cinematic metadata (story/plot, genre, cast, year, runtime, poster) for a movie
     * when the active subscription is Xtream Codes. Best-effort and bounded-retry: any failure
     * simply returns null and the detail sheet falls back to catalog metadata.
     */
    suspend fun fetchVodInfo(
        rawServerUrl: String,
        rawUsername: String,
        rawPassword: String,
        vodId: String,
        fallbackTitle: String,
        fallbackYear: Int? = null
    ): Pair<VodInfoResult?, IptvError?> = withContext(Dispatchers.IO) {
        val parsed = NisouHttpClient.parseXtreamInput(rawServerUrl).getOrElse {
            return@withContext null to IptvError.InvalidUrl(it.message ?: "Invalid URL")
        }
        val base = parsed.serverBaseUrl
        val username = rawUsername.trim().ifBlank { parsed.username.orEmpty() }
        val password = rawPassword.ifBlank { parsed.password.orEmpty() }
        val url = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("username", username)
            ?.addQueryParameter("password", password)
            ?.addQueryParameter("action", "get_vod_info")
            ?.addQueryParameter("vod_id", vodId)
            ?.build()?.toString()
            ?: return@withContext null to IptvError.InvalidUrl("Invalid Xtream VOD info endpoint")

        val (body, err) = NisouHttpClient.withBoundedRetry(maxRetries = 1) {
            executeGet(url)
        }
        if (err != null) return@withContext null to err
        if (body.isNullOrBlank()) return@withContext null to IptvError.EmptyResponse()

        val result = parseVodInfoJson(
            fallbackTitle = fallbackTitle,
            fallbackYear = fallbackYear,
            rawJson = body
        ) ?: return@withContext null to IptvError.EmptyResponse("Could not parse movie info JSON.")
        result to null
    }

    private fun parseSampleCount(body: String?, maxSample: Int): Int {
        if (body.isNullOrBlank()) return 0
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return 0
        var count = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("stream_id").isNotBlank() || obj.optString("name").isNotBlank()) {
                count++
                if (count >= maxSample) break
            }
        }
        return count
    }

    private fun executeGet(
        url: String,
        maxJsonArrayItems: Int? = null,
        maxBytes: Int = 256 * 1024
    ): Pair<String?, IptvError?> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Connection", "close")
                .get()
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val snippet = NisouHttpClient.extractErrorSnippet(resp)
                    val retryAfter = NisouHttpClient.parseRetryAfterSeconds(resp)
                    com.example.core.security.RedactedLogger.logHttpEvent("XTREAM", url, resp.code, snippet)
                    return null to IptvErrorMapper.fromHttpCode(
                        code = resp.code,
                        serverSnippet = snippet,
                        retryAfterSec = retryAfter
                    )
                }
                com.example.core.security.RedactedLogger.logHttpEvent("XTREAM", url, resp.code)
                val body = resp.body ?: return null to IptvError.EmptyResponse()
                val text = if (maxJsonArrayItems != null) {
                    // Read only the requested number of top-level array objects. Some Xtream
                    // panels ignore limit parameters and otherwise stream their entire 8k+
                    // live-channel catalog for a 3-item probe, so stop reading the moment we
                    // have enough complete objects (without buffering or parsing the rest).
                    extractJsonArraySample(body.source(), maxJsonArrayItems, maxBytes)
                } else {
                    body.string()
                }
                if (text.isNullOrBlank()) null to IptvError.EmptyResponse()
                else text to null
            }
        } catch (t: Throwable) {
            null to IptvErrorMapper.fromThrowable(t)
        }
    }

    companion object {
        /**
         * Streams every top-level JSON object `{...}` from a JSON array in [source] with NO item
         * cap and NO whole-response byte cap. Calls [onObject] for each complete object so callers
         * can parse and flush to Room in small batches with flat heap usage.
         */
        internal suspend fun streamJsonArrayObjects(
            source: okio.BufferedSource,
            onObject: suspend (String) -> Unit
        ): JsonStreamStats {
            val current = java.io.ByteArrayOutputStream(512)
            var count = 0
            var sawArrayStart = false
            var reachedClosingBracket = false
            var inItem = false
            var inString = false
            var escaping = false
            var depth = 0
            try {
                while (!source.exhausted()) {
                    val b = source.readByte().toInt() and 0xFF
                    if (!sawArrayStart) {
                        when (b) {
                            '['.code -> sawArrayStart = true
                            ' '.code, '\n'.code, '\r'.code, '\t'.code, 0xEF, 0xBB, 0xBF -> Unit
                            else -> return JsonStreamStats(0, false, false)
                        }
                        continue
                    }
                    if (!inItem) {
                        when (b) {
                            ' '.code, '\n'.code, '\r'.code, '\t'.code, ','.code -> continue
                            ']'.code -> {
                                reachedClosingBracket = true
                                break
                            }
                            '{'.code -> {
                                inItem = true
                                inString = false
                                escaping = false
                                depth = 0
                                current.reset()
                            }
                            else -> return JsonStreamStats(count, false, false)
                        }
                    }
                    current.write(b)
                    if (inString) {
                        when {
                            escaping -> escaping = false
                            b == '\\'.code -> escaping = true
                            b == '"'.code -> inString = false
                        }
                    } else {
                        when (b) {
                            '"'.code -> inString = true
                            '{'.code, '['.code -> depth++
                            '}'.code, ']'.code -> {
                                depth--
                                if (depth <= 0) {
                                    onObject(String(current.toByteArray(), Charsets.UTF_8))
                                    count++
                                    inItem = false
                                }
                            }
                        }
                    }
                }
            } catch (_: java.io.EOFException) {
                // reachedClosingBracket stays false so caller knows stream ended early
            }
            return JsonStreamStats(
                objectCount = count,
                reachedClosingBracket = reachedClosingBracket,
                validArray = sawArrayStart
            )
        }

        /**
         * Returns a JSON array containing at most [maxItems] complete top-level objects from
         * the start of a JSON array read from [source]. Used strictly for the 3-item fast
         * connection verification probe so panels aren't drained just to check connectivity.
         */
        internal fun extractJsonArraySample(
            source: okio.BufferedSource,
            maxItems: Int = 3,
            maxBytes: Int = 256 * 1024
        ): String? {
            val limit = maxItems.coerceAtLeast(1)
            val items = StringBuilder()
            val current = java.io.ByteArrayOutputStream()
            var count = 0
            var bytesRead = 0
            var sawArrayStart = false
            var inItem = false
            var inString = false
            var escaping = false
            var depth = 0
            try {
                while (bytesRead < maxBytes && !source.exhausted()) {
                    val b = source.readByte().toInt() and 0xFF
                    bytesRead++
                    if (!sawArrayStart) {
                        when (b) {
                            '['.code -> sawArrayStart = true
                            ' '.code, '\n'.code, '\r'.code, '\t'.code, 0xEF, 0xBB, 0xBF -> Unit
                            else -> return null
                        }
                        continue
                    }
                    if (!inItem) {
                        when (b) {
                            ' '.code, '\n'.code, '\r'.code, '\t'.code, ','.code -> continue
                            ']'.code -> break
                            '{'.code -> {
                                inItem = true
                                inString = false
                                escaping = false
                                depth = 0
                                current.reset()
                            }
                            else -> return null
                        }
                    }
                    current.write(b)
                    if (inString) {
                        when {
                            escaping -> escaping = false
                            b == '\\'.code -> escaping = true
                            b == '"'.code -> inString = false
                        }
                    } else {
                        when (b) {
                            '"'.code -> inString = true
                            '{'.code, '['.code -> depth++
                            '}'.code, ']'.code -> {
                                depth--
                                if (depth <= 0) {
                                    if (items.isNotEmpty()) items.append(',')
                                    items.append(String(current.toByteArray(), Charsets.UTF_8))
                                    count++
                                    inItem = false
                                    if (count >= limit) break
                                }
                            }
                        }
                    }
                }
            } catch (_: java.io.EOFException) {
                // Ignore a partial trailing object.
            }
            return if (count == 0) null else "[$items]"
        }

        /**
         * Builds Xtream stream URLs with credentials encoded as single path segments.
         * This preserves credentials containing reserved characters such as /, ?, #, + or %.
         */
        internal fun buildStreamUrl(
            baseUrl: String,
            mediaType: MediaType,
            username: String,
            password: String,
            streamId: String,
            containerExtension: String
        ): String? {
            val endpoint = when (mediaType) {
                MediaType.LIVE -> "live"
                MediaType.MOVIE -> "movie"
                MediaType.SERIES -> "series"
            }
            val base = baseUrl.toHttpUrlOrNull() ?: return null
            return base.newBuilder()
                .addPathSegment(endpoint)
                .addPathSegment(username)
                .addPathSegment(password)
                .addPathSegment("$streamId.$containerExtension")
                .build()
                .toString()
        }

        private val SERIES_ID_REGEX = Regex("""/series/[^/?#]+/[^/?#]+/(\d+)(?:\.[a-zA-Z0-9]+)?(?:[?#].*)?$""")
        private val MOVIE_ID_REGEX = Regex("""/movie/[^/?#]+/[^/?#]+/(\d+)(?:\.[a-zA-Z0-9]+)?(?:[?#].*)?$""")

        fun extractSeriesIdFromUrl(streamUrl: String): String? {
            return SERIES_ID_REGEX.find(streamUrl)?.groupValues?.getOrNull(1)
        }

        fun extractMovieIdFromUrl(streamUrl: String): String? {
            return MOVIE_ID_REGEX.find(streamUrl)?.groupValues?.getOrNull(1)
        }

        /**
         * Parses Xtream `get_vod_info` JSON defensively. Providers vary wildly in which info
         * fields they populate (info vs movie_data, plot vs description, releasedate vs year),
         * so every lookup is nullable and falls back to catalog metadata.
         */
        fun parseVodInfoJson(
            fallbackTitle: String,
            fallbackYear: Int?,
            rawJson: String
        ): VodInfoResult? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val info = root.optJSONObject("info")
            val movieData = root.optJSONObject("movie_data")
            if (info == null && movieData == null) return null

            fun pick(key: String): String {
                val primary = info?.let { if (it.isNull(key)) "" else it.optString(key, "").trim() }.orEmpty()
                if (primary.isNotBlank()) return primary
                return movieData?.let { if (it.isNull(key)) "" else it.optString(key, "").trim() }.orEmpty()
            }

            val plot = pick("plot").ifBlank { pick("description") }
            val genre = pick("genre")
            val cast = pick("cast").ifBlank { pick("actors") }
            val release = pick("releasedate").ifBlank { pick("release_date") }
            val year = Regex("""\b(19|20)\d{2}\b""").find(release)?.value?.toIntOrNull()
                ?: pick("year").take(4).toIntOrNull()
                ?: fallbackYear
            val durationLabel = pick("duration").ifBlank { pick("episode_run_time") }
            val durationSecs = pick("duration_secs").toLongOrNull()
            val durationMs = parseDurationToMs(durationLabel, durationSecs)
            val poster = pick("movie_image").ifBlank { pick("cover_big") }.ifBlank { pick("stream_icon") }
            val rating = pick("rating").ifBlank { pick("rating_5based") }
            val title = pick("name").ifBlank { pick("o_name") }.ifBlank { fallbackTitle }
            val trailer = pick("youtube_trailer").ifBlank { pick("trailer") }
            return VodInfoResult(
                title = title,
                plot = plot,
                genre = genre,
                cast = cast,
                year = year,
                durationMs = durationMs,
                durationLabel = durationLabel,
                rating = rating,
                posterUrl = poster,
                trailerUrl = trailer
            )
        }

        private fun parseDurationToMs(label: String, secs: Long?): Long {
            if (secs != null && secs > 0L) return secs * 1000L
            val clean = label.trim().lowercase()
            if (clean.isBlank()) return 0L
            val clock = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""").find(clean)
            if (clock != null) {
                val a = clock.groupValues[1].toLongOrNull() ?: 0L
                val b = clock.groupValues[2].toLongOrNull() ?: 0L
                val c = clock.groupValues[3].toLongOrNull()
                return if (c != null) (a * 3600L + b * 60L + c) * 1000L else (a * 60L + b) * 1000L
            }
            // Plain integer is treated as minutes (some panels return "112" instead of "112 mins").
            if (Regex("""^\s*\d{1,4}\s*$""").matches(clean)) {
                return clean.trim().toLong() * 60_000L
            }
            val hours = Regex("""(\d+)\s*h(?:ours?|rs?)?(?![a-z])""").find(clean)
                ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            val mins = Regex("""(\d+)\s*(?:minutes?|mins?|m)(?![a-z])""").find(clean)
                ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
            if (hours > 0L || mins > 0L) return (hours * 3_600_000L) + (mins * 60_000L)
            return 0L
        }

        fun parseSeriesInfoJson(
            subscriptionId: Long,
            baseUrl: String,
            username: String,
            password: String,
            seriesTitle: String,
            fallbackPoster: String,
            rawJson: String
        ): SeriesInfoResult? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val info = root.optJSONObject("info")
            val plot = info?.optString("plot").orEmpty().ifBlank { info?.optString("description").orEmpty() }
            val cover = info?.optString("cover").orEmpty().ifBlank { fallbackPoster }
            val rating = info?.optString("rating").orEmpty()
            val genre = info?.optString("genre").orEmpty()
            val episodesObj = root.optJSONObject("episodes") ?: return SeriesInfoResult(
                title = info?.optString("name").orEmpty().ifBlank { seriesTitle },
                plot = plot,
                coverUrl = cover,
                rating = rating,
                genre = genre,
                seasons = emptyMap()
            )
            val seasonsMap = linkedMapOf<Int, List<SeriesEpisodeItem>>()
            val keys = episodesObj.keys().asSequence().mapNotNull { it to it.toIntOrNull() }.sortedBy { it.second ?: Int.MAX_VALUE }
            for ((key, parsedSeason) in keys) {
                val arr = episodesObj.optJSONArray(key) ?: continue
                val seasonNum = parsedSeason ?: 1
                val eps = mutableListOf<SeriesEpisodeItem>()
                for (i in 0 until arr.length()) {
                    val ep = arr.optJSONObject(i) ?: continue
                    val epId = ep.optString("id")
                    if (epId.isBlank()) continue
                    val ext = ep.optString("container_extension").ifBlank { "mp4" }
                    val epNum = ep.optInt("episode_num", i + 1)
                    val epTitle = ep.optString("title").ifBlank { "Episode $epNum" }
                    val epInfo = ep.optJSONObject("info")
                    val epPlot = epInfo?.optString("plot").orEmpty()
                    val epDuration = epInfo?.optString("duration").orEmpty()
                    val epImage = epInfo?.optString("movie_image").orEmpty().ifBlank { cover }
                    val playUrl = buildStreamUrl(
                        baseUrl = baseUrl,
                        mediaType = MediaType.SERIES,
                        username = username,
                        password = password,
                        streamId = epId,
                        containerExtension = ext
                    ) ?: return null
                    eps.add(
                        SeriesEpisodeItem(
                            id = M3uParser.stableId(subscriptionId, "EP_$epId"),
                            subscriptionId = subscriptionId,
                            seasonNumber = seasonNum,
                            episodeNumber = epNum,
                            title = epTitle,
                            plot = epPlot,
                            durationLabel = epDuration,
                            thumbnailUrl = epImage,
                            streamUrl = playUrl,
                            mediaItem = MediaItemUi(
                                id = M3uParser.stableId(subscriptionId, "EP_$epId"),
                                subscriptionId = subscriptionId,
                                title = "$seriesTitle · S${seasonNum}E${epNum} $epTitle",
                                streamUrl = playUrl,
                                logoUrl = epImage,
                                category = seriesTitle,
                                sectionTag = "SERIES",
                                languageTag = M3uParser.inferLanguageTag(genre, seriesTitle),
                                mediaType = MediaType.SERIES,
                                allowsDownload = ext == "mp4" || ext == "mkv"
                            )
                        )
                    )
                }
                if (eps.isNotEmpty()) seasonsMap[seasonNum] = eps
            }
            return SeriesInfoResult(
                title = info?.optString("name").orEmpty().ifBlank { seriesTitle },
                plot = plot,
                coverUrl = cover,
                rating = rating,
                genre = genre,
                seasons = seasonsMap
            )
        }
    }

    internal fun executeDiagnosticGet(url: String): Pair<String?, IptvError?> = executeGet(url)
}

data class SeriesEpisodeItem(
    val id: String,
    val subscriptionId: Long,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val plot: String,
    val durationLabel: String,
    val thumbnailUrl: String,
    val streamUrl: String,
    val mediaItem: MediaItemUi
)

data class XtreamAccountDiagnostics(
    val status: String,
    val activeConnections: Int?,
    val maxConnections: Int?,
    val expiryEpochMs: Long?,
    val isTrial: Boolean,
    val allowedOutputFormats: List<String>,
    val serverMessage: String = ""
) {
    val isConnectionsFull: Boolean
        get() = activeConnections != null && maxConnections != null && maxConnections > 0 && activeConnections >= maxConnections

    val isAccountBlocked: Boolean
        get() = status.equals("Expired", true) || status.equals("Banned", true) || status.equals("Disabled", true)
}

suspend fun XtreamClient.fetchAccountDiagnostics(
    rawServerUrl: String,
    rawUsername: String,
    rawPassword: String
): Pair<XtreamAccountDiagnostics?, IptvError?> = withContext(Dispatchers.IO) {
    val parsed = NisouHttpClient.parseXtreamInput(rawServerUrl).getOrElse {
        return@withContext null to IptvError.InvalidUrl(it.message ?: "Invalid Xtream URL")
    }
    val base = parsed.serverBaseUrl
    val user = rawUsername.trim().ifBlank { parsed.username.orEmpty() }
    val pass = rawPassword.ifBlank { parsed.password.orEmpty() }
    if (user.isBlank() || pass.isBlank()) {
        return@withContext null to IptvError.Unauthorized("Missing Xtream credentials.")
    }
    val url = "$base/player_api.php".toHttpUrlOrNull()?.newBuilder()
        ?.addQueryParameter("username", user)
        ?.addQueryParameter("password", pass)
        ?.build()?.toString()
        ?: return@withContext null to IptvError.InvalidUrl("Malformed Xtream API URL.")

    val (body, err) = executeDiagnosticGet(url)
    if (err != null) return@withContext null to err
    val obj = runCatching { JSONObject(body.orEmpty()) }.getOrNull()
        ?: return@withContext null to IptvError.EmptyResponse("Invalid JSON from panel API.")
    val info = obj.optJSONObject("user_info")
        ?: return@withContext null to IptvError.EmptyResponse("No user_info returned by panel.")

    val formats = buildList {
        val arr = info.optJSONArray("allowed_output_formats")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val f = arr.optString(i).trim()
                if (f.isNotEmpty()) add(f.lowercase())
            }
        }
    }
    val diag = XtreamAccountDiagnostics(
        status = info.optString("status").ifBlank { if (info.optInt("auth", 0) == 1) "Active" else "Unauthorized" },
        activeConnections = info.optString("active_cons").toIntOrNull(),
        maxConnections = info.optString("max_connections").toIntOrNull(),
        expiryEpochMs = info.optString("exp_date").toLongOrNull()?.takeIf { it > 0L }?.let { it * 1000L },
        isTrial = info.optString("is_trial") == "1" || info.optInt("is_trial", 0) == 1,
        allowedOutputFormats = formats,
        serverMessage = com.example.core.security.RedactedLogger.redactText(info.optString("message").trim())
    )
    diag to null
}

data class SeriesInfoResult(
    val title: String,
    val plot: String,
    val coverUrl: String,
    val rating: String,
    val genre: String,
    val seasons: Map<Int, List<SeriesEpisodeItem>>
)

/** Best-effort cinematic metadata for a VOD item from Xtream `get_vod_info`. */
data class VodInfoResult(
    val title: String = "",
    val plot: String = "",
    val genre: String = "",
    val cast: String = "",
    val year: Int? = null,
    val durationMs: Long = 0L,
    val durationLabel: String = "",
    val rating: String = "",
    val posterUrl: String = "",
    val trailerUrl: String = ""
)

data class JsonStreamStats(
    val objectCount: Int,
    val reachedClosingBracket: Boolean,
    val validArray: Boolean
)

data class XtreamStreamSyncResult(
    val itemCount: Int,
    val completedAllItems: Boolean,
    val error: IptvError? = null
)
