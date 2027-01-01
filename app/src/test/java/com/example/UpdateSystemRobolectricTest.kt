package com.example

import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.MasterDatabase
import com.example.core.data.MediaItemEntity
import com.example.core.data.SettingsStore
import com.example.core.data.SubscriptionDatabaseManager
import com.example.core.data.SubscriptionRepository
import com.example.core.model.ProtocolType
import com.example.core.model.UpdateLogLevel
import com.example.core.model.UpdateStage
import com.example.core.model.UpdateVerificationResult
import com.example.core.security.UpdateVerifier
import com.example.core.update.ApkInstaller
import com.example.core.update.ApkUpdateDownloader
import com.example.core.update.DownloadOutcome
import com.example.core.update.PackageReplacedReceiver
import com.example.core.update.RemoteConfigManager
import com.example.core.update.UpdateCoordinator
import com.example.core.update.UpdateEndpoints
import com.example.core.update.UpdateLogStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpdateSystemRobolectricTest {

    @Test
    fun updateEndpoints_enforcesHttpsAndOfficialHostAllowlist() {
        assertTrue(UpdateEndpoints.isTrustedUrl(UpdateEndpoints.OFFICIAL_MANIFEST_URL))
        assertTrue(UpdateEndpoints.isTrustedUrl("https://github.com/rokhoualin-cyber/NISOU-film/releases/download/v1.1/app.apk"))
        assertTrue(UpdateEndpoints.isTrustedUrl("https://objects.githubusercontent.com/some/file.apk"))
        assertTrue(UpdateEndpoints.isTrustedUrl("https://release-assets.githubusercontent.com/some/file.apk"))

        assertFalse(UpdateEndpoints.isTrustedUrl("http://raw.githubusercontent.com/rokhoualin-cyber/NISOU-film/main/update/release-manifest.json"))
        assertFalse(UpdateEndpoints.isTrustedUrl("https://evil.example.com/app.apk"))
        assertFalse(UpdateEndpoints.isTrustedUrl("https://user:pass@raw.githubusercontent.com/rokhoualin-cyber/NISOU-film/main/update/release-manifest.json"))
        assertFalse(UpdateEndpoints.isTrustedUrl("file:///data/local/tmp/evil.apk"))
    }

    @Test
    fun updateVerifier_validatesIntegrityAndRejectsTamperingDowngradeOrBadCert() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempApk = File(context.cacheDir, "fake_candidate.apk")
        val content = "PK\u0003\u0004NISOU4K-TEST-APK-BYTES".toByteArray()
        tempApk.writeBytes(content)
        val validSha = UpdateVerifier.sha256Hex(tempApk)
        val goodCert = "a".repeat(64)
        val badCert = "b".repeat(64)

        try {
            // Valid candidate passes all checks
            val ok = UpdateVerifier.verifyApkIntegrityMetadata(
                file = tempApk,
                expectedSizeBytes = content.size.toLong(),
                expectedSha256 = validSha,
                expectedPackageName = context.packageName,
                installedVersionCode = 1L,
                installedCertDigests = setOf(goodCert),
                archivePackageName = context.packageName,
                archiveVersionCode = 2L,
                archiveVersionName = "1.1",
                archiveCertDigests = setOf(goodCert)
            )
            assertTrue(ok is UpdateVerificationResult.Valid)

            // Wrong SHA-256 rejected
            val badSha = UpdateVerifier.verifyApkIntegrityMetadata(
                file = tempApk,
                expectedSizeBytes = content.size.toLong(),
                expectedSha256 = "0".repeat(64),
                expectedPackageName = context.packageName,
                installedVersionCode = 1L,
                installedCertDigests = setOf(goodCert),
                archivePackageName = context.packageName,
                archiveVersionCode = 2L,
                archiveVersionName = "1.1",
                archiveCertDigests = setOf(goodCert)
            )
            assertTrue(badSha is UpdateVerificationResult.Invalid)

            // Mismatched signing cert rejected
            val wrongCert = UpdateVerifier.verifyApkIntegrityMetadata(
                file = tempApk,
                expectedSizeBytes = content.size.toLong(),
                expectedSha256 = validSha,
                expectedPackageName = context.packageName,
                installedVersionCode = 1L,
                installedCertDigests = setOf(goodCert),
                archivePackageName = context.packageName,
                archiveVersionCode = 2L,
                archiveVersionName = "1.1",
                archiveCertDigests = setOf(badCert)
            )
            assertTrue(wrongCert is UpdateVerificationResult.Invalid)

            // Downgrade / equal versionCode rejected
            val downgrade = UpdateVerifier.verifyApkIntegrityMetadata(
                file = tempApk,
                expectedSizeBytes = content.size.toLong(),
                expectedSha256 = validSha,
                expectedPackageName = context.packageName,
                installedVersionCode = 2L,
                installedCertDigests = setOf(goodCert),
                archivePackageName = context.packageName,
                archiveVersionCode = 2L,
                archiveVersionName = "1.1",
                archiveCertDigests = setOf(goodCert)
            )
            assertTrue(downgrade is UpdateVerificationResult.Invalid)

            // Wrong package name rejected
            val wrongPkg = UpdateVerifier.verifyApkIntegrityMetadata(
                file = tempApk,
                expectedSizeBytes = content.size.toLong(),
                expectedSha256 = validSha,
                expectedPackageName = context.packageName,
                installedVersionCode = 1L,
                installedCertDigests = setOf(goodCert),
                archivePackageName = "com.attacker.clone",
                archiveVersionCode = 5L,
                archiveVersionName = "2.0",
                archiveCertDigests = setOf(goodCert)
            )
            assertTrue(wrongPkg is UpdateVerificationResult.Invalid)
        } finally {
            tempApk.delete()
        }
    }

    @Test
    fun apkUpdateDownloader_resumesPartialDownloadWithRange206() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fullPayload = ByteArray(1024) { (it % 251).toByte() }
        val expectedSha = UpdateVerifier.sha256Hex(fullPayload)
        val receivedRanges = mutableListOf<String>()

        val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
        val running = AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        var rangeHeader = ""
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) {
                                rangeHeader = line.substringAfter(':').trim()
                            }
                        }
                        receivedRanges.add(rangeHeader)
                        val start = rangeHeader.removePrefix("bytes=").substringBefore('-').toIntOrNull() ?: 0
                        val slice = fullPayload.copyOfRange(start, fullPayload.size)
                        val statusLine = if (start > 0) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                        val resp = "$statusLine\r\nContent-Length: ${slice.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(slice)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val client = UpdateEndpoints.createUpdateHttpClient(allowLoopbackForTests = true)
        val downloader = ApkUpdateDownloader(context, client = client, allowLoopbackForTests = true)
        try {
            downloader.cleanupOldApks(null)
            // Seed first 400 bytes as an interrupted partial download
            val part = downloader.partialApkFile(99)
            part.writeBytes(fullPayload.copyOfRange(0, 400))

            val manifestJson = """
                {
                  "versionCode": 99,
                  "versionName": "9.9",
                  "apkUrl": "http://127.0.0.1:${server.localPort}/nisou4k.apk",
                  "sizeBytes": ${fullPayload.size},
                  "sha256": "$expectedSha"
                }
            """.trimIndent()
            val manifest = UpdateVerifier.parseManifestJson(manifestJson, allowLoopbackForTests = true).getOrThrow()

            val outcome = downloader.downloadResumable(manifest) { }
            assertTrue(outcome is DownloadOutcome.Completed)
            val completed = outcome as DownloadOutcome.Completed
            assertTrue(completed.resumed)
            assertEquals("bytes=400-", receivedRanges.first())
            assertTrue(UpdateVerifier.verifyChecksum(completed.apkFile, expectedSha))
        } finally {
            running.set(false)
            server.close()
            downloader.cleanupOldApks(null)
        }
    }

    @Test
    fun updateCoordinator_discoversDownloadsVerifiesAndRejectsTamperedAndStaysSilentWhenUpToDate() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apkBytes = "NISOU4K-SIGNED-UPDATE-DEMO".toByteArray()
        val realSha = UpdateVerifier.sha256Hex(apkBytes)
        val mode = AtomicInteger(0) // 0=valid v2, 1=tampered sha, 2=up-to-date v1

        val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        val running = AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        val reqLine = reader.readLine() ?: return@use
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val path = reqLine.split(" ").getOrNull(1).orEmpty()
                        val bytes = when {
                            path.contains("manifest") && mode.get() == 0 ->
                                """{"versionCode":2,"versionName":"1.1","apkUrl":"http://127.0.0.1:${server.localPort}/app.apk","sizeBytes":${apkBytes.size},"sha256":"$realSha","releaseNotes":"Test release"}""".toByteArray()
                            path.contains("manifest") && mode.get() == 1 ->
                                """{"versionCode":3,"versionName":"1.2","apkUrl":"http://127.0.0.1:${server.localPort}/app.apk","sizeBytes":${apkBytes.size},"sha256":"${"f".repeat(64)}","releaseNotes":"Tampered"}""".toByteArray()
                            path.contains("manifest") ->
                                """{"versionCode":1,"versionName":"1.0","apkUrl":"","sizeBytes":0,"sha256":""}""".toByteArray()
                            else -> apkBytes
                        }
                        val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val testClient = UpdateEndpoints.createUpdateHttpClient(allowLoopbackForTests = true)
        val downloader = ApkUpdateDownloader(context, client = testClient, allowLoopbackForTests = true)
        val remoteCfg = RemoteConfigManager(context, "http://127.0.0.1:${server.localPort}/cfg.json", testClient, true)
        val coordinator = UpdateCoordinator(
            context = context,
            manifestUrl = "http://127.0.0.1:${server.localPort}/manifest.json",
            githubLatestReleaseUrl = "",
            remoteConfigManager = remoteCfg,
            downloader = downloader,
            logStore = UpdateLogStore(context),
            httpClient = testClient,
            allowLoopbackForTests = true,
            installedVersionCode = 1,
            installedVersionName = "1.0"
        )

        try {
            // 1. Discovers v2, downloads, verifies -> READY_TO_INSTALL or PERMISSION_REQUIRED
            mode.set(0)
            coordinator.checkAndDownloadIfAvailable(
                manual = false,
                reason = "test_valid",
                autoStartDownload = true,
                customVerifier = { file, manifest ->
                    assertTrue(UpdateVerifier.verifyChecksum(file, manifest.sha256))
                    UpdateVerificationResult.Valid(context.packageName, 2L, "1.1", realSha, "a".repeat(64))
                }
            )
            val ready = coordinator.state.value
            assertTrue(ready.stage == UpdateStage.READY_TO_INSTALL || ready.stage == UpdateStage.PERMISSION_REQUIRED)
            assertTrue(ready.signatureVerified)
            assertNotNull(ready.readyApkPath)
            val readyPath = requireNotNull(ready.readyApkPath)
            assertTrue(File(readyPath).exists())

            // Verify FileProvider install Intent shape
            val installIntent = ApkInstaller.buildInstallIntent(context, File(readyPath))
            assertEquals(Intent.ACTION_VIEW, installIntent.action)
            assertEquals("application/vnd.android.package-archive", installIntent.type)
            assertEquals("${context.packageName}.fileprovider", installIntent.data?.authority)
            assertTrue((installIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

            // 2. Tampered SHA-256 rejected and deleted immediately
            mode.set(1)
            coordinator.checkAndDownloadIfAvailable(
                manual = true,
                reason = "test_tampered",
                autoStartDownload = true
            )
            val failed = coordinator.state.value
            assertEquals(UpdateStage.FAILED, failed.stage)
            assertFalse(failed.signatureVerified)
            assertNull(failed.readyApkPath)
            assertFalse(downloader.finalApkFile(3).exists())

            // 3. Up to date -> NO annoying banner popup
            mode.set(2)
            coordinator.checkAndDownloadIfAvailable(manual = false, reason = "test_uptodate")
            val upToDate = coordinator.state.value
            assertEquals(UpdateStage.UP_TO_DATE, upToDate.stage)
            assertFalse(upToDate.showBanner)
        } finally {
            running.set(false)
            server.close()
            downloader.cleanupOldApks(null)
        }
    }

    @Test
    fun remoteConfigManager_parsesSafeInertConfigOnlyAndSanitizesFields() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
        val running = AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val json = """
                            {
                              "configVersion": 4,
                              "updatedAt": "2026-12-30T12:00:00Z",
                              "announcementAr": "تحديث جديد للإعدادات",
                              "announcementEn": "Updated config",
                              "recommendedDnsPreset": "EVIL_HOST",
                              "suggestedTimeoutSec": 999,
                              "evilDexUrl": "https://attacker.test/payload.dex"
                            }
                        """.trimIndent()
                        val bytes = json.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                        it.getOutputStream().write(bytes)
                        it.getOutputStream().flush()
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        try {
            val client = UpdateEndpoints.createUpdateHttpClient(allowLoopbackForTests = true)
            val mgr = RemoteConfigManager(context, "http://127.0.0.1:${server.localPort}/remote-config.json", client, true)
            val res = mgr.fetchAndCache()
            assertTrue(res.isSuccess)
            val cfg = res.getOrThrow()
            assertEquals(4, cfg.configVersion)
            assertEquals("", cfg.recommendedDnsPreset) // unknown preset rejected safely
            assertNull(cfg.suggestedTimeoutSec) // out-of-range timeout ignored
            assertTrue(cfg.sourceVerified)
            assertEquals("تحديث جديد للإعدادات", mgr.loadCached().announcementAr)
        } finally {
            running.set(false)
            server.close()
        }
    }

    @Test
    fun updateLogRedactsCredentials_andPostUpdatePreservesSubscriptionsAndSettings() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val logStore = UpdateLogStore(context)
        logStore.clearLogs()
        val entries = logStore.append(
            UpdateLogLevel.ERROR,
            "CHECK",
            "Failed url=http://panel.test:8080/get.php?username=ali&password=secret_pw&token=tok9"
        )
        assertEquals(1, entries.size)
        assertFalse(entries.first().message.contains("secret_pw"))
        assertFalse(entries.first().message.contains("ali"))
        assertFalse(entries.first().message.contains("tok9"))

        // Verify previous section restore
        logStore.saveLastSectionBeforeUpdate("LIVE_TV")
        assertEquals("LIVE_TV", logStore.consumePostUpdateRestoreRoute())
        assertNull(logStore.consumePostUpdateRestoreRoute())

        // Verify subscriptions, isolated Room DB, and settings survive MY_PACKAGE_REPLACED receiver
        val master = Room.inMemoryDatabaseBuilder(context, MasterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dbManager = SubscriptionDatabaseManager(context)
        val repo = SubscriptionRepository(master.subscriptionDao(), dbManager)
        val settingsStore = SettingsStore(context)

        try {
            val subId = repo.addOrUpdateSubscription(
                name = "Saved VIP",
                type = ProtocolType.XTREAM,
                serverUrl = "http://vip.example:8080",
                username = "u1",
                password = "p1",
                macAddress = "",
                makeActive = true
            )
            dbManager.databaseFor(subId).mediaItemDao().insertAllIgnore(
                listOf(MediaItemEntity(id = "ch1", title = "Keep Me", streamUrl = "http://vip.example:8080/live/u1/p1/1.ts"))
            )
            assertTrue(settingsStore.settingsFlow.first().autoUpdateEnabled) // ON by default

            // Simulate leftover APK cleaned up on package replacement
            val downloader = ApkUpdateDownloader(context)
            val staleApk = downloader.finalApkFile(2)
            staleApk.writeBytes(byteArrayOf(1, 2, 3))
            PackageReplacedReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

            assertFalse(staleApk.exists())
            assertEquals("Saved VIP", repo.allSubscriptions.first().first().name)
            assertEquals(1, dbManager.databaseFor(subId).mediaItemDao().totalCount())
            assertTrue(settingsStore.settingsFlow.first().autoUpdateEnabled)
            assertTrue(logStore.loadEntries().any { it.category == "POST_UPDATE" })
        } finally {
            dbManager.clearAllCaches()
            master.close()
        }
    }

    @Test
    fun updateVerifier_parsesGithubLatestReleaseAndRejectsDraftOrUntrustedOrMissingSha() {
        val validSha = "c".repeat(64)
        val validJson = """
            {
              "tag_name": "v1.4+12",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-31T10:00:00Z",
              "body": "Fixed TV player stability and improved D-pad focus.",
              "assets": [
                {
                  "name": "nisou4k-1.4-b12.apk",
                  "size": 34500123,
                  "digest": "sha256:$validSha",
                  "browser_download_url": "https://github.com/rokhoualin-cyber/NISOU-film/releases/download/v1.4+12/nisou4k-1.4-b12.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = UpdateVerifier.parseGithubLatestReleaseJson(validJson).getOrThrow()
        assertEquals(12, parsed.versionCode)
        assertEquals("1.4", parsed.versionName)
        assertEquals(validSha, parsed.sha256)
        assertEquals(34500123L, parsed.sizeBytes)
        assertTrue(parsed.releaseNotes.contains("TV player"))

        // Tag parser variants
        assertEquals("2.0" to 5, UpdateVerifier.parseReleaseTag("v2.0+5"))
        assertEquals("2.1.3" to 20103, UpdateVerifier.parseReleaseTag("v2.1.3"))
        assertEquals("1.5" to 9, UpdateVerifier.parseReleaseTag("v1.5-b9"))
        // Very large release tags must saturate safely rather than overflow Int.
        assertEquals("2147483648" to Int.MAX_VALUE, UpdateVerifier.parseReleaseTag("v2147483648"))
        assertEquals("999999999.999999999.999999999" to Int.MAX_VALUE,
            UpdateVerifier.parseReleaseTag("v999999999.999999999.999999999"))

        // Draft rejected
        val draftJson = validJson.replace("\"draft\": false", "\"draft\": true")
        assertTrue(UpdateVerifier.parseGithubLatestReleaseJson(draftJson).isFailure)

        // Wrong repository rejected
        val wrongRepo = validJson.replace("rokhoualin-cyber/NISOU-film", "attacker/clone-repo")
        assertTrue(UpdateVerifier.parseGithubLatestReleaseJson(wrongRepo).isFailure)

        // Missing SHA-256 rejected
        val noSha = validJson.replace("\"digest\": \"sha256:$validSha\",", "")
        assertTrue(UpdateVerifier.parseGithubLatestReleaseJson(noSha).isFailure)
    }

    @Test
    fun updateCoordinator_fallsBackToGithubReleasesAndPromptsDialogBeforeDownloading() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val apkBytes = "NISOU4K-GH-RELEASE-APK".toByteArray()
        val realSha = UpdateVerifier.sha256Hex(apkBytes)
        val apkRequested = AtomicBoolean(false)

        val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        val running = AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                try {
                    sock.use {
                        val reader = it.getInputStream().bufferedReader()
                        val reqLine = reader.readLine() ?: return@use
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val path = reqLine.split(" ").getOrNull(1).orEmpty()
                        if (path.contains("manifest")) {
                            val resp = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                            it.getOutputStream().flush()
                        } else if (path.contains("releases/latest")) {
                            val json = """
                                {
                                  "tag_name": "v2.0+5",
                                  "draft": false,
                                  "prerelease": false,
                                  "body": "OTA dialog support & playback fixes",
                                  "assets": [
                                    {
                                      "name": "nisou4k-2.0-b5.apk",
                                      "size": ${apkBytes.size},
                                      "digest": "sha256:$realSha",
                                      "browser_download_url": "http://127.0.0.1:${server.localPort}/nisou4k-2.0-b5.apk"
                                    }
                                  ]
                                }
                            """.trimIndent().toByteArray(Charsets.UTF_8)
                            val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${json.size}\r\nConnection: close\r\n\r\n"
                            it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                            it.getOutputStream().write(json)
                            it.getOutputStream().flush()
                        } else {
                            apkRequested.set(true)
                            val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${apkBytes.size}\r\nConnection: close\r\n\r\n"
                            it.getOutputStream().write(resp.toByteArray(Charsets.UTF_8))
                            it.getOutputStream().write(apkBytes)
                            it.getOutputStream().flush()
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val testClient = UpdateEndpoints.createUpdateHttpClient(allowLoopbackForTests = true)
        val downloader = ApkUpdateDownloader(context, client = testClient, allowLoopbackForTests = true)
        val coordinator = UpdateCoordinator(
            context = context,
            manifestUrl = "http://127.0.0.1:${server.localPort}/manifest.json",
            githubLatestReleaseUrl = "http://127.0.0.1:${server.localPort}/releases/latest",
            remoteConfigManager = RemoteConfigManager(context, "http://127.0.0.1:${server.localPort}/cfg.json", testClient, true),
            downloader = downloader,
            logStore = UpdateLogStore(context),
            httpClient = testClient,
            allowLoopbackForTests = true,
            installedVersionCode = 1,
            installedVersionName = "1.0"
        )

        try {
            // Startup check shows dialog WITHOUT downloading before user clicks "Update Now"
            coordinator.checkAndDownloadIfAvailable(manual = false, reason = "startup", autoStartDownload = false)
            val prompted = coordinator.state.value
            assertEquals(UpdateStage.UPDATE_AVAILABLE, prompted.stage)
            assertTrue(prompted.showUpdateDialog)
            assertFalse(prompted.showBanner)
            assertFalse(apkRequested.get())
            assertEquals("2.0", prompted.latestVersion)
            assertEquals(5, prompted.latestVersionCode)
            assertTrue(prompted.releaseNotes.orEmpty().contains("OTA dialog"))
            assertTrue(prompted.pendingManifest?.mandatory == true)

            // Mandatory release cannot be dismissed, even if a stale UI invokes dismiss.
            coordinator.dismissUpdateDialog()
            assertTrue(coordinator.state.value.showUpdateDialog)
            assertFalse(coordinator.state.value.showBanner)

            // Pressing "Update Now" downloads and verifies from the GitHub Release asset URL
            coordinator.startPendingUpdateDownload { file, manifest ->
                assertTrue(UpdateVerifier.verifyChecksum(file, manifest.sha256))
                UpdateVerificationResult.Valid(context.packageName, 5L, "2.0", realSha, "a".repeat(64))
            }
            assertTrue(apkRequested.get())
            val finalState = coordinator.state.value
            assertTrue(finalState.stage == UpdateStage.READY_TO_INSTALL || finalState.stage == UpdateStage.PERMISSION_REQUIRED)
            assertTrue(finalState.signatureVerified)
        } finally {
            running.set(false)
            server.close()
            downloader.cleanupOldApks(null)
        }
    }

    @Test
    fun updateEndpoints_streamingClientDisablesTotalCallTimeout() {
        val defaultClient = UpdateEndpoints.createUpdateHttpClient()
        assertEquals(15_000, defaultClient.readTimeoutMillis)
        assertEquals(33_000, defaultClient.callTimeoutMillis)

        val downloadClient = UpdateEndpoints.createUpdateHttpClient(
            readTimeoutSec = 45L,
            callTimeoutSec = 0L
        )
        assertEquals(45_000, downloadClient.readTimeoutMillis)
        assertEquals(0, downloadClient.callTimeoutMillis)
    }

    @Test
    fun updateEndpoints_acceptsGithubAssetSubdomainsAndRejectsLookalikes() {
        assertTrue(UpdateEndpoints.isTrustedUrl("https://production-release-assets.githubusercontent.com/123/nisou.apk"))
        assertTrue(UpdateEndpoints.isTrustedUrl("https://github-releases.githubusercontent.com/123/nisou.apk"))
        assertTrue(UpdateEndpoints.isTrustedRepoReleaseUrl("https://production-release-assets.githubusercontent.com/123/nisou.apk"))
        assertFalse(UpdateEndpoints.isTrustedUrl("http://production-release-assets.githubusercontent.com/123/nisou.apk"))
        assertFalse(UpdateEndpoints.isTrustedUrl("https://evilgithubusercontent.com/123/nisou.apk"))
        assertFalse(UpdateEndpoints.isTrustedUrl("https://githubusercontent.com.evil.example/123/nisou.apk"))
        assertFalse(UpdateEndpoints.isTrustedUrl("https://user:pass@raw.githubusercontent.com/rokhoualin-cyber/NISOU-film/main/update/release-manifest.json"))
    }

    @Test
    fun downloader_restartsCleanlyFromZeroWhenServerReturnsHttp416() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val payload = "NISOU4K-FRESH-APK-BYTES".toByteArray(Charsets.UTF_8)
        val requestCount = AtomicInteger(0)
        val server = ServerSocket(0)
        val running = AtomicBoolean(true)
        val thread = Thread {
            while (running.get()) {
                try {
                    val sock = server.accept()
                    sock.use { s ->
                        val reader = s.getInputStream().bufferedReader(Charsets.UTF_8)
                        var hasRange = false
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) hasRange = true
                        }
                        requestCount.incrementAndGet()
                        val out = s.getOutputStream()
                        if (hasRange) {
                            out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                            out.flush()
                        } else {
                            out.write("HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
                            out.write(payload)
                            out.flush()
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
        thread.isDaemon = true
        thread.start()

        val testClient = UpdateEndpoints.createUpdateHttpClient(allowLoopbackForTests = true)
        val downloader = ApkUpdateDownloader(context, client = testClient, allowLoopbackForTests = true)
        try {
            val stalePart = downloader.partialApkFile(99)
            stalePart.writeBytes(ByteArray(payload.size - 1) { 0x42 })
            val manifest = com.example.core.model.UpdateManifest(
                versionCode = 99,
                versionName = "9.9",
                apkUrl = "http://127.0.0.1:${server.localPort}/nisou.apk",
                sha256 = UpdateVerifier.sha256Hex(payload),
                sizeBytes = payload.size.toLong(),
                releaseNotes = "416 restart test"
            )

            val outcome = downloader.downloadResumable(manifest) {}
            assertTrue("Expected Completed after 416 auto-restart, got $outcome", outcome is DownloadOutcome.Completed)
            assertEquals(2, requestCount.get())
            val file = (outcome as DownloadOutcome.Completed).apkFile
            assertEquals(String(payload, Charsets.UTF_8), String(file.readBytes(), Charsets.UTF_8))
        } finally {
            running.set(false)
            server.close()
            downloader.cleanupOldApks(null)
        }
    }
}
