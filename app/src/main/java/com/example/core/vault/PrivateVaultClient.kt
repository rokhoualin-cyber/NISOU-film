package com.example.core.vault

import com.example.core.model.ProtocolType
import com.example.core.network.NisouHttpClient
import com.example.core.security.RedactedLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Real HTTPS client for the user's own private subscription vault server.
 *
 * Expected REST contract on the private server (strict HTTPS + Bearer auth):
 * - POST   /v1/auth/login            { "username": "...", "password": "..." } -> { "token": "...", "account": "..." }
 * - GET    /v1/subscriptions         -> { "subscriptions": [ ... ] } or [ ... ]
 * - POST   /v1/subscriptions         -> { "subscription": { ... } } or { ... }
 * - PUT    /v1/subscriptions/{id}    -> { "subscription": { ... } } or { ... }
 * - DELETE /v1/subscriptions/{id}    -> 200 / 204
 *
 * Security rules:
 * - Strictly requires HTTPS (rejects cleartext HTTP for vault credentials/tokens).
 * - Uses strict system TLS validation (never bypasses certificates).
 * - Sends token only via Authorization: Bearer header (never in query strings).
 * - Never logs credentials, tokens, or full response bodies.
 */
class PrivateVaultClient(
    private val clientFactory: (timeoutSec: Int, customDns: String) -> OkHttpClient = { timeoutSec, customDns ->
        NisouHttpClient.create(timeoutSeconds = timeoutSec, customDnsHost = customDns)
    }
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /**
     * Validates and normalizes the private vault base URL.
     * Strictly allows HTTPS only to protect activation credentials and IPTV tokens in transit.
     */
    fun validateHttpsBaseUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Enter your private HTTPS server URL."))
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid server URL format."))
        if (!parsed.isHttps) {
            return Result.failure(IllegalArgumentException("Private vault server must use HTTPS (TLS) for security."))
        }
        val clean = parsed.newBuilder().query(null).fragment(null).build().toString().trimEnd('/')
        return Result.success(clean)
    }

    suspend fun login(
        rawServerUrl: String,
        username: String,
        password: String,
        timeoutSec: Int = 12,
        customDns: String = ""
    ): VaultApiResult<Pair<String, String>> = withContext(Dispatchers.IO) {
        val baseUrl = validateHttpsBaseUrl(rawServerUrl).getOrElse {
            return@withContext VaultApiResult.Failure(message = it.message ?: "Invalid HTTPS URL.")
        }
        if (username.isBlank() || password.isBlank()) {
            return@withContext VaultApiResult.Failure(message = "Enter your activation account and password.")
        }

        val payload = JSONObject()
            .put("username", username.trim())
            .put("password", password)
            .toString()

        val url = "$baseUrl/v1/auth/login"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(payload.toRequestBody(jsonMedia))
            .build()

        execute(request, timeoutSec, customDns) { body ->
            val obj = JSONObject(body)
            val token = obj.optString("token").ifBlank { obj.optString("access_token") }.trim()
            if (token.isBlank()) {
                return@execute VaultApiResult.Failure(message = "Server response did not include an auth token.")
            }
            val accountLabel = obj.optString("account").ifBlank { username.trim() }
            VaultApiResult.Success(token to accountLabel)
        }
    }

    suspend fun listSubscriptions(
        rawServerUrl: String,
        bearerToken: String,
        timeoutSec: Int = 12,
        customDns: String = ""
    ): VaultApiResult<List<VaultSubscriptionItem>> = withContext(Dispatchers.IO) {
        val baseUrl = validateHttpsBaseUrl(rawServerUrl).getOrElse {
            return@withContext VaultApiResult.Failure(message = it.message ?: "Invalid HTTPS URL.")
        }
        if (bearerToken.isBlank()) {
            return@withContext VaultApiResult.Failure(httpCode = 401, message = "Vault session is locked.", isAuthExpired = true)
        }

        val request = Request.Builder()
            .url("$baseUrl/v1/subscriptions")
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $bearerToken")
            .get()
            .build()

        execute(request, timeoutSec, customDns) { body ->
            VaultApiResult.Success(parseSubscriptionList(body))
        }
    }

    suspend fun upsertSubscription(
        rawServerUrl: String,
        bearerToken: String,
        item: VaultSubscriptionItem,
        isUpdate: Boolean,
        timeoutSec: Int = 12,
        customDns: String = ""
    ): VaultApiResult<VaultSubscriptionItem> = withContext(Dispatchers.IO) {
        val baseUrl = validateHttpsBaseUrl(rawServerUrl).getOrElse {
            return@withContext VaultApiResult.Failure(message = it.message ?: "Invalid HTTPS URL.")
        }
        if (bearerToken.isBlank()) {
            return@withContext VaultApiResult.Failure(httpCode = 401, message = "Vault session is locked.", isAuthExpired = true)
        }
        if (item.name.isBlank() || item.serverUrl.isBlank()) {
            return@withContext VaultApiResult.Failure(message = "Name and server URL are required.")
        }

        val bodyJson = encodeSubscriptionItem(item).toString()
        val encodedId = URLEncoder.encode(item.remoteId, StandardCharsets.UTF_8.name())
        val endpoint = if (isUpdate && item.remoteId.isNotBlank()) {
            "$baseUrl/v1/subscriptions/$encodedId"
        } else {
            "$baseUrl/v1/subscriptions"
        }

        val builder = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $bearerToken")
        val request = if (isUpdate && item.remoteId.isNotBlank()) {
            builder.put(bodyJson.toRequestBody(jsonMedia)).build()
        } else {
            builder.post(bodyJson.toRequestBody(jsonMedia)).build()
        }

        execute(request, timeoutSec, customDns) { body ->
            val obj = JSONObject(body)
            val node = obj.optJSONObject("subscription") ?: obj
            val parsed = parseSingleSubscription(node) ?: item
            VaultApiResult.Success(parsed)
        }
    }

    suspend fun deleteSubscription(
        rawServerUrl: String,
        bearerToken: String,
        remoteId: String,
        timeoutSec: Int = 12,
        customDns: String = ""
    ): VaultApiResult<Unit> = withContext(Dispatchers.IO) {
        val baseUrl = validateHttpsBaseUrl(rawServerUrl).getOrElse {
            return@withContext VaultApiResult.Failure(message = it.message ?: "Invalid HTTPS URL.")
        }
        if (bearerToken.isBlank()) {
            return@withContext VaultApiResult.Failure(httpCode = 401, message = "Vault session is locked.", isAuthExpired = true)
        }
        if (remoteId.isBlank()) {
            return@withContext VaultApiResult.Failure(message = "Missing remote subscription ID.")
        }

        val encodedId = URLEncoder.encode(remoteId, StandardCharsets.UTF_8.name())
        val request = Request.Builder()
            .url("$baseUrl/v1/subscriptions/$encodedId")
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $bearerToken")
            .delete()
            .build()

        execute(request, timeoutSec, customDns) {
            VaultApiResult.Success(Unit)
        }
    }

    private fun <T> execute(
        request: Request,
        timeoutSec: Int,
        customDns: String,
        parseSuccess: (String) -> VaultApiResult<T>
    ): VaultApiResult<T> {
        val client = clientFactory(timeoutSec.coerceIn(5, 25), customDns)
        return try {
            client.newCall(request).execute().use { resp ->
                RedactedLogger.logHttpEvent("VAULT", request.url.toString(), resp.code)
                when {
                    resp.code == 401 || resp.code == 403 -> {
                        VaultApiResult.Failure(
                            httpCode = resp.code,
                            message = "Access denied (${resp.code}). Please verify your activation account.",
                            isAuthExpired = true
                        )
                    }
                    !resp.isSuccessful -> {
                        VaultApiResult.Failure(
                            httpCode = resp.code,
                            message = "Vault server returned HTTP ${resp.code}."
                        )
                    }
                    else -> {
                        val rawBody = resp.body?.string().orEmpty()
                        runCatching { parseSuccess(rawBody) }.getOrElse {
                            VaultApiResult.Failure(
                                httpCode = resp.code,
                                message = "Unexpected response format from vault server."
                            )
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            VaultApiResult.Failure(message = t.localizedMessage ?: "Network error connecting to vault server.")
        } finally {
            runCatching { client.dispatcher.cancelAll() }
            runCatching { client.connectionPool.evictAll() }
            runCatching { client.dispatcher.executorService.shutdown() }
        }
    }

    internal fun parseSubscriptionList(rawJson: String): List<VaultSubscriptionItem> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> {
                val root = JSONObject(trimmed)
                root.optJSONArray("subscriptions")
                    ?: root.optJSONArray("items")
                    ?: root.optJSONArray("data")
                    ?: JSONArray()
            }
        }
        val list = mutableListOf<VaultSubscriptionItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            parseSingleSubscription(obj)?.let(list::add)
        }
        return list
    }

    internal fun parseSingleSubscription(obj: JSONObject): VaultSubscriptionItem? {
        val serverUrl = obj.optString("serverUrl")
            .ifBlank { obj.optString("server_url") }
            .ifBlank { obj.optString("url") }
            .trim()
        if (serverUrl.isBlank()) return null

        val remoteId = obj.optString("id")
            .ifBlank { obj.optString("remoteId") }
            .ifBlank { obj.optString("remote_id") }
            .trim()
        val name = obj.optString("name").trim().ifBlank { "Managed Subscription" }
        val protoRaw = obj.optString("protocolType")
            .ifBlank { obj.optString("protocol_type") }
            .ifBlank { obj.optString("type") }
            .uppercase()
        val protocol = ProtocolType.entries.firstOrNull { it.name == protoRaw }
            ?: when {
                serverUrl.contains("get.php", ignoreCase = true) -> ProtocolType.M3U
                serverUrl.endsWith(".m3u8", ignoreCase = true) -> ProtocolType.M3U8
                serverUrl.contains("m3u", ignoreCase = true) -> ProtocolType.M3U
                else -> ProtocolType.XTREAM
            }

        return VaultSubscriptionItem(
            remoteId = remoteId.ifBlank { "${protocol.name}_${serverUrl.hashCode()}" },
            name = name,
            protocolType = protocol,
            serverUrl = serverUrl,
            username = obj.optString("username").trim(),
            password = obj.optString("password"),
            macAddress = obj.optString("macAddress")
                .ifBlank { obj.optString("mac_address") }
                .trim(),
            isEnabled = if (obj.has("isEnabled")) obj.optBoolean("isEnabled", true)
            else obj.optBoolean("enabled", true),
            updatedAtEpochMs = obj.optLong("updatedAtEpochMs", obj.optLong("updated_at", 0L))
        )
    }

    internal fun encodeSubscriptionItem(item: VaultSubscriptionItem): JSONObject =
        JSONObject()
            .put("id", item.remoteId)
            .put("name", item.name.trim())
            .put("protocolType", item.protocolType.name)
            .put("serverUrl", item.serverUrl.trim())
            .put("username", item.username.trim())
            .put("password", item.password)
            .put("macAddress", item.macAddress.trim())
            .put("isEnabled", item.isEnabled)
}
