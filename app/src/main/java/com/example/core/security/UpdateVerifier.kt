package com.example.core.security

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import com.example.core.model.DnsMode
import com.example.core.model.RemoteDynamicConfig
import com.example.core.model.UpdateManifest
import com.example.core.model.UpdateVerificationResult
import com.example.core.update.UpdateEndpoints
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Strict update & remote-config integrity verification helper.
 *
 * Guarantees before any APK reaches the Android installer:
 * 1. Source URL uses HTTPS and an allowlisted official host.
 * 2. Exact file size and SHA-256 checksum match the release manifest.
 * 3. Archive package name strictly matches NISOU4K and versionCode strictly increases.
 * 4. Archive signing certificate SHA-256 matches the installed app's signing certificate.
 */
object UpdateVerifier {
    private val HEX_64_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun verifyChecksum(file: File, expectedSha256: String): Boolean {
        val clean = expectedSha256.trim()
        if (!file.exists() || !HEX_64_REGEX.matches(clean)) return false
        return sha256Hex(file).equals(clean, ignoreCase = true)
    }

    fun isNewerVersion(current: String, candidate: String): Boolean {
        val cur = current.split(".").mapNotNull { it.toIntOrNull() }
        val cand = candidate.split(".").mapNotNull { it.toIntOrNull() }
        val len = maxOf(cur.size, cand.size)
        for (i in 0 until len) {
            val a = cur.getOrElse(i) { 0 }
            val b = cand.getOrElse(i) { 0 }
            if (b > a) return true
            if (b < a) return false
        }
        return false
    }

    fun isNewerVersionCode(currentCode: Long, candidateCode: Long): Boolean =
        candidateCode > currentCode

    fun parseManifestJson(
        rawJson: String,
        allowLoopbackForTests: Boolean = false
    ): Result<UpdateManifest> {
        return runCatching {
            val obj = JSONObject(rawJson)
            val versionCode = obj.optInt("versionCode", -1)
            val versionName = obj.optString("versionName").trim()
            val apkUrl = obj.optString("apkUrl").trim()
            val sizeBytes = obj.optLong("sizeBytes", 0L)
            val sha256 = obj.optString("sha256").trim().lowercase()
            val releaseNotes = RedactedLogger.redactText(obj.optString("releaseNotes").trim()).take(800)
            val minSupported = obj.optInt("minSupportedVersionCode", 1).coerceAtLeast(1)
            val mandatory = obj.optBoolean("mandatory", false)
            val publishedAt = obj.optString("publishedAt").trim().take(40)

            require(versionCode > 0) { "Manifest missing valid versionCode." }
            require(versionName.isNotEmpty() && versionName.length <= 32) { "Manifest missing valid versionName." }

            if (apkUrl.isNotEmpty()) {
                require(UpdateEndpoints.isTrustedUrl(apkUrl, allowLoopbackForTests)) {
                    "APK URL is not from an official trusted HTTPS source."
                }
                require(HEX_64_REGEX.matches(sha256)) {
                    "Manifest missing valid 64-char SHA-256 checksum."
                }
                require(sizeBytes in 1..UpdateEndpoints.MAX_APK_BYTES) {
                    "Manifest sizeBytes is out of safe bounds."
                }
            }

            UpdateManifest(
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrl,
                sizeBytes = sizeBytes,
                sha256 = sha256,
                releaseNotes = releaseNotes,
                minSupportedVersionCode = minSupported,
                mandatory = mandatory,
                publishedAtIso = publishedAt
            )
        }
    }

    /**
     * Parses remote dynamic JSON config strictly as inert data.
     * Never accepts executable URLs, scripts, .dex/.jar/.so paths, or subscription overrides.
     */
    fun parseRemoteConfigJson(rawJson: String, syncedAtMs: Long = System.currentTimeMillis()): Result<RemoteDynamicConfig> {
        return runCatching {
            val obj = JSONObject(rawJson)
            val allowedDnsPresets = setOf("", "SYSTEM", "CLOUDFLARE", "GOOGLE", "QUAD9")
            val rawDnsPreset = obj.optString("recommendedDnsPreset").trim().uppercase()
            val safeDnsPreset = if (rawDnsPreset in allowedDnsPresets) {
                if (rawDnsPreset == "SYSTEM") DnsMode.SYSTEM.name else rawDnsPreset
            } else {
                ""
            }
            val rawTimeout = if (obj.has("suggestedTimeoutSec") && !obj.isNull("suggestedTimeoutSec")) {
                obj.optInt("suggestedTimeoutSec", -1).takeIf { it in 5..45 }
            } else null

            RemoteDynamicConfig(
                configVersion = obj.optInt("configVersion", 1).coerceAtLeast(1),
                updatedAtIso = obj.optString("updatedAt").trim().take(40),
                announcementAr = RedactedLogger.redactText(obj.optString("announcementAr").trim()).take(240),
                announcementFr = RedactedLogger.redactText(obj.optString("announcementFr").trim()).take(240),
                announcementEn = RedactedLogger.redactText(obj.optString("announcementEn").trim()).take(240),
                recommendedDnsPreset = safeDnsPreset,
                suggestedTimeoutSec = rawTimeout,
                maintenanceNotice = RedactedLogger.redactText(obj.optString("maintenanceNotice").trim()).take(240),
                sourceVerified = true,
                lastSyncedEpochMs = syncedAtMs
            )
        }
    }

    /**
     * Pure deterministic verification check suitable for both production and unit tests.
     */
    fun verifyApkIntegrityMetadata(
        file: File,
        expectedSizeBytes: Long,
        expectedSha256: String,
        expectedPackageName: String,
        installedVersionCode: Long,
        installedCertDigests: Set<String>,
        archivePackageName: String?,
        archiveVersionCode: Long,
        archiveVersionName: String?,
        archiveCertDigests: Set<String>
    ): UpdateVerificationResult {
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            return UpdateVerificationResult.Invalid("Downloaded APK file is missing or empty.")
        }
        if (expectedSizeBytes > 0L && file.length() != expectedSizeBytes) {
            return UpdateVerificationResult.Invalid(
                "APK size mismatch (expected $expectedSizeBytes bytes, got ${file.length()} bytes)."
            )
        }
        if (!HEX_64_REGEX.matches(expectedSha256.trim())) {
            return UpdateVerificationResult.Invalid("Release manifest contains an invalid SHA-256 digest.")
        }
        val actualSha = sha256Hex(file)
        if (!actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
            return UpdateVerificationResult.Invalid("SHA-256 checksum mismatch — file rejected for safety.")
        }
        if (archivePackageName.isNullOrBlank() || archivePackageName != expectedPackageName) {
            return UpdateVerificationResult.Invalid(
                "Package name mismatch (expected $expectedPackageName, got ${archivePackageName ?: "unreadable"})."
            )
        }
        if (archiveVersionCode <= installedVersionCode) {
            return UpdateVerificationResult.Invalid(
                "Downgrade or duplicate blocked (installed $installedVersionCode, candidate $archiveVersionCode)."
            )
        }
        if (installedCertDigests.isEmpty() || archiveCertDigests.isEmpty()) {
            return UpdateVerificationResult.Invalid("Could not read APK signing certificate.")
        }
        val certMatches = archiveCertDigests.any { it in installedCertDigests }
        if (!certMatches) {
            return UpdateVerificationResult.Invalid("APK signing certificate does NOT match installed NISOU4K certificate.")
        }
        return UpdateVerificationResult.Valid(
            packageName = archivePackageName,
            versionCode = archiveVersionCode,
            versionName = archiveVersionName.orEmpty().ifBlank { archiveVersionCode.toString() },
            sha256Hex = actualSha,
            signingCertSha256 = archiveCertDigests.first()
        )
    }

    /**
     * Full end-to-end Android verification combining file size, SHA-256, package info,
     * anti-downgrade versionCode check, and signing certificate fingerprint match.
     */
    @Suppress("DEPRECATION")
    fun verifyApkFile(
        context: Context,
        apkFile: File,
        manifest: UpdateManifest,
        installedVersionCode: Long
    ): UpdateVerificationResult {
        if (!apkFile.exists() || !apkFile.isFile) {
            return UpdateVerificationResult.Invalid("APK file not found.")
        }
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo: PackageInfo = runCatching {
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        }.getOrNull() ?: return UpdateVerificationResult.Invalid("Corrupted or unreadable APK archive.")

        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            archiveInfo.versionCode.toLong()
        }
        val installedDigests = getInstalledSigningCertDigests(context)
        val archiveDigests = extractCertDigests(archiveInfo)

        return verifyApkIntegrityMetadata(
            file = apkFile,
            expectedSizeBytes = manifest.sizeBytes,
            expectedSha256 = manifest.sha256,
            expectedPackageName = context.packageName,
            installedVersionCode = installedVersionCode,
            installedCertDigests = installedDigests,
            archivePackageName = archiveInfo.packageName,
            archiveVersionCode = archiveVersionCode,
            archiveVersionName = archiveInfo.versionName,
            archiveCertDigests = archiveDigests
        )
    }

    @Suppress("DEPRECATION")
    fun getInstalledSigningCertDigests(context: Context): Set<String> {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull() ?: return emptySet()
        return extractCertDigests(info)
    }

    @Suppress("DEPRECATION")
    private fun extractCertDigests(info: PackageInfo): Set<String> {
        val sigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo == null) null
            else if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.signingCertificateHistory
        } else {
            info.signatures
        }
        if (sigs.isNullOrEmpty()) return emptySet()
        return sigs.map { sha256Hex(it.toByteArray()).lowercase() }.toSet()
    }
}
