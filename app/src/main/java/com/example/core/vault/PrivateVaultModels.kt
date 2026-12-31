package com.example.core.vault

import com.example.core.model.ProtocolType

/**
 * Models for the optional Private Cloud Vault client.
 *
 * All sensitive IPTV credentials live exclusively on the user's own private HTTPS server
 * and are NEVER hardcoded inside the APK, resources, or BuildConfig.
 */
data class VaultSubscriptionItem(
    val remoteId: String,
    val name: String,
    val protocolType: ProtocolType,
    val serverUrl: String,
    val username: String = "",
    val password: String = "",
    val macAddress: String = "",
    val isEnabled: Boolean = true,
    val updatedAtEpochMs: Long = 0L
)

data class VaultSession(
    val serverBaseUrl: String = "",
    val accountLabel: String = "",
    val isAuthenticated: Boolean = false,
    val autoSyncOnLaunch: Boolean = true,
    val showInMainList: Boolean = false,
    val lastSyncEpochMs: Long = 0L,
    val lastSyncCount: Int = 0
)

data class VaultUiState(
    val session: VaultSession = VaultSession(),
    val isUnlocked: Boolean = false,
    val isBusy: Boolean = false,
    val remoteItems: List<VaultSubscriptionItem> = emptyList(),
    val hiddenLocalSubIds: Set<Long> = emptySet(),
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

sealed class VaultApiResult<out T> {
    data class Success<T>(val data: T) : VaultApiResult<T>()
    data class Failure(
        val httpCode: Int = 0,
        val message: String,
        val isAuthExpired: Boolean = false
    ) : VaultApiResult<Nothing>()
}
