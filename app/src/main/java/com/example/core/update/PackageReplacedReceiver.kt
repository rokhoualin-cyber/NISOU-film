package com.example.core.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.BuildConfig
import com.example.MainActivity
import com.example.core.model.UpdateLogLevel

/**
 * Triggered by Android after NISOU4K finishes updating to a newer APK.
 * 1. Cleans up old downloaded APK files to free storage.
 * 2. Records the verified update completion in the redacted update log.
 * 3. Best-effort reopens MainActivity so the user resumes on their previous screen
 *    with all subscriptions, isolated SQLite databases, and settings intact.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        runCatching {
            ApkUpdateDownloader(context).cleanupOldApks(keepVersionCode = null)
        }
        runCatching {
            UpdateLogStore(context).append(
                level = UpdateLogLevel.SUCCESS,
                category = "POST_UPDATE",
                rawMessage = "Updated to NISOU4K v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})."
            )
        }
        // Best-effort relaunch (Android 10+ may restrict background starts depending on OEM/TV state;
        // if blocked, the saved previous screen still restores cleanly on next app open).
        runCatching {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_RESTORED_AFTER_UPDATE, true)
            }
            context.startActivity(launchIntent)
        }
    }

    companion object {
        const val EXTRA_RESTORED_AFTER_UPDATE = "nisou4k_restored_after_update"
    }
}
