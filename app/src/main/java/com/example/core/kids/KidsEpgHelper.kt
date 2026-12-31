package com.example.core.kids

import android.util.Base64
import com.example.core.network.NisouHttpClient
import com.example.core.security.RedactedLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight, on-demand Xtream short EPG helper exclusively for NISOU KIDS.
 * Runs a single bounded request per selected channel (never hammers panels in bulk).
 */
object KidsEpgHelper {

    private val STREAM_ID_REGEX = Regex("""/(?:live/)?[^/]+/[^/]+/(\d+)(?:\.(?:m3u8|ts))?(?:\?.*)?$""", RegexOption.IGNORE_CASE)

    suspend fun fetchShortEpg(
        client: OkHttpClient,
        serverBaseUrl: String,
        username: String,
        password: String,
        streamUrl: String
    ): KidsEpgInfo? = withContext(Dispatchers.IO) {
        if (username.isBlank() || password.isBlank()) return@withContext null
        val streamId = STREAM_ID_REGEX.find(streamUrl.trim())?.groupValues?.getOrNull(1)
            ?: return@withContext null
        val parsed = NisouHttpClient.parseXtreamInput(serverBaseUrl).getOrNull() ?: return@withContext null
        val url = "${parsed.serverBaseUrl}/player_api.php".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("username", username)
            ?.addQueryParameter("password", password)
            ?.addQueryParameter("action", "get_short_epg")
            ?.addQueryParameter("stream_id", streamId)
            ?.addQueryParameter("limit", "2")
            ?.build()?.toString() ?: return@withContext null

        runCatching {
            val req = Request.Builder().url(url).header("Connection", "close").get().build()
            client.newCall(req).execute().use { resp ->
                RedactedLogger.logHttpEvent("KIDS_EPG", url, resp.code)
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string() ?: return@withContext null
                parseShortEpgJson(body)
            }
        }.getOrNull()
    }

    internal fun parseShortEpgJson(rawJson: String): KidsEpgInfo? {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val arr = root.optJSONArray("epg_listings") ?: return null
        if (arr.length() == 0) return null

        val first = arr.optJSONObject(0)
        val second = arr.optJSONObject(1)

        val currentTitle = decodeMaybeBase64(first?.optString("title").orEmpty())
        val nextTitle = decodeMaybeBase64(second?.optString("title").orEmpty())
        if (currentTitle.isBlank() && nextTitle.isBlank()) return null

        val currentRange = formatRange(
            first?.optString("start_timestamp")?.toLongOrNull(),
            first?.optString("stop_timestamp")?.toLongOrNull()
        )
        val nextRange = formatRange(
            second?.optString("start_timestamp")?.toLongOrNull(),
            second?.optString("stop_timestamp")?.toLongOrNull()
        )
        return KidsEpgInfo(
            currentTitle = currentTitle,
            currentTimeRange = currentRange,
            nextTitle = nextTitle,
            nextTimeRange = nextRange
        )
    }

    private fun decodeMaybeBase64(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            if (trimmed.matches(Regex("^[A-Za-z0-9+/=]{8,}$")) && trimmed.length % 4 == 0) {
                val decoded = String(Base64.decode(trimmed, Base64.DEFAULT), Charsets.UTF_8).trim()
                if (decoded.isNotEmpty() && decoded.none { it.code < 9 }) decoded else trimmed
            } else {
                trimmed
            }
        }.getOrDefault(trimmed)
    }

    private fun formatRange(startSec: Long?, stopSec: Long?): String {
        if (startSec == null || stopSec == null || startSec <= 0L || stopSec <= 0L) return ""
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        return "${fmt.format(Date(startSec * 1000L))} – ${fmt.format(Date(stopSec * 1000L))}"
    }
}
