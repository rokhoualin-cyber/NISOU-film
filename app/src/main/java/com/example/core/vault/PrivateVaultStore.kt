package com.example.core.vault

import android.content.Context
import android.content.SharedPreferences
import com.example.core.security.SubscriptionCrypto
import org.json.JSONObject

/**
 * Encrypted local metadata store for the Private Cloud Vault session.
 *
 * Stores:
 * - Private HTTPS server URL
 * - AES-256-GCM encrypted activation Bearer token (never plaintext on disk)
 * - Mapping of remote vault subscription ID -> local isolated Room subscription ID
 * - Visibility preference (hidden from normal users by default)
 */
class PrivateVaultStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSession(): VaultSession {
        val serverUrl = prefs.getString(KEY_SERVER_URL, "").orEmpty()
        val account = prefs.getString(KEY_ACCOUNT_LABEL, "").orEmpty()
        val token = getBearerToken()
        return VaultSession(
            serverBaseUrl = serverUrl,
            accountLabel = account,
            isAuthenticated = serverUrl.isNotBlank() && token.isNotBlank(),
            autoSyncOnLaunch = prefs.getBoolean(KEY_AUTO_SYNC, true),
            showInMainList = prefs.getBoolean(KEY_SHOW_IN_MAIN, false),
            lastSyncEpochMs = prefs.getLong(KEY_LAST_SYNC_MS, 0L),
            lastSyncCount = prefs.getInt(KEY_LAST_SYNC_COUNT, 0)
        )
    }

    fun getBearerToken(): String {
        val stored = prefs.getString(KEY_ENC_TOKEN, "").orEmpty()
        return if (stored.isBlank()) "" else SubscriptionCrypto.decrypt(stored)
    }

    fun saveAuthenticatedSession(serverBaseUrl: String, accountLabel: String, bearerToken: String) {
        prefs.edit()
            .putString(KEY_SERVER_URL, serverBaseUrl.trim().trimEnd('/'))
            .putString(KEY_ACCOUNT_LABEL, accountLabel.trim())
            .putString(KEY_ENC_TOKEN, SubscriptionCrypto.encrypt(bearerToken))
            .apply()
    }

    fun clearAuthTokenOnly() {
        prefs.edit()
            .remove(KEY_ENC_TOKEN)
            .apply()
    }

    fun setAutoSyncOnLaunch(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SYNC, enabled).apply()
    }

    fun setShowInMainList(visible: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_IN_MAIN, visible).apply()
    }

    fun recordSyncMeta(count: Int, timestampMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putInt(KEY_LAST_SYNC_COUNT, count)
            .putLong(KEY_LAST_SYNC_MS, timestampMs)
            .apply()
    }

    fun getRemoteToLocalMap(): Map<String, Long> {
        val raw = prefs.getString(KEY_REMOTE_TO_LOCAL, "").orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = linkedMapOf<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val id = obj.optLong(key, -1L)
                if (key.isNotBlank() && id > 0L) result[key] = id
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun saveRemoteToLocalMap(map: Map<String, Long>) {
        val obj = JSONObject()
        map.forEach { (remoteId, localId) ->
            if (remoteId.isNotBlank() && localId > 0L) obj.put(remoteId, localId)
        }
        prefs.edit().putString(KEY_REMOTE_TO_LOCAL, obj.toString()).apply()
    }

    fun getManagedLocalIds(): Set<Long> = getRemoteToLocalMap().values.toSet()

    fun removeLocalIdMapping(localId: Long) {
        val current = getRemoteToLocalMap().toMutableMap()
        val removed = current.entries.removeAll { it.value == localId }
        if (removed) saveRemoteToLocalMap(current)
    }

    companion object {
        private const val PREFS_NAME = "nisou4k_private_vault_prefs"
        private const val KEY_SERVER_URL = "vault_server_url"
        private const val KEY_ACCOUNT_LABEL = "vault_account_label"
        private const val KEY_ENC_TOKEN = "vault_enc_bearer_token"
        private const val KEY_AUTO_SYNC = "vault_auto_sync"
        private const val KEY_SHOW_IN_MAIN = "vault_show_in_main"
        private const val KEY_LAST_SYNC_MS = "vault_last_sync_ms"
        private const val KEY_LAST_SYNC_COUNT = "vault_last_sync_count"
        private const val KEY_REMOTE_TO_LOCAL = "vault_remote_local_map"
    }
}
