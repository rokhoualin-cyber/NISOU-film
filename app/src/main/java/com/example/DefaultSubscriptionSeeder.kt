package com.example

import com.example.core.data.SubscriptionRepository
import com.example.core.data.SubscriptionDao
import com.example.core.model.ProtocolType

/**
 * Installs the owner's default M3U subscriptions once on each device.
 * Existing subscriptions are preserved; repeated launches never create duplicates.
 */
internal class DefaultSubscriptionSeeder(
    private val dao: SubscriptionDao,
    private val repository: SubscriptionRepository
) {
    suspend fun seed(): List<Long> {
        val defaults = listOf(
            Triple(
                "Falcon VIP",
                "https://falcon-vip.club:80/get.php?username=vxMZGVnj&password=8C3BDB57&type=m3u_plus",
                ProtocolType.M3U8
            ),
            Triple(
                "Koko Premium 4K",
                "http://kokopremium4k.store:80/get.php?username=796278808761644&password=7QM515MZH7EC&type=m3u_plus",
                ProtocolType.M3U8
            ),
            Triple(
                "Noor TV Mine 4K",
                "http://noortvmine4k.xyz:80/get.php?username=lamsadar2312&password=ZWD6LP4&type=m3u_plus",
                ProtocolType.M3U8
            )
        )

        val seededIds = mutableListOf<Long>()
        defaults.forEach { (name, url, type) ->
            if (dao.getByName(name) == null) {
                repository.addOrUpdateSubscription(
                    name = name,
                    type = type,
                    serverUrl = url,
                    username = "",
                    password = "",
                    macAddress = "",
                    makeActive = false
                )
            }
            dao.getByName(name)?.id?.let(seededIds::add)
        }
        return seededIds
    }
}
