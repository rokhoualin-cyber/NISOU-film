package com.example.core.vault

import com.example.core.data.SubscriptionRepository
import com.example.core.model.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coordinates the Private Cloud Vault with the existing encrypted [SubscriptionRepository].
 *
 * - Syncs enabled remote subscriptions into NISOU4K's existing isolated databases without
 *   touching or deleting any manually added old subscriptions.
 * - Tracks which local subscription IDs belong to the vault so they stay hidden from normal
 *   users unless explicitly revealed from the private control panel.
 */
class PrivateVaultRepository(
    private val store: PrivateVaultStore,
    private val client: PrivateVaultClient,
    private val subscriptionRepository: SubscriptionRepository
) {
    fun currentSession(): VaultSession = store.loadSession()

    fun hiddenLocalSubscriptionIds(): Set<Long> {
        val session = store.loadSession()
        return if (session.showInMainList) emptySet() else store.getManagedLocalIds()
    }

    fun managedLocalSubscriptionIds(): Set<Long> = store.getManagedLocalIds()

    fun setAutoSyncOnLaunch(enabled: Boolean) {
        store.setAutoSyncOnLaunch(enabled)
    }

    fun setShowInMainList(visible: Boolean) {
        store.setShowInMainList(visible)
    }

    fun notifyLocalDeleted(localId: Long) {
        store.removeLocalIdMapping(localId)
    }

    fun lockAndSignOut() {
        store.clearAuthTokenOnly()
    }

    suspend fun loginAndSync(
        serverUrl: String,
        username: String,
        password: String,
        settings: UserSettings
    ): VaultApiResult<Pair<VaultSession, List<VaultSubscriptionItem>>> = withContext(Dispatchers.IO) {
        val cleanUrl = client.validateHttpsBaseUrl(serverUrl).getOrElse {
            return@withContext VaultApiResult.Failure(message = it.message ?: "Invalid HTTPS server URL.")
        }
        when (val loginRes = client.login(cleanUrl, username, password, settings.connectionTimeoutSec, settings.effectiveDnsConfig)) {
            is VaultApiResult.Failure -> loginRes
            is VaultApiResult.Success -> {
                val (token, accountLabel) = loginRes.data
                store.saveAuthenticatedSession(cleanUrl, accountLabel, token)
                when (val syncRes = syncFromServer(settings)) {
                    is VaultApiResult.Failure -> syncRes
                    is VaultApiResult.Success -> VaultApiResult.Success(store.loadSession() to syncRes.data)
                }
            }
        }
    }

    suspend fun syncFromServer(
        settings: UserSettings
    ): VaultApiResult<List<VaultSubscriptionItem>> = withContext(Dispatchers.IO) {
        val session = store.loadSession()
        val token = store.getBearerToken()
        if (!session.isAuthenticated || token.isBlank()) {
            return@withContext VaultApiResult.Failure(httpCode = 401, message = "Sign in to your private vault first.", isAuthExpired = true)
        }

        when (val res = client.listSubscriptions(session.serverBaseUrl, token, settings.connectionTimeoutSec, settings.effectiveDnsConfig)) {
            is VaultApiResult.Failure -> {
                if (res.isAuthExpired) store.clearAuthTokenOnly()
                res
            }
            is VaultApiResult.Success -> {
                val remoteItems = res.data
                val mapping = store.getRemoteToLocalMap().toMutableMap()
                var syncedCount = 0

                for (remote in remoteItems) {
                    if (!remote.isEnabled) continue
                    val existingLocalId = mapping[remote.remoteId] ?: 0L
                    val savedId = subscriptionRepository.addOrUpdateSubscription(
                        id = existingLocalId,
                        name = remote.name,
                        type = remote.protocolType,
                        serverUrl = remote.serverUrl,
                        username = remote.username,
                        password = remote.password,
                        macAddress = remote.macAddress,
                        makeActive = false
                    )
                    mapping[remote.remoteId] = savedId
                    syncedCount++
                }

                store.saveRemoteToLocalMap(mapping)
                store.recordSyncMeta(syncedCount)
                VaultApiResult.Success(remoteItems)
            }
        }
    }

    suspend fun saveRemoteSubscription(
        item: VaultSubscriptionItem,
        isUpdate: Boolean,
        settings: UserSettings
    ): VaultApiResult<List<VaultSubscriptionItem>> = withContext(Dispatchers.IO) {
        val session = store.loadSession()
        val token = store.getBearerToken()
        if (!session.isAuthenticated || token.isBlank()) {
            return@withContext VaultApiResult.Failure(httpCode = 401, message = "Sign in to your private vault first.", isAuthExpired = true)
        }
        when (val res = client.upsertSubscription(
            rawServerUrl = session.serverBaseUrl,
            bearerToken = token,
            item = item,
            isUpdate = isUpdate,
            timeoutSec = settings.connectionTimeoutSec,
            customDns = settings.effectiveDnsConfig
        )) {
            is VaultApiResult.Failure -> {
                if (res.isAuthExpired) store.clearAuthTokenOnly()
                res
            }
            is VaultApiResult.Success -> syncFromServer(settings)
        }
    }

    suspend fun deleteRemoteSubscription(
        remoteId: String,
        deleteLocalCopy: Boolean,
        settings: UserSettings
    ): VaultApiResult<List<VaultSubscriptionItem>> = withContext(Dispatchers.IO) {
        val session = store.loadSession()
        val token = store.getBearerToken()
        if (!session.isAuthenticated || token.isBlank()) {
            return@withContext VaultApiResult.Failure(httpCode = 401, message = "Sign in to your private vault first.", isAuthExpired = true)
        }
        when (val res = client.deleteSubscription(
            rawServerUrl = session.serverBaseUrl,
            bearerToken = token,
            remoteId = remoteId,
            timeoutSec = settings.connectionTimeoutSec,
            customDns = settings.effectiveDnsConfig
        )) {
            is VaultApiResult.Failure -> {
                if (res.isAuthExpired) store.clearAuthTokenOnly()
                res
            }
            is VaultApiResult.Success -> {
                if (deleteLocalCopy) {
                    val map = store.getRemoteToLocalMap().toMutableMap()
                    val localId = map.remove(remoteId)
                    if (localId != null && localId > 0L) {
                        subscriptionRepository.deleteSubscription(localId)
                    }
                    store.saveRemoteToLocalMap(map)
                }
                syncFromServer(settings)
            }
        }
    }
}
