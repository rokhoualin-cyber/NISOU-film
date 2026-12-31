package com.example

import com.example.core.data.SubscriptionRepository
import com.example.core.data.SubscriptionDao
import com.example.core.model.BuiltInSubscription
import com.example.core.model.ProtocolType

/**
 * Installs the owner's built-in IPTV sources once on each device.
 * Existing subscriptions are preserved; repeated launches never create duplicates.
 *
 * The provider names are stored with the hidden built-in marker so the UI can recognize
 * them and keep their host/credentials out of subscription cards and diagnostics.
 * The primary "Noor TV Mine 4K" source is read from the build-time BUILTIN_IPTV_URL secret
 * (injected by CI) instead of being hardcoded in source control.
 */
internal class DefaultSubscriptionSeeder(
    private val dao: SubscriptionDao,
    private val repository: SubscriptionRepository
) {
    suspend fun seed(): List<Long> {
        val defaults = buildList {
            val builtInUrl = runCatching {
                BuiltInSubscription.normalizeConfiguredUrl(BuildConfig.BUILTIN_IPTV_URL)
            }.getOrDefault("")
            if (builtInUrl.isNotBlank()) {
                add(
                    Triple(
                        "Noor TV Mine 4K",
                        builtInUrl,
                        ProtocolType.M3U8
                    )
                )
            }
            add(
                Triple(
                    "Falcon VIP",
                    "https://falcon-vip.club:80/get.php?username=vxMZGVnj&password=8C3BDB57&type=m3u_plus",
                    ProtocolType.M3U8
                )
            )
            add(
                Triple(
                    "Koko Premium 4K",
                    "http://kokopremium4k.store:80/get.php?username=796278808761644&password=7QM515MZH7EC&type=m3u_plus",
                    ProtocolType.M3U8
                )
            )
        }

        val seededIds = mutableListOf<Long>()
        defaults.forEach { (rawName, url, type) ->
            val storedName = BuiltInSubscription.markedName(rawName)
            // Look up both the marked name and the legacy plain name so upgrades stay idempotent.
            val existing = dao.getByName(storedName) ?: dao.getByName(rawName)
            if (existing == null) {
                repository.addOrUpdateSubscription(
                    name = storedName,
                    type = type,
                    serverUrl = url,
                    username = "",
                    password = "",
                    macAddress = "",
                    makeActive = false
                )
            }
            (existing ?: dao.getByName(storedName))?.id?.let(seededIds::add)
        }
        return seededIds
    }
}
