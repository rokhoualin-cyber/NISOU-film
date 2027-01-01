package com.example.core.epg

/**
 * Pure domain models for NISOU4K XMLTV Electronic Program Guide & Reminders.
 */
data class EpgSourceUi(
    val id: Long,
    val label: String,
    val url: String,
    val subscriptionId: Long?,
    val isAutoXtream: Boolean,
    val lastSyncedEpochMs: Long,
    val channelCount: Int,
    val programCount: Int,
    val lastError: String?
) {
    /** Redacts query-string secrets (username/password) for safe display in the UI. */
    val displayUrl: String
        get() = url
            .replace(Regex("""([?&](?:username|password|token|pass)=)[^&]*""", RegexOption.IGNORE_CASE), "$1••••")
}

data class EpgProgrammeUi(
    val id: String,
    val sourceId: Long,
    val channelKey: String,
    val title: String,
    val description: String,
    val category: String,
    val startEpochMs: Long,
    val stopEpochMs: Long
) {
    fun isLiveAt(nowMs: Long): Boolean = nowMs >= startEpochMs && nowMs < stopEpochMs

    fun progressAt(nowMs: Long): Float {
        val dur = stopEpochMs - startEpochMs
        if (dur <= 0L) return 0f
        return ((nowMs - startEpochMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
    }

    fun remainingMinutesAt(nowMs: Long): Int {
        if (nowMs >= stopEpochMs) return 0
        return ((stopEpochMs - nowMs) / 60_000L).toInt().coerceAtLeast(1)
    }
}

data class ChannelEpgSchedule(
    val channelTitle: String,
    val matchedChannelName: String? = null,
    val now: EpgProgrammeUi? = null,
    val next: EpgProgrammeUi? = null,
    val upcoming: List<EpgProgrammeUi> = emptyList(),
    val matchedSourceCount: Int = 0
) {
    val hasData: Boolean
        get() = now != null || next != null || upcoming.isNotEmpty()
}

data class EpgReminderUi(
    val id: Long,
    val requestCode: Int,
    val subscriptionId: Long,
    val mediaItemId: String,
    val channelTitle: String,
    val streamUrl: String,
    val logoUrl: String,
    val category: String,
    val sectionTag: String,
    val languageTag: String,
    val programTitle: String,
    val startEpochMs: Long,
    val stopEpochMs: Long,
    val leadMinutes: Int,
    val triggerAtEpochMs: Long,
    val createdAtEpochMs: Long
)

data class EpgSyncResult(
    val sourceId: Long,
    val channelCount: Int,
    val programCount: Int,
    val error: String? = null
)

data class EpgDialogState(
    val isOpen: Boolean = false,
    val targetChannel: com.example.core.model.MediaItemUi? = null,
    val schedule: ChannelEpgSchedule = ChannelEpgSchedule(""),
    val isLoadingSchedule: Boolean = false,
    val isSyncingSourceId: Long? = null,
    val selectedLeadMinutes: Int = 5
)

sealed class EpgReminderActionResult {
    data class Scheduled(val reminder: EpgReminderUi) : EpgReminderActionResult()
    data object Cancelled : EpgReminderActionResult()
    data object AlreadyStarted : EpgReminderActionResult()
}
