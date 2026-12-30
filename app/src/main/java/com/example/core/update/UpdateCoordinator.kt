package com.example.core.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.BuildConfig
import com.example.core.model.UpdateCheckState
import com.example.core.model.UpdateLogLevel
import com.example.core.model.UpdateManifest
import com.example.core.model.UpdateStage
import com.example.core.model.UpdateVerificationResult
import com.example.core.security.RedactedLogger
import com.example.core.security.UpdateVerifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Central coordinator for NISOU4K Online Auto Update & separate Remote Dynamic Config.
 *
 * - Checks silently on app start, on network reconnect, and periodically via JobScheduler.
 * - Automatically downloads newer APKs in the background with Range-based resume.
 * - Verifies size, SHA-256, packageName, versionCode > installed, and signing cert match.
 * - Never shows annoying popups when already up to date.
 * - Hands verified APK to the official Android system installer (always asks user confirmation).
 */
class UpdateCoordinator(
    private val context: Context,
    private val manifestUrl: String = UpdateEndpoints.OFFICIAL_MANIFEST_URL,
    private val remoteConfigManager: RemoteConfigManager = RemoteConfigManager(context),
    private val downloader: ApkUpdateDownloader = ApkUpdateDownloader(context),
    val logStore: UpdateLogStore = UpdateLogStore(context),
    private val httpClient: OkHttpClient = UpdateEndpoints.createUpdateHttpClient(),
    private val allowLoopbackForTests: Boolean = false,
    private val installedVersionCode: Int = BuildConfig.VERSION_CODE,
    private val installedVersionName: String = BuildConfig.VERSION_NAME
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val checkMutex = Mutex()
    private val networkCallbackRegistered = AtomicBoolean(false)
    @Volatile
    private var autoUpdateActive = true

    private val _state = MutableStateFlow(
        UpdateCheckState(
            currentVersion = installedVersionName,
            currentVersionCode = installedVersionCode,
            remoteConfig = remoteConfigManager.loadCached(),
            logEntries = logStore.loadEntries(),
            lastCheckEpochMs = logStore.getLastCheckTime()
        )
    )
    val state: StateFlow<UpdateCheckState> = _state.asStateFlow()

    fun setAutoUpdateEnabled(enabled: Boolean) {
        autoUpdateActive = enabled
        if (enabled) {
            UpdateCheckJobService.schedule(context)
            registerNetworkCallback()
        } else {
            UpdateCheckJobService.cancel(context)
        }
        recordLog(
            UpdateLogLevel.INFO,
            "SETTINGS",
            if (enabled) "Auto-update enabled." else "Auto-update disabled by user."
        )
    }

    fun registerNetworkCallback() {
        if (!networkCallbackRegistered.compareAndSet(false, true)) return
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!autoUpdateActive) return
                    val currentStage = _state.value.stage
                    val shouldResume = currentStage == UpdateStage.FAILED ||
                        currentStage == UpdateStage.PAUSED ||
                        (_state.value.pendingManifest != null && _state.value.readyApkPath == null)
                    val lastCheck = logStore.getLastCheckTime()
                    val stale = System.currentTimeMillis() - lastCheck > NETWORK_RECHECK_COOLDOWN_MS
                    if (shouldResume || stale) {
                        scope.launch {
                            checkAndDownloadIfAvailable(manual = false, reason = "network_restored")
                            syncRemoteConfig(manual = false)
                        }
                    }
                }
            })
        }
    }

    fun dismissBanner() {
        _state.update { it.copy(showBanner = false) }
    }

    suspend fun fetchManifest(): Result<UpdateManifest> = withContext(Dispatchers.IO) {
        if (!UpdateEndpoints.isTrustedUrl(manifestUrl, allowLoopbackForTests)) {
            return@withContext Result.failure(SecurityException("Untrusted update manifest URL rejected."))
        }
        runCatching {
            val req = Request.Builder().url(manifestUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    error("No update manifest published yet (HTTP 404).")
                }
                if (!resp.isSuccessful) {
                    error("Update server returned HTTP ${resp.code}.")
                }
                val body = resp.body ?: error("Empty update manifest response.")
                if (body.contentLength() > UpdateEndpoints.MAX_MANIFEST_BYTES) {
                    error("Update manifest exceeded safe size limit.")
                }
                val bytes = body.byteStream().use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var total = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        total += r
                        if (total > UpdateEndpoints.MAX_MANIFEST_BYTES) {
                            error("Update manifest stream exceeded safe size limit.")
                        }
                        out.write(buf, 0, r)
                    }
                    out.toByteArray()
                }
                UpdateVerifier.parseManifestJson(bytes.toString(Charsets.UTF_8), allowLoopbackForTests).getOrThrow()
            }
        }
    }

    suspend fun checkAndDownloadIfAvailable(
        manual: Boolean,
        reason: String = "startup",
        autoStartDownload: Boolean = true,
        customVerifier: ((File, UpdateManifest) -> UpdateVerificationResult)? = null
    ) {
        if (!checkMutex.tryLock()) return
        try {
            val now = System.currentTimeMillis()
            _state.update {
                it.copy(
                    checking = true,
                    stage = UpdateStage.CHECKING,
                    isManualCheck = manual,
                    errorDetail = null,
                    message = if (manual) "Checking official release source…" else it.message
                )
            }
            val manifestResult = fetchManifest()
            logStore.saveLastCheckTime(now)

            val manifest = manifestResult.getOrElse { err ->
                val safeMsg = RedactedLogger.redactText(err.message ?: "Unable to check for updates.")
                recordLog(
                    if (safeMsg.contains("404")) UpdateLogLevel.INFO else UpdateLogLevel.WARN,
                    "CHECK",
                    "($reason) $safeMsg"
                )
                // Silent when automatic check hits network/404; only show banner if a previous update failed
                _state.update {
                    it.copy(
                        checking = false,
                        stage = if (manual) UpdateStage.FAILED else UpdateStage.IDLE,
                        lastCheckEpochMs = now,
                        errorDetail = if (manual) safeMsg else null,
                        message = if (manual) safeMsg else "",
                        showBanner = false
                    )
                }
                return
            }

            val isNewer = UpdateVerifier.isNewerVersionCode(installedVersionCode.toLong(), manifest.versionCode.toLong())
            if (!isNewer || manifest.apkUrl.isBlank()) {
                downloader.cleanupOldApks(keepVersionCode = null)
                recordLog(
                    UpdateLogLevel.INFO,
                    "CHECK",
                    "($reason) Up to date (v$installedVersionName, code $installedVersionCode)."
                )
                _state.update {
                    it.copy(
                        checking = false,
                        stage = UpdateStage.UP_TO_DATE,
                        latestVersion = manifest.versionName,
                        latestVersionCode = manifest.versionCode,
                        releaseNotes = manifest.releaseNotes,
                        pendingManifest = null,
                        readyApkPath = null,
                        lastCheckEpochMs = now,
                        errorDetail = null,
                        signatureVerified = true,
                        // NEVER show an annoying popup when already up to date!
                        showBanner = false,
                        message = if (manual) "You are on the latest version (v$installedVersionName)." else ""
                    )
                }
                return
            }

            recordLog(
                UpdateLogLevel.INFO,
                "CHECK",
                "Update available: v${manifest.versionName} (code ${manifest.versionCode}, ${manifest.sizeBytes} bytes)."
            )
            downloader.cleanupOldApks(keepVersionCode = manifest.versionCode)
            _state.update {
                it.copy(
                    checking = false,
                    stage = UpdateStage.UPDATE_AVAILABLE,
                    latestVersion = manifest.versionName,
                    latestVersionCode = manifest.versionCode,
                    releaseNotes = manifest.releaseNotes,
                    pendingManifest = manifest,
                    totalBytes = manifest.sizeBytes,
                    lastCheckEpochMs = now,
                    errorDetail = null,
                    showBanner = true,
                    message = "New version v${manifest.versionName} available."
                )
            }

            if (autoStartDownload) {
                downloadAndVerifyInternal(manifest, customVerifier)
            }
        } finally {
            checkMutex.unlock()
        }
    }

    suspend fun retryPendingDownload(
        customVerifier: ((File, UpdateManifest) -> UpdateVerificationResult)? = null
    ) {
        val pending = _state.value.pendingManifest
        if (pending == null) {
            checkAndDownloadIfAvailable(manual = true, reason = "manual_retry", customVerifier = customVerifier)
            return
        }
        if (!checkMutex.tryLock()) return
        try {
            downloadAndVerifyInternal(pending, customVerifier)
        } finally {
            checkMutex.unlock()
        }
    }

    private suspend fun downloadAndVerifyInternal(
        manifest: UpdateManifest,
        customVerifier: ((File, UpdateManifest) -> UpdateVerificationResult)? = null
    ) {
        _state.update {
            it.copy(
                stage = UpdateStage.DOWNLOADING,
                totalBytes = manifest.sizeBytes,
                errorDetail = null,
                showBanner = true,
                message = "Downloading v${manifest.versionName}…"
            )
        }

        val outcome = downloader.downloadResumable(manifest) { progress ->
            _state.update {
                it.copy(
                    stage = UpdateStage.DOWNLOADING,
                    downloadedBytes = progress.downloadedBytes,
                    totalBytes = if (progress.totalBytes > 0L) progress.totalBytes else manifest.sizeBytes,
                    progressPercent = progress.percent,
                    isResumedDownload = progress.resumed,
                    showBanner = true
                )
            }
        }

        when (outcome) {
            is DownloadOutcome.Failed -> {
                val safeErr = RedactedLogger.redactText(outcome.reason)
                recordLog(
                    UpdateLogLevel.ERROR,
                    "DOWNLOAD",
                    "v${manifest.versionName}: $safeErr (saved ${outcome.partialBytes} bytes)"
                )
                _state.update {
                    it.copy(
                        stage = UpdateStage.FAILED,
                        downloadedBytes = outcome.partialBytes,
                        errorDetail = safeErr,
                        message = safeErr,
                        showBanner = true
                    )
                }
            }
            is DownloadOutcome.Completed -> {
                _state.update {
                    it.copy(
                        stage = UpdateStage.VERIFYING,
                        progressPercent = 100,
                        downloadedBytes = outcome.apkFile.length(),
                        message = "Verifying SHA-256 & signing certificate…"
                    )
                }
                val verification = withContext(Dispatchers.IO) {
                    customVerifier?.invoke(outcome.apkFile, manifest)
                        ?: UpdateVerifier.verifyApkFile(context, outcome.apkFile, manifest, installedVersionCode.toLong())
                }
                when (verification) {
                    is UpdateVerificationResult.Invalid -> {
                        // Immediately delete untrusted / corrupted APK!
                        runCatching { outcome.apkFile.delete() }
                        val safeReason = RedactedLogger.redactText(verification.reason)
                        recordLog(UpdateLogLevel.ERROR, "VERIFY", "Rejected v${manifest.versionName}: $safeReason")
                        _state.update {
                            it.copy(
                                stage = UpdateStage.FAILED,
                                signatureVerified = false,
                                readyApkPath = null,
                                downloadedBytes = 0L,
                                progressPercent = 0,
                                errorDetail = safeReason,
                                message = safeReason,
                                showBanner = true
                            )
                        }
                    }
                    is UpdateVerificationResult.Valid -> {
                        recordLog(
                            UpdateLogLevel.SUCCESS,
                            "VERIFY",
                            "Verified v${verification.versionName} (SHA-256 & signing cert match)."
                        )
                        val canInstall = ApkInstaller.canRequestInstall(context)
                        _state.update {
                            it.copy(
                                stage = if (canInstall) UpdateStage.READY_TO_INSTALL else UpdateStage.PERMISSION_REQUIRED,
                                signatureVerified = true,
                                readyApkPath = outcome.apkFile.absolutePath,
                                errorDetail = null,
                                showBanner = true,
                                message = if (canInstall) {
                                    "Update v${verification.versionName} verified and ready to install."
                                } else {
                                    "Allow NISOU4K to install updates, then tap Install."
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    fun installReadyUpdate(currentSectionRoute: String): Result<Unit> {
        val path = _state.value.readyApkPath
            ?: return Result.failure(IllegalStateException("No verified APK ready."))
        val apkFile = File(path)
        if (!apkFile.exists()) {
            _state.update {
                it.copy(
                    stage = UpdateStage.FAILED,
                    readyApkPath = null,
                    errorDetail = "Downloaded APK was removed. Tap Retry."
                )
            }
            return Result.failure(IllegalStateException("Downloaded APK file missing."))
        }

        logStore.saveLastSectionBeforeUpdate(currentSectionRoute)

        if (!ApkInstaller.canRequestInstall(context)) {
            recordLog(UpdateLogLevel.WARN, "INSTALL", "Install permission required — opening system settings.")
            _state.update { it.copy(stage = UpdateStage.PERMISSION_REQUIRED, showBanner = true) }
            return ApkInstaller.launchUnknownSourcesSettings(context)
        }

        val result = ApkInstaller.launchInstaller(context, apkFile)
        if (result.isSuccess) {
            recordLog(UpdateLogLevel.INFO, "INSTALL", "Opened official Android installer for user confirmation.")
        } else {
            val safeErr = RedactedLogger.redactText(result.exceptionOrNull()?.message ?: "Could not launch installer.")
            recordLog(UpdateLogLevel.ERROR, "INSTALL", safeErr)
            _state.update {
                it.copy(stage = UpdateStage.FAILED, errorDetail = safeErr, message = safeErr, showBanner = true)
            }
        }
        return result
    }

    fun refreshInstallPermissionState() {
        val ready = _state.value.readyApkPath ?: return
        if (!File(ready).exists()) return
        val canInstall = ApkInstaller.canRequestInstall(context)
        _state.update {
            it.copy(
                stage = if (canInstall) UpdateStage.READY_TO_INSTALL else UpdateStage.PERMISSION_REQUIRED
            )
        }
    }

    suspend fun syncRemoteConfig(manual: Boolean) {
        val res = remoteConfigManager.fetchAndCache()
        res.onSuccess { cfg ->
            recordLog(
                UpdateLogLevel.SUCCESS,
                "CONFIG",
                "Remote config v${cfg.configVersion} verified and applied."
            )
            _state.update { it.copy(remoteConfig = cfg) }
        }.onFailure { err ->
            val msg = RedactedLogger.redactText(err.message ?: "Remote config sync skipped.")
            if (manual || !msg.contains("404")) {
                recordLog(UpdateLogLevel.WARN, "CONFIG", msg)
            }
        }
    }

    fun clearUpdateLogs() {
        logStore.clearLogs()
        _state.update { it.copy(logEntries = emptyList()) }
    }

    private fun recordLog(level: UpdateLogLevel, category: String, message: String) {
        val entries = logStore.append(level, category, message)
        _state.update { it.copy(logEntries = entries) }
    }

    companion object {
        private const val NETWORK_RECHECK_COOLDOWN_MS = 30L * 60L * 1000L // 30 minutes
    }
}
