package com.example.core.update

import android.content.Context
import com.example.core.model.UpdateManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val percent: Int,
    val resumed: Boolean
)

sealed class DownloadOutcome {
    data class Completed(val apkFile: File, val resumed: Boolean) : DownloadOutcome()
    data class Failed(val reason: String, val partialBytes: Long, val canResume: Boolean) : DownloadOutcome()
}

/**
 * Resumable APK downloader strictly confined inside app-private `filesDir/updates/`.
 * Supports HTTP Range resume (`206 Partial Content`), safe restarts on `200 OK`,
 * strict size bounds, progress reporting, and host-verified redirects.
 */
class ApkUpdateDownloader(
    private val context: Context,
    private val client: OkHttpClient = UpdateEndpoints.createUpdateHttpClient(
        readTimeoutSec = 45L,
        callTimeoutSec = 0L
    ),
    private val allowLoopbackForTests: Boolean = false
) {
    fun updatesDirectory(): File {
        val dir = File(context.filesDir, "updates")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun resolveSafeUpdateFile(fileName: String): File {
        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val baseDir = updatesDirectory().canonicalFile
        val target = File(baseDir, safeName).canonicalFile
        val prefix = baseDir.path + File.separator
        require(target.path.startsWith(prefix)) { "Unsafe update file path rejected." }
        return target
    }

    fun finalApkFile(versionCode: Int): File = resolveSafeUpdateFile("nisou4k-update-$versionCode.apk")
    fun partialApkFile(versionCode: Int): File = resolveSafeUpdateFile("nisou4k-update-$versionCode.apk.part")

    fun cleanupOldApks(keepVersionCode: Int? = null) {
        val dir = updatesDirectory()
        val keepFinal = keepVersionCode?.let { "nisou4k-update-$it.apk" }
        val keepPart = keepVersionCode?.let { "nisou4k-update-$it.apk.part" }
        dir.listFiles()?.forEach { file ->
            if (file.name != keepFinal && file.name != keepPart) {
                runCatching { file.delete() }
            }
        }
    }

    suspend fun downloadResumable(
        manifest: UpdateManifest,
        onProgress: (DownloadProgress) -> Unit
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        if (!UpdateEndpoints.isTrustedUrl(manifest.apkUrl, allowLoopbackForTests)) {
            return@withContext DownloadOutcome.Failed(
                reason = "Untrusted APK download URL rejected.",
                partialBytes = 0L,
                canResume = false
            )
        }
        val finalFile = finalApkFile(manifest.versionCode)
        val partFile = partialApkFile(manifest.versionCode)

        // Reuse already-downloaded file if size matches (caller still runs full SHA-256 & cert check)
        if (finalFile.exists() && manifest.sizeBytes > 0L && finalFile.length() == manifest.sizeBytes) {
            onProgress(DownloadProgress(manifest.sizeBytes, manifest.sizeBytes, 100, false))
            return@withContext DownloadOutcome.Completed(finalFile, resumed = false)
        }

        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (manifest.sizeBytes > 0L && existingBytes > manifest.sizeBytes) {
            partFile.delete()
        }
        var resumeOffset = if (partFile.exists() && partFile.length() > 0L) partFile.length() else 0L
        var restartedAfter416 = false

        var lastOutcome: DownloadOutcome = DownloadOutcome.Failed(
            reason = "Download interrupted.",
            partialBytes = resumeOffset,
            canResume = resumeOffset > 0L
        )
        for (attempt in 0..1) {
            val reqBuilder = Request.Builder()
                .url(manifest.apkUrl)
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
            if (resumeOffset > 0L) {
                reqBuilder.header("Range", "bytes=$resumeOffset-")
            }

            val outcome = try {
                client.newCall(reqBuilder.build()).execute().use { response ->
                    val code = response.code
                    val isResumed = (code == 206 && resumeOffset > 0L)

                    if (code == 416 && resumeOffset > 0L) {
                        // Server says range is already complete or invalid — reset and restart cleanly once.
                        partFile.delete()
                        if (!restartedAfter416) {
                            restartedAfter416 = true
                            resumeOffset = 0L
                            return@use null
                        }
                        return@use DownloadOutcome.Failed(
                            reason = "Partial download range invalid (HTTP 416). Retry to restart cleanly.",
                            partialBytes = 0L,
                            canResume = true
                        )
                    }

                    if (!response.isSuccessful && code != 206) {
                        return@use DownloadOutcome.Failed(
                            reason = "Update download failed with HTTP $code.",
                            partialBytes = resumeOffset,
                            canResume = resumeOffset > 0L
                        )
                    }

                val body = response.body ?: return@withContext DownloadOutcome.Failed(
                    reason = "Empty response from update server.",
                    partialBytes = resumeOffset,
                    canResume = resumeOffset > 0L
                )

                val bodyLength = body.contentLength()
                val expectedTotal = when {
                    manifest.sizeBytes > 0L -> manifest.sizeBytes
                    isResumed && bodyLength > 0L -> resumeOffset + bodyLength
                    bodyLength > 0L -> bodyLength
                    else -> -1L
                }
                if (expectedTotal > UpdateEndpoints.MAX_APK_BYTES) {
                    return@withContext DownloadOutcome.Failed(
                        reason = "Update file exceeds safe size limit.",
                        partialBytes = 0L,
                        canResume = false
                    )
                }

                var written = if (isResumed) resumeOffset else 0L
                val maxAllowed = if (manifest.sizeBytes > 0L) manifest.sizeBytes else UpdateEndpoints.MAX_APK_BYTES

                body.byteStream().use { input ->
                    val outStream = if (isResumed) {
                        val raf = RandomAccessFile(partFile, "rw")
                        raf.seek(resumeOffset)
                        raf
                    } else {
                        null
                    }
                    try {
                        val buf = ByteArray(16 * 1024)
                        var lastReportedPct = -1
                        if (outStream != null) {
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                written += read
                                if (written > maxAllowed) {
                                    throw SecurityException("Downloaded data exceeded expected APK size.")
                                }
                                outStream.write(buf, 0, read)
                                val pct = computePercent(written, expectedTotal)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    onProgress(DownloadProgress(written, expectedTotal, pct, true))
                                }
                            }
                        } else {
                            FileOutputStream(partFile, false).use { fos ->
                                while (true) {
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    written += read
                                    if (written > maxAllowed) {
                                        throw SecurityException("Downloaded data exceeded expected APK size.")
                                    }
                                    fos.write(buf, 0, read)
                                    val pct = computePercent(written, expectedTotal)
                                    if (pct != lastReportedPct) {
                                        lastReportedPct = pct
                                        onProgress(DownloadProgress(written, expectedTotal, pct, false))
                                    }
                                }
                            }
                        }
                    } finally {
                        outStream?.close()
                    }
                }

                if (manifest.sizeBytes > 0L && partFile.length() != manifest.sizeBytes) {
                    return@withContext DownloadOutcome.Failed(
                        reason = "Download incomplete (${partFile.length()} / ${manifest.sizeBytes} bytes). Tap Retry to resume.",
                        partialBytes = partFile.length(),
                        canResume = true
                    )
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                    onProgress(DownloadProgress(finalFile.length(), finalFile.length(), 100, isResumed))
                    DownloadOutcome.Completed(finalFile, resumed = isResumed)
                }
            } catch (t: Throwable) {
                val saved = if (partFile.exists()) partFile.length() else 0L
                DownloadOutcome.Failed(
                    reason = t.message?.takeIf { it.isNotBlank() } ?: "Download interrupted.",
                    partialBytes = saved,
                    canResume = saved > 0L
                )
            }
            if (outcome != null) {
                lastOutcome = outcome
                break
            }
        }
        lastOutcome
    }

    private fun computePercent(downloaded: Long, total: Long): Int {
        if (total <= 0L) return 0
        return ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
    }
}
