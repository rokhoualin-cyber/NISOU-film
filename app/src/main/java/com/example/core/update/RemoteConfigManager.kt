package com.example.core.update

import android.content.Context
import com.example.core.model.RemoteDynamicConfig
import com.example.core.security.UpdateVerifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches & caches inert dynamic JSON settings/announcements separately from APK updates.
 * Strictly validates HTTPS source host, body size (<= 64 KB), and allowlisted JSON fields.
 * Never downloads or executes external code (.dex, .jar, .so, JS, or HTML).
 */
class RemoteConfigManager(
    context: Context,
    private val configUrl: String = UpdateEndpoints.OFFICIAL_REMOTE_CONFIG_URL,
    private val client: OkHttpClient = UpdateEndpoints.createUpdateHttpClient(readTimeoutSec = 15L),
    private val allowLoopbackForTests: Boolean = false
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCached(): RemoteDynamicConfig {
        val raw = prefs.getString(KEY_CACHED_JSON, null) ?: return RemoteDynamicConfig()
        val synced = prefs.getLong(KEY_LAST_SYNCED, 0L)
        return UpdateVerifier.parseRemoteConfigJson(raw, synced).getOrDefault(RemoteDynamicConfig())
    }

    suspend fun fetchAndCache(): Result<RemoteDynamicConfig> = withContext(Dispatchers.IO) {
        if (!UpdateEndpoints.isTrustedUrl(configUrl, allowLoopbackForTests)) {
            return@withContext Result.failure(SecurityException("Untrusted remote config URL."))
        }
        runCatching {
            val req = Request.Builder().url(configUrl).get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return@withContext Result.failure(IllegalStateException("Remote config not published yet (HTTP 404)."))
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Remote config HTTP ${resp.code}"))
                }
                val body = resp.body ?: error("Empty remote config response.")
                val len = body.contentLength()
                if (len > UpdateEndpoints.MAX_REMOTE_CONFIG_BYTES) {
                    error("Remote config exceeds safe size limit.")
                }
                val rawBytes = body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        total += r
                        if (total > UpdateEndpoints.MAX_REMOTE_CONFIG_BYTES) {
                            error("Remote config stream exceeded safe size limit.")
                        }
                        out.write(buf, 0, r)
                    }
                    out.toByteArray()
                }
                val jsonText = rawBytes.toString(Charsets.UTF_8)
                val now = System.currentTimeMillis()
                val parsed = UpdateVerifier.parseRemoteConfigJson(jsonText, now).getOrThrow()
                prefs.edit()
                    .putString(KEY_CACHED_JSON, jsonText)
                    .putLong(KEY_LAST_SYNCED, now)
                    .apply()
                parsed
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "nisou4k_remote_config"
        private const val KEY_CACHED_JSON = "cached_config_json"
        private const val KEY_LAST_SYNCED = "last_synced_ms"
    }
}
