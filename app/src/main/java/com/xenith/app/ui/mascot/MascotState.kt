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

    fun calculateProgress(remainingMs: Long, totalMs: Long): Float {
        if (totalMs <= 0L) return 0f
        return (1f - (remainingMs.toFloat() / totalMs.toFloat())).coerceIn(0f, 1f)
    }
}
