package com.xenith.app.domain

/**
 * Pure Kotlin state machine implementing the 45/23 Rhythm continuous session tracking rules:
 * - Switching directly between two distracting apps does NOT reset the timer.
 * - Brief exits strictly shorter than [RhythmConfig.gracePeriodMs] (90s) pause the timer.
 * - Exits >= [RhythmConfig.gracePeriodMs] (or strictly > 90s — wait: let's follow exact rule below)
 *   Wait: requirement states: "Brief exits < 90s pause the timer; > 90s or screen-off resets it."
 *   At exactly 90s we treat it as within the grace boundary (paused) and > 90s resets it.
 * - Screen-off immediately resets an active tracking session (rest/sleep remain enforced).
 * - Uses monotonic elapsed time for duration math, anchored to wall-clock timestamps for
 *   persistence and audit logging.
 * - Emergency override logs [AccountabilityEventType.EMERGENCY_OVERRIDE_USED] and ends rest.
 */
class ContinuousSessionStateMachine(
    initialConfig: RhythmConfig = RhythmConfig(),
    initialSnapshot: SessionSnapshot = SessionSnapshot(),
) {
    var config: RhythmConfig = initialConfig
        private set

    var snapshot: SessionSnapshot = initialSnapshot
        private set

    private val pendingEvents = mutableListOf<DomainEvent>()

    /**
     * Updates the active [RhythmConfig] immediately for a live state machine.
     * - While [SessionState.TRACKING_ACTIVE], enters rest immediately if accumulated time
     *   already meets the new active limit.
     * - While [SessionState.REST_ENFORCED], re-anchors the remaining rest end timestamp using
     *   the new rest duration (completing immediately if already elapsed).
     */
    fun updateConfig(
        newConfig: RhythmConfig,
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        if (config == newConfig) return snapshot
        config = newConfig

        when (snapshot.state) {
            SessionState.TRACKING_ACTIVE -> {
                val accumulated = snapshot.currentActiveElapsedMs(elapsedRealtimeMs)
                if (accumulated >= config.activeLimitMs) {
                    enterRestEnforced(elapsedRealtimeMs, wallTimeMs, snapshot.activePackage)
                } else {
                    snapshot = snapshot.copy(
                        lastElapsedRealtimeMs = elapsedRealtimeMs,
                        lastWallTimeMs = wallTimeMs,
                    )
                }
            }

            SessionState.REST_ENFORCED -> {
                val restStartElapsed = snapshot.restStartElapsedMs ?: elapsedRealtimeMs
                val restStartWall = snapshot.restStartWallMs ?: wallTimeMs
                val newEndElapsed = restStartElapsed + config.restDurationMs
                val newEndWall = restStartWall + config.restDurationMs
                snapshot = snapshot.copy(
                    restEndsAtElapsedMs = newEndElapsed,
                    restEndsAtWallMs = newEndWall,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
                onTick(elapsedRealtimeMs, wallTimeMs)
            }

            SessionState.IDLE,
            SessionState.SLEEP_WINDOW_LOCKED -> {
                snapshot = snapshot.copy(
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
            }
        }
        return snapshot
    }

    /**
     * Explicitly transitions the state machine into [SessionState.REST_ENFORCED] immediately
     * (used by Debug Controls to test the real end-to-end rest enforcement flow).
     */
    fun triggerRestNow(
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
        packageName: String? = snapshot.activePackage,
    ): SessionSnapshot {
        enterRestEnforced(elapsedRealtimeMs, wallTimeMs, packageName)
        val lastIndex = pendingEvents.lastIndex
        if (lastIndex >= 0) {
            pendingEvents[lastIndex] = pendingEvents[lastIndex].copy(
                detail = "debug_test:manual_rest_trigger",
            )
        }
        return snapshot
    }

    /**
     * Drains all domain events generated since the previous call.
     */
    fun drainEvents(): List<DomainEvent> {
        if (pendingEvents.isEmpty()) return emptyList()
        val copy = pendingEvents.toList()
        pendingEvents.clear()
        return copy
    }

    /**
     * Called when a tracked (distracting) app comes to the foreground.
     * Direct transitions from one distracting app to another keep the accumulated timer intact.
     */
    fun onDistractingAppEntered(
        packageName: String,
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        // First advance any elapsed grace/active/rest timers to the current timestamp.
        onTick(elapsedRealtimeMs, wallTimeMs)

        when (snapshot.state) {
            SessionState.SLEEP_WINDOW_LOCKED -> {
                snapshot = snapshot.copy(
                    activePackage = packageName,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
            }

            SessionState.REST_ENFORCED -> {
                snapshot = snapshot.copy(
                    activePackage = packageName,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
            }

            SessionState.IDLE -> {
                snapshot = snapshot.copy(
                    state = SessionState.TRACKING_ACTIVE,
                    activePackage = packageName,
                    activeAccumulatedMs = 0L,
                    activeSegmentStartElapsedMs = elapsedRealtimeMs,
                    activeSegmentStartWallMs = wallTimeMs,
                    pauseStartElapsedMs = null,
                    pauseStartWallMs = null,
                    isPaused = false,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
                emit(AccountabilityEventType.SESSION_STARTED, wallTimeMs, elapsedRealtimeMs, packageName)
            }

            SessionState.TRACKING_ACTIVE -> {
                if (snapshot.isPaused) {
                    val pauseStart = snapshot.pauseStartElapsedMs
                    val pausedDuration = if (pauseStart != null) {
                        (elapsedRealtimeMs - pauseStart).coerceAtLeast(0L)
                    } else {
                        0L
                    }

                    if (pausedDuration > config.gracePeriodMs) {
                        // Grace expired: start a fresh session.
                        emit(
                            AccountabilityEventType.SESSION_RESET,
                            wallTimeMs,
                            elapsedRealtimeMs,
                            snapshot.activePackage,
                            detail = "grace_expired_ms=$pausedDuration",
                        )
                        snapshot = snapshot.copy(
                            state = SessionState.TRACKING_ACTIVE,
                            activePackage = packageName,
                            activeAccumulatedMs = 0L,
                            activeSegmentStartElapsedMs = elapsedRealtimeMs,
                            activeSegmentStartWallMs = wallTimeMs,
                            pauseStartElapsedMs = null,
                            pauseStartWallMs = null,
                            isPaused = false,
                            lastElapsedRealtimeMs = elapsedRealtimeMs,
                            lastWallTimeMs = wallTimeMs,
                        )
                        emit(AccountabilityEventType.SESSION_STARTED, wallTimeMs, elapsedRealtimeMs, packageName)
                    } else {
                        // Resume within grace period without losing accumulated progress.
                        snapshot = snapshot.copy(
                            activePackage = packageName,
                            activeSegmentStartElapsedMs = elapsedRealtimeMs,
                            activeSegmentStartWallMs = wallTimeMs,
                            pauseStartElapsedMs = null,
                            pauseStartWallMs = null,
                            isPaused = false,
                            lastElapsedRealtimeMs = elapsedRealtimeMs,
                            lastWallTimeMs = wallTimeMs,
                        )
                        emit(
                            AccountabilityEventType.SESSION_RESUMED,
                            wallTimeMs,
                            elapsedRealtimeMs,
                            packageName,
                            detail = "paused_ms=$pausedDuration",
                        )
                    }
                } else {
                    // Switching directly between two distracting apps: DO NOT reset timer.
                    val accumulated = snapshot.currentActiveElapsedMs(elapsedRealtimeMs)
                    snapshot = snapshot.copy(
                        activePackage = packageName,
                        activeAccumulatedMs = accumulated,
                        activeSegmentStartElapsedMs = elapsedRealtimeMs,
                        activeSegmentStartWallMs = wallTimeMs,
                        lastElapsedRealtimeMs = elapsedRealtimeMs,
                        lastWallTimeMs = wallTimeMs,
                    )
                    if (accumulated >= config.activeLimitMs) {
                        enterRestEnforced(elapsedRealtimeMs, wallTimeMs, packageName)
                    }
                }
            }
        }
        return snapshot
    }

    /**
     * Called when the user leaves all distracting apps (e.g., to home screen or a productive app).
     * Pauses the timer; if they stay away longer than [RhythmConfig.gracePeriodMs], [onTick] or the
     * next entry resets it.
     */
    fun onDistractingAppExited(
        packageName: String?,
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        onTick(elapsedRealtimeMs, wallTimeMs)

        if (snapshot.state == SessionState.TRACKING_ACTIVE && !snapshot.isPaused) {
            // Only pause if the exited package matches the active one (or is unspecified).
            if (packageName == null || snapshot.activePackage == null || snapshot.activePackage == packageName) {
                val accumulated = snapshot.currentActiveElapsedMs(elapsedRealtimeMs)
                snapshot = snapshot.copy(
                    activeAccumulatedMs = accumulated,
                    activeSegmentStartElapsedMs = null,
                    activeSegmentStartWallMs = null,
                    pauseStartElapsedMs = elapsedRealtimeMs,
                    pauseStartWallMs = wallTimeMs,
                    isPaused = true,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
                emit(AccountabilityEventType.SESSION_PAUSED, wallTimeMs, elapsedRealtimeMs, packageName)
            }
        } else {
            snapshot = snapshot.copy(
                lastElapsedRealtimeMs = elapsedRealtimeMs,
                lastWallTimeMs = wallTimeMs,
            )
        }
        return snapshot
    }

    /**
     * Called when the device screen turns off.
     * Immediately resets any active tracking session; enforced rest and sleep locks stay active.
     */
    fun onScreenOff(
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        onTick(elapsedRealtimeMs, wallTimeMs)

        when (snapshot.state) {
            SessionState.TRACKING_ACTIVE -> {
                val previousPkg = snapshot.activePackage
                snapshot = snapshot.copy(
                    state = SessionState.IDLE,
                    activePackage = null,
                    activeAccumulatedMs = 0L,
                    activeSegmentStartElapsedMs = null,
                    activeSegmentStartWallMs = null,
                    pauseStartElapsedMs = null,
                    pauseStartWallMs = null,
                    isPaused = false,
                    isScreenOn = false,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
                emit(
                    AccountabilityEventType.SESSION_RESET,
                    wallTimeMs,
                    elapsedRealtimeMs,
                    previousPkg,
                    detail = "screen_off",
                )
            }

            else -> {
                snapshot = snapshot.copy(
                    isScreenOn = false,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
            }
        }
        return snapshot
    }

    /**
     * Called when the device screen turns back on.
     */
    fun onScreenOn(
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        snapshot = snapshot.copy(
            isScreenOn = true,
            lastElapsedRealtimeMs = elapsedRealtimeMs,
            lastWallTimeMs = wallTimeMs,
        )
        return onTick(elapsedRealtimeMs, wallTimeMs)
    }

    /**
     * Advances time-based transitions using monotonic elapsed time deltas.
     */
    fun onTick(
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        when (snapshot.state) {
            SessionState.IDLE,
            SessionState.SLEEP_WINDOW_LOCKED -> {
                snapshot = snapshot.copy(
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
            }

            SessionState.TRACKING_ACTIVE -> {
                if (snapshot.isPaused) {
                    val pauseStart = snapshot.pauseStartElapsedMs
                    val pausedDuration = if (pauseStart != null) {
                        (elapsedRealtimeMs - pauseStart).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    if (pausedDuration > config.gracePeriodMs) {
                        val previousPkg = snapshot.activePackage
                        snapshot = snapshot.copy(
                            state = SessionState.IDLE,
                            activePackage = null,
                            activeAccumulatedMs = 0L,
                            activeSegmentStartElapsedMs = null,
                            activeSegmentStartWallMs = null,
                            pauseStartElapsedMs = null,
                            pauseStartWallMs = null,
                            isPaused = false,
                            lastElapsedRealtimeMs = elapsedRealtimeMs,
                            lastWallTimeMs = wallTimeMs,
                        )
                        emit(
                            AccountabilityEventType.SESSION_RESET,
                            wallTimeMs,
                            elapsedRealtimeMs,
                            previousPkg,
                            detail = "grace_expired_ms=$pausedDuration",
                        )
                    } else {
                        snapshot = snapshot.copy(
                            lastElapsedRealtimeMs = elapsedRealtimeMs,
                            lastWallTimeMs = wallTimeMs,
                        )
                    }
                } else {
                    val accumulated = snapshot.currentActiveElapsedMs(elapsedRealtimeMs)
                    if (accumulated >= config.activeLimitMs) {
                        enterRestEnforced(elapsedRealtimeMs, wallTimeMs, snapshot.activePackage)
                    } else {
                        snapshot = snapshot.copy(
                            lastElapsedRealtimeMs = elapsedRealtimeMs,
                            lastWallTimeMs = wallTimeMs,
                        )
                    }
                }
            }

            SessionState.REST_ENFORCED -> {
                val endElapsed = snapshot.restEndsAtElapsedMs
                if (endElapsed != null && elapsedRealtimeMs >= endElapsed) {
                    val previousPkg = snapshot.activePackage
                    snapshot = snapshot.copy(
                        state = SessionState.IDLE,
                        activePackage = null,
                        activeAccumulatedMs = 0L,
                        activeSegmentStartElapsedMs = null,
                        activeSegmentStartWallMs = null,
                        pauseStartElapsedMs = null,
                        pauseStartWallMs = null,
                        restStartElapsedMs = null,
                        restStartWallMs = null,
                        restEndsAtElapsedMs = null,
                        restEndsAtWallMs = null,
                        isPaused = false,
                        lastElapsedRealtimeMs = elapsedRealtimeMs,
                        lastWallTimeMs = wallTimeMs,
                    )
                    emit(
                        AccountabilityEventType.REST_COMPLETED,
                        wallTimeMs,
                        elapsedRealtimeMs,
                        previousPkg,
                    )
                } else {
                    snapshot = snapshot.copy(
                        lastElapsedRealtimeMs = elapsedRealtimeMs,
                        lastWallTimeMs = wallTimeMs,
                    )
                }
            }
        }
        return snapshot
    }

    /**
     * Activates the sleep window lock, suspending any active tracking timer.
     */
    fun onSleepWindowChanged(
        inSleepWindow: Boolean,
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        if (inSleepWindow && snapshot.state != SessionState.SLEEP_WINDOW_LOCKED) {
            val previousPkg = snapshot.activePackage
            snapshot = snapshot.copy(
                state = SessionState.SLEEP_WINDOW_LOCKED,
                activeAccumulatedMs = 0L,
                activeSegmentStartElapsedMs = null,
                activeSegmentStartWallMs = null,
                pauseStartElapsedMs = null,
                pauseStartWallMs = null,
                restStartElapsedMs = null,
                restStartWallMs = null,
                restEndsAtElapsedMs = null,
                restEndsAtWallMs = null,
                isPaused = false,
                lastElapsedRealtimeMs = elapsedRealtimeMs,
                lastWallTimeMs = wallTimeMs,
            )
            emit(
                AccountabilityEventType.SLEEP_LOCK_ENTERED,
                wallTimeMs,
                elapsedRealtimeMs,
                previousPkg,
            )
        } else if (!inSleepWindow && snapshot.state == SessionState.SLEEP_WINDOW_LOCKED) {
            snapshot = snapshot.copy(
                state = SessionState.IDLE,
                activePackage = null,
                activeAccumulatedMs = 0L,
                activeSegmentStartElapsedMs = null,
                activeSegmentStartWallMs = null,
                pauseStartElapsedMs = null,
                pauseStartWallMs = null,
                isPaused = false,
                lastElapsedRealtimeMs = elapsedRealtimeMs,
                lastWallTimeMs = wallTimeMs,
            )
            emit(
                AccountabilityEventType.SLEEP_LOCK_EXITED,
                wallTimeMs,
                elapsedRealtimeMs,
            )
        }
        return snapshot
    }

    /**
     * Completes a friction-gated emergency override. Always logs
     * [AccountabilityEventType.EMERGENCY_OVERRIDE_USED] when invoked during
     * [SessionState.REST_ENFORCED] or [SessionState.SLEEP_WINDOW_LOCKED].
     */
    fun onEmergencyOverride(
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
        reason: String? = null,
    ): Boolean {
        val currentState = snapshot.state
        if (currentState != SessionState.REST_ENFORCED && currentState != SessionState.SLEEP_WINDOW_LOCKED) {
            return false
        }

        val previousPkg = snapshot.activePackage
        snapshot = snapshot.copy(
            state = SessionState.IDLE,
            activePackage = null,
            activeAccumulatedMs = 0L,
            activeSegmentStartElapsedMs = null,
            activeSegmentStartWallMs = null,
            pauseStartElapsedMs = null,
            pauseStartWallMs = null,
            restStartElapsedMs = null,
            restStartWallMs = null,
            restEndsAtElapsedMs = null,
            restEndsAtWallMs = null,
            isPaused = false,
            lastElapsedRealtimeMs = elapsedRealtimeMs,
            lastWallTimeMs = wallTimeMs,
        )
        emit(
            type = AccountabilityEventType.EMERGENCY_OVERRIDE_USED,
            wallTimeMs = wallTimeMs,
            elapsedRealtimeMs = elapsedRealtimeMs,
            packageName = previousPkg,
            detail = reason ?: "from_${currentState.name}",
        )
        return true
    }

    /**
     * Resets active session state after a device reboot, preserving wall-clock rest/sleep
     * anchoring by converting remaining duration onto the new monotonic timeline starting at
     * [elapsedRealtimeMs].
     */
    fun onDeviceRebooted(
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
    ): SessionSnapshot {
        val currentState = snapshot.state
        emit(
            AccountabilityEventType.DEVICE_REBOOTED,
            wallTimeMs,
            elapsedRealtimeMs,
            detail = "previous_state=${currentState.name}",
        )

        snapshot = when (currentState) {
            SessionState.REST_ENFORCED -> {
                val endWall = snapshot.restEndsAtWallMs
                val remainingMs = if (endWall != null) (endWall - wallTimeMs).coerceAtLeast(0L) else 0L
                if (remainingMs > 0L) {
                    snapshot.copy(
                        restStartElapsedMs = elapsedRealtimeMs,
                        restEndsAtElapsedMs = elapsedRealtimeMs + remainingMs,
                        activeSegmentStartElapsedMs = null,
                        pauseStartElapsedMs = null,
                        lastElapsedRealtimeMs = elapsedRealtimeMs,
                        lastWallTimeMs = wallTimeMs,
                    )
                } else {
                    emit(AccountabilityEventType.REST_COMPLETED, wallTimeMs, elapsedRealtimeMs, snapshot.activePackage)
                    SessionSnapshot(
                        state = SessionState.IDLE,
                        lastElapsedRealtimeMs = elapsedRealtimeMs,
                        lastWallTimeMs = wallTimeMs,
                    )
                }
            }

            SessionState.SLEEP_WINDOW_LOCKED -> {
                snapshot.copy(
                    activeSegmentStartElapsedMs = null,
                    pauseStartElapsedMs = null,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
            }

            SessionState.TRACKING_ACTIVE,
            SessionState.IDLE -> {
                if (currentState == SessionState.TRACKING_ACTIVE) {
                    emit(
                        AccountabilityEventType.SESSION_RESET,
                        wallTimeMs,
                        elapsedRealtimeMs,
                        snapshot.activePackage,
                        detail = "device_reboot",
                    )
                }
                SessionSnapshot(
                    state = SessionState.IDLE,
                    lastElapsedRealtimeMs = elapsedRealtimeMs,
                    lastWallTimeMs = wallTimeMs,
                )
            }
        }
        return snapshot
    }

    private fun enterRestEnforced(
        elapsedRealtimeMs: Long,
        wallTimeMs: Long,
        packageName: String?,
    ) {
        snapshot = snapshot.copy(
            state = SessionState.REST_ENFORCED,
            activePackage = packageName,
            activeAccumulatedMs = config.activeLimitMs,
            activeSegmentStartElapsedMs = null,
            activeSegmentStartWallMs = null,
            pauseStartElapsedMs = null,
            pauseStartWallMs = null,
            restStartElapsedMs = elapsedRealtimeMs,
            restStartWallMs = wallTimeMs,
            restEndsAtElapsedMs = elapsedRealtimeMs + config.restDurationMs,
            restEndsAtWallMs = wallTimeMs + config.restDurationMs,
            isPaused = false,
            lastElapsedRealtimeMs = elapsedRealtimeMs,
            lastWallTimeMs = wallTimeMs,
        )
        emit(
            AccountabilityEventType.REST_ENFORCED_STARTED,
            wallTimeMs,
            elapsedRealtimeMs,
            packageName,
            detail = "rest_duration_ms=${config.restDurationMs}",
        )
    }

    private fun emit(
        type: AccountabilityEventType,
        wallTimeMs: Long,
        elapsedRealtimeMs: Long,
        packageName: String? = null,
        detail: String? = null,
    ) {
        pendingEvents.add(
            DomainEvent(
                type = type,
                wallTimeMs = wallTimeMs,
                elapsedRealtimeMs = elapsedRealtimeMs,
                packageName = packageName,
                detail = detail,
            ),
        )
    }
}
