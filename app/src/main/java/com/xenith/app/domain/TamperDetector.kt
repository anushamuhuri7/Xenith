package com.xenith.app.domain

import kotlin.math.abs

/**
 * Pure Kotlin detector for clock tampering, unexpected reboots, and monotonic/wall-clock drift.
 */
object TamperDetector {
    enum class SignalType {
        BACKWARD_WALL_CLOCK_JUMP,
        FORWARD_WALL_CLOCK_JUMP,
        MONOTONIC_RESET_WITHOUT_SHUTDOWN,
        CLOCK_DRIFT_DETECTED,
    }

    enum class Severity {
        LOW,
        MEDIUM,
        HIGH,
    }

    data class TamperSignal(
        val type: SignalType,
        val severity: Severity,
        val wallDeltaMs: Long,
        val elapsedDeltaMs: Long,
        val driftMs: Long,
        val detectedAtWallMs: Long,
    )

    data class Config(
        val maxAllowedDriftMs: Long = DEFAULT_MAX_DRIFT_MS,
        val suspiciousJumpMs: Long = DEFAULT_SUSPICIOUS_JUMP_MS,
    ) {
        companion object {
            const val DEFAULT_MAX_DRIFT_MS: Long = 120_000L // 2 minutes
            const val DEFAULT_SUSPICIOUS_JUMP_MS: Long = 10 * 60_000L // 10 minutes
        }
    }

    fun inspect(
        previousWallMs: Long,
        previousElapsedMs: Long,
        currentWallMs: Long,
        currentElapsedMs: Long,
        knownShutdownOccurred: Boolean = false,
        config: Config = Config(),
    ): List<TamperSignal> {
        val signals = mutableListOf<TamperSignal>()
        val wallDelta = currentWallMs - previousWallMs
        val elapsedDelta = currentElapsedMs - previousElapsedMs

        if (elapsedDelta < 0L) {
            if (!knownShutdownOccurred) {
                signals.add(
                    TamperSignal(
                        type = SignalType.MONOTONIC_RESET_WITHOUT_SHUTDOWN,
                        severity = Severity.MEDIUM,
                        wallDeltaMs = wallDelta,
                        elapsedDeltaMs = elapsedDelta,
                        driftMs = wallDelta - elapsedDelta,
                        detectedAtWallMs = currentWallMs,
                    ),
                )
            }
            return signals
        }

        val drift = wallDelta - elapsedDelta

        if (wallDelta < -config.maxAllowedDriftMs) {
            signals.add(
                TamperSignal(
                    type = SignalType.BACKWARD_WALL_CLOCK_JUMP,
                    severity = Severity.HIGH,
                    wallDeltaMs = wallDelta,
                    elapsedDeltaMs = elapsedDelta,
                    driftMs = drift,
                    detectedAtWallMs = currentWallMs,
                ),
            )
        } else if (drift > config.suspiciousJumpMs) {
            signals.add(
                TamperSignal(
                    type = SignalType.FORWARD_WALL_CLOCK_JUMP,
                    severity = Severity.HIGH,
                    wallDeltaMs = wallDelta,
                    elapsedDeltaMs = elapsedDelta,
                    driftMs = drift,
                    detectedAtWallMs = currentWallMs,
                ),
            )
        } else if (abs(drift) > config.maxAllowedDriftMs) {
            signals.add(
                TamperSignal(
                    type = SignalType.CLOCK_DRIFT_DETECTED,
                    severity = Severity.LOW,
                    wallDeltaMs = wallDelta,
                    elapsedDeltaMs = elapsedDelta,
                    driftMs = drift,
                    detectedAtWallMs = currentWallMs,
                ),
            )
        }

        return signals
    }
}
