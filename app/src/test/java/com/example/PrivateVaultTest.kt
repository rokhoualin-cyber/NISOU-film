package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionRepository
import com.example.core.model.ProtocolType
import com.example.core.model.UserSettings
import com.example.core.vault.PrivateVaultClient
import com.example.core.vault.PrivateVaultRepository
import com.example.core.vault.PrivateVaultStore
import com.example.core.vault.VaultApiResult
import com.example.core.vault.VaultSubscriptionItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests for the Private Cloud Vault using strictly synthetic placeholder data.
 * Never embeds real IPTV URLs, usernames, or passwords.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateVaultTest {

    private lateinit var context: Context
    private lateinit var masterDb: MasterDatabase
    private lateinit var dbManager: SubscriptionDatabaseManager
    private lateinit var subRepo: SubscriptionRepository
    private lateinit var store: PrivateVaultStore
    private lateinit var client: PrivateVaultClient

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("nisou4k_private_vault_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        masterDb = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dbManager = SubscriptionDatabaseManager(context)
        subRepo = SubscriptionRepository(masterDb.subscriptionDao(), dbManager)
        store = PrivateVaultStore(context)
        client = PrivateVaultClient()
    }

    @After
    fun tearDown() {
        dbManager.clearAllCaches()
        masterDb.close()
    }

    @Test
    fun client_rejectsInsecureHttpAndInvalidVaultUrls() {
        assertTrue(client.validateHttpsBaseUrl("http://vault.example.com").isFailure)
        assertTrue(client.validateHttpsBaseUrl("").isFailure)
        assertTrue(client.validateHttpsBaseUrl("ftp://vault.example.com").isFailure)
        assertTrue(client.validateHttpsBaseUrl("https://vault.example.com/").isSuccess)
        assertEquals(
            "https://vault.example.com",
            client.validateHttpsBaseUrl("https://vault.example.com/?leak=1").getOrNull()
        )
    }

    @Test
    fun client_parsesSubscriptionArrayAndWrappedObjectSafely() {
        val wrappedJson = """
            {
              "subscriptions": [
                {
                  "id": "rem_1",
                  "name": "Example Stream 1",
                  "protocolType": "M3U",
                  "serverUrl": "https://stream1.example.com/get.php?type=m3u_plus",
                  "isEnabled": true
                },
                {
                  "id": "rem_2",
                  "name": "Example Stream 2",
                  "protocolType": "XTREAM",
                  "serverUrl": "https://stream2.example.com:8443",
                  "username": "demo_user",
                  "password": "demo_password",
                  "enabled": false
                }
              ]
            }
        """.trimIndent()
        val parsed = client.parseSubscriptionList(wrappedJson)
        assertEquals(2, parsed.size)
        assertEquals("rem_1", parsed[0].remoteId)
        assertEquals(ProtocolType.M3U, parsed[0].protocolType)
        assertTrue(parsed[0].isEnabled)
        assertEquals("rem_2", parsed[1].remoteId)
        assertEquals(ProtocolType.XTREAM, parsed[1].protocolType)
        assertFalse(parsed[1].isEnabled)
    }

    @Test
    fun store_encryptsTokenAndDefaultsHiddenFromNormalUsers() {
        store.saveAuthenticatedSession("https://vault.example.com", "admin_demo", "tok_secret_123")
        val session = store.loadSession()
        assertTrue(session.isAuthenticated)
        assertEquals("admin_demo", session.accountLabel)
        assertFalse(session.showInMainList)
        assertEquals("tok_secret_123", store.getBearerToken())

        store.clearAuthTokenOnly()
        assertFalse(store.loadSession().isAuthenticated)
        assertEquals("", store.getBearerToken())
    }

    @Test
    fun repository_requiresAuthenticationBeforeSyncAndPreservesOldSubscriptions() = runBlocking {
        val oldId = subRepo.addOrUpdateSubscription(
            name = "Manual Old Sub",
            type = ProtocolType.M3U,
            serverUrl = "https://old.example.com/list.m3u",
            username = "",
            password = "",
            macAddress = "",
            makeActive = true
        )

        val repo = PrivateVaultRepository(store, client, subRepo)
        val res = repo.syncFromServer(UserSettings())
        assertTrue(res is VaultApiResult.Failure)
        assertTrue((res as VaultApiResult.Failure).isAuthExpired)

        val allAfter = subRepo.allSubscriptions.first()
        assertEquals(1, allAfter.size)
        assertEquals(oldId, allAfter.first().id)
        assertTrue(repo.hiddenLocalSubscriptionIds().isEmpty())
    }

    @Test
    fun store_hidesVaultManagedIdsUntilExplicitlyShown() {
        store.saveRemoteToLocalMap(mapOf("r1" to 10L, "r2" to 11L))
        val repo = PrivateVaultRepository(store, client, subRepo)

        assertEquals(setOf(10L, 11L), repo.hiddenLocalSubscriptionIds())
        repo.setShowInMainList(true)
        assertTrue(repo.hiddenLocalSubscriptionIds().isEmpty())
        repo.setShowInMainList(false)
        repo.notifyLocalDeleted(10L)
        assertEquals(setOf(11L), repo.hiddenLocalSubscriptionIds())
    }

    @Test
    fun encodeSubscriptionItem_roundTripsWithoutDataLoss() {
        val item = VaultSubscriptionItem(
            remoteId = "sub_alpha",
            name = "Alpha",
            protocolType = ProtocolType.XTREAM,
            serverUrl = "https://alpha.example.com:8443",
            username = "u_demo",
            password = "p_demo",
            isEnabled = true
        )
        val encoded = client.encodeSubscriptionItem(item)
        val decoded = client.parseSingleSubscription(encoded)!!
        assertEquals(item.remoteId, decoded.remoteId)
        assertEquals(item.name, decoded.name)
        assertEquals(item.protocolType, decoded.protocolType)
        assertEquals(item.serverUrl, decoded.serverUrl)
        assertEquals(item.username, decoded.username)
        assertEquals(item.password, decoded.password)
        assertEquals(item.isEnabled, decoded.isEnabled)
    }
}
