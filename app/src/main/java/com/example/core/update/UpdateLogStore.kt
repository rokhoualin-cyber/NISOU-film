package com.example.core.update

import android.content.Context
import com.example.core.model.UpdateLogEntry
import com.example.core.model.UpdateLogLevel
import com.example.core.security.RedactedLogger
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight local store for:
 * 1. Redacted Update & Error history log (max 60 entries, never logs credentials or subscription URLs).
 * 2. Previous screen route & post-update restoration flag.
 * 3. Last verified update manifest metadata.
 */
class UpdateLogStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun append(level: UpdateLogLevel, category: String, rawMessage: String, timestampMs: Long = System.currentTimeMillis()): List<UpdateLogEntry> {
        val safeMessage = RedactedLogger.redactText(rawMessage).take(260)
        val safeCategory = category.uppercase().take(16)
        val current = loadEntries().toMutableList()
        current.add(0, UpdateLogEntry(timestampMs, level, safeCategory, safeMessage))
        val trimmed = current.take(MAX_ENTRIES)
        saveEntries(trimmed)
        return trimmed
    }

    @Synchronized
    fun loadEntries(): List<UpdateLogEntry> {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val lvl = runCatching { UpdateLogLevel.valueOf(obj.optString("level")) }
                        .getOrDefault(UpdateLogLevel.INFO)
                    add(
                        UpdateLogEntry(
                            timestampMs = obj.optLong("ts"),
                            level = lvl,
                            category = obj.optString("cat"),
                            message = obj.optString("msg")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clearLogs() {
        prefs.edit().remove(KEY_LOGS).apply()
    }

    fun saveLastSectionBeforeUpdate(route: String) {
        prefs.edit()
            .putString(KEY_LAST_SECTION, route)
            .putBoolean(KEY_PENDING_RESTORE, true)
            .apply()
    }

    fun saveLastSection(route: String) {
        prefs.edit().putString(KEY_LAST_SECTION, route).apply()
    }

    fun consumePostUpdateRestoreRoute(): String? {
        val pending = prefs.getBoolean(KEY_PENDING_RESTORE, false)
        if (!pending) return null
        val route = prefs.getString(KEY_LAST_SECTION, null)
        prefs.edit().putBoolean(KEY_PENDING_RESTORE, false).apply()
        return route
    }

    fun saveLastCheckTime(epochMs: Long) {
        prefs.edit().putLong(KEY_LAST_CHECK, epochMs).apply()
    }

    fun getLastCheckTime(): Long = prefs.getLong(KEY_LAST_CHECK, 0L)

    private fun saveEntries(entries: List<UpdateLogEntry>) {
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("ts", entry.timestampMs)
                    put("level", entry.level.name)
                    put("cat", entry.category)
                    put("msg", entry.message)
                }
            )
        }
        prefs.edit().putString(KEY_LOGS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "nisou4k_update_store"
        private const val KEY_LOGS = "update_logs_json"
        private const val KEY_LAST_SECTION = "last_section_route"
        private const val KEY_PENDING_RESTORE = "pending_post_update_restore"
        private const val KEY_LAST_CHECK = "last_check_epoch_ms"
        private const val MAX_ENTRIES = 60
    }
}
