package com.example.core.model

/**
 * Strongly-typed data models for NISOU4K's HTTPS-only Online Auto Update system,
 * separate Remote Dynamic Config, and redacted Update Log.
 */
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val releaseNotes: String = "",
    val minSupportedVersionCode: Int = 1,
    val mandatory: Boolean = false,
    val publishedAtIso: String = ""
)

enum class UpdateStage {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    PAUSED,
    VERIFYING,
    READY_TO_INSTALL,
    PERMISSION_REQUIRED,
    FAILED
}

data class RemoteDynamicConfig(
    val configVersion: Int = 0,
    val updatedAtIso: String = "",
    val announcementAr: String = "",
    val announcementFr: String = "",
    val announcementEn: String = "",
    val recommendedDnsPreset: String = "",
    val suggestedTimeoutSec: Int? = null,
    val maintenanceNotice: String = "",
    val sourceVerified: Boolean = false,
    val lastSyncedEpochMs: Long = 0L
) {
    fun localizedAnnouncement(language: AppLanguage): String = when (language) {
        AppLanguage.ARABIC -> announcementAr.ifBlank { announcementEn }
        AppLanguage.FRENCH -> announcementFr.ifBlank { announcementEn }
        AppLanguage.ENGLISH -> announcementEn.ifBlank { announcementFr }
    }
}

enum class UpdateLogLevel { INFO, SUCCESS, WARN, ERROR }

data class UpdateLogEntry(
    val timestampMs: Long,
    val level: UpdateLogLevel,
    val category: String,
    val message: String
)

sealed class UpdateVerificationResult {
    data class Valid(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val sha256Hex: String,
        val signingCertSha256: String
    ) : UpdateVerificationResult()

    data class Invalid(val reason: String) : UpdateVerificationResult()
}

data class UpdateCheckState(
    val checking: Boolean = false,
    val stage: UpdateStage = UpdateStage.IDLE,
    val currentVersion: String = "1.0",
    val currentVersionCode: Int = 1,
    val latestVersion: String? = null,
    val latestVersionCode: Int? = null,
    val releaseNotes: String? = null,
    val signatureVerified: Boolean = false,
    val message: String = "",
    val errorDetail: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progressPercent: Int = 0,
    val isResumedDownload: Boolean = false,
    val readyApkPath: String? = null,
    val pendingManifest: UpdateManifest? = null,
    val releaseTag: String? = null,
    val showUpdateDialog: Boolean = false,
    val showBanner: Boolean = false,
    val remoteConfig: RemoteDynamicConfig = RemoteDynamicConfig(),
    val logEntries: List<UpdateLogEntry> = emptyList(),
    val lastCheckEpochMs: Long = 0L,
    val isManualCheck: Boolean = false
)
