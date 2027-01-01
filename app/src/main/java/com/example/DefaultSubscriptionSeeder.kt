package com.example

import com.example.core.data.SubscriptionDao
import com.example.core.data.SubscriptionRepository
import com.example.core.model.BuiltInSubscription
import com.example.core.model.ProtocolType

internal data class BuiltInSourceSpec(
    val rawName: String,
    val rawUrl: String,
    val type: ProtocolType,
    val username: String = "",
    val password: String = "",
    val macAddress: String = ""
)

/**
 * Installs the owner's configured built-in IPTV sources once on each device.
 * Existing subscriptions are preserved; repeated launches never create duplicates.
 *
 * Credentials are read strictly from build-time secrets (BUILTIN_IPTV_URL_1/2/3 via CI/.env)
 * and never hardcoded in source control. Empty or DISABLED slots are skipped silently so no
 * fake or empty cards are ever created.
 */
internal class DefaultSubscriptionSeeder(
    private val dao: SubscriptionDao,
    private val repository: SubscriptionRepository,
    private val sources: List<BuiltInSourceSpec> = defaultBuildConfigSources()
) {
    suspend fun seed(): List<Long> {
        val normalized = sources.mapNotNull { spec ->
            val url = runCatching {
                BuiltInSubscription.normalizeConfiguredUrl(spec.rawUrl)
            }.getOrDefault("")
            if (url.isBlank()) return@mapNotNull null
            if (spec.type == ProtocolType.STALKER) {
                val rawMac = spec.macAddress.trim().trim('"', '\'')
                if (rawMac.isEmpty() || rawMac.equals("DISABLED", ignoreCase = true)) {
                    return@mapNotNull null
                }
                val cleanMac = com.example.core.network.NisouHttpClient.normalizeMacAddress(rawMac)
                    ?: return@mapNotNull null
                spec.copy(rawUrl = url, macAddress = cleanMac)
            } else {
                spec.copy(rawUrl = url)
            }
        }

        val seededIds = mutableListOf<Long>()
        normalized.forEach { spec ->
            val storedName = BuiltInSubscription.markedName(spec.rawName)
            // Look up both the marked name and the legacy plain name so upgrades stay idempotent.
            val existing = dao.getByName(storedName) ?: dao.getByName(spec.rawName)
            if (existing == null) {
                repository.addOrUpdateSubscription(
                    name = storedName,
                    type = spec.type,
                    serverUrl = spec.rawUrl,
                    username = spec.username,
                    password = spec.password,
                    macAddress = spec.macAddress,
                    makeActive = false
                )
            }
            (existing ?: dao.getByName(storedName))?.id?.let(seededIds::add)
        }
        return seededIds
    }

    companion object {
        fun defaultBuildConfigSources(): List<BuiltInSourceSpec> = listOf(
            BuiltInSourceSpec(
                rawName = "Noor TV Mine 4K",
                rawUrl = BuildConfig.BUILTIN_IPTV_URL_1.ifBlank { BuildConfig.BUILTIN_IPTV_URL },
                type = ProtocolType.M3U8
            ),
            BuiltInSourceSpec(
                rawName = "Falcon VIP",
                rawUrl = BuildConfig.BUILTIN_IPTV_URL_2,
                type = ProtocolType.M3U8
            ),
            BuiltInSourceSpec(
                rawName = "Koko Premium 4K",
                rawUrl = BuildConfig.BUILTIN_IPTV_URL_3,
                type = ProtocolType.M3U8
            ),
            BuiltInSourceSpec(
                rawName = "SilverVPN MAG",
                rawUrl = BuildConfig.BUILTIN_STALKER_PORTAL,
                type = ProtocolType.STALKER,
                macAddress = BuildConfig.BUILTIN_STALKER_MAC
            )
        )
    }
}
