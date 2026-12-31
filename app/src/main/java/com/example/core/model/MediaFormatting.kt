package com.example.core.model

/**
 * Pure formatting helpers shared by the player, detail sheets and Home rails.
 * Kept free of Android/Compose dependencies so they can be unit tested on the JVM.
 */

/** Returns a factual container label from the stream URL instead of guessing video resolution. */
fun streamFormatLabel(streamUrl: String): String {
    val path = streamUrl.substringBefore('?').substringBefore('#').lowercase()
    return when {
        path.endsWith(".m3u8") -> "HLS"
        path.endsWith(".mpd") -> "DASH"
        path.endsWith(".mp4") || path.endsWith(".m4v") -> "MP4"
        path.endsWith(".mkv") -> "MKV"
        path.endsWith(".ts") -> "MPEG-TS"
        path.endsWith(".avi") -> "AVI"
        else -> ""
    }
}

/** Compact runtime label such as `45m`, `2h 5m` (never returns a zero-minute label). */
fun formatDetailDuration(durationMs: Long): String {
    val totalMinutes = (durationMs / 60_000L).coerceAtLeast(1L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
}
