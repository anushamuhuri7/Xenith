package com.xenith.app.ui.mascot

enum class MascotState {
    REST_ENTER,
    REST_IDLE,
    OVERRIDE_HOLD,
    OVERRIDE_USED,
    SLEEP,
    COMPLETE,
}

object MascotFormatter {
    fun formatCountdown(remainingMs: Long): String {
        val totalSeconds = ((remainingMs + 999L) / 1_000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return "%02d:%02d".format(minutes, seconds)
    }

    fun formatDurationCompact(durationMs: Long): String {
        val totalSeconds = (durationMs / 1_000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
            hours > 0L -> "${hours}h"
            minutes > 0L && seconds > 0L -> "${minutes}m ${seconds}s"
            minutes > 0L -> "${minutes}m"
            else -> "${seconds}s"
        }
    }

    fun formatTimeOfDay(minuteOfDay: Int): String {
        val normalized = ((minuteOfDay % 1440) + 1440) % 1440
        val hour = normalized / 60
        val minute = normalized % 60
        return "%02d:%02d".format(hour, minute)
    }

    fun calculateProgress(remainingMs: Long, totalMs: Long): Float {
        if (totalMs <= 0L) return 0f
        return (1f - (remainingMs.toFloat() / totalMs.toFloat())).coerceIn(0f, 1f)
    }
}
