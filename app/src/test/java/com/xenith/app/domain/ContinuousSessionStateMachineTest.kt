package com.xenith.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContinuousSessionStateMachineTest {
    private val config = RhythmConfig(
        activeLimitMs = 45 * 60_000L,
        restDurationMs = 23 * 60_000L,
        gracePeriodMs = 90_000L,
    )

    private val baseWallMs = 1_766_000_000_000L
    private val baseElapsedMs = 100_000L

    @Test
    fun switchingDirectlyBetweenDistractingAppsDoesNotResetTimer() {
        val sm = ContinuousSessionStateMachine(config)

        sm.onDistractingAppEntered("com.instagram.android", baseElapsedMs, baseWallMs)
        assertEquals(SessionState.TRACKING_ACTIVE, sm.snapshot.state)

        // Spend 20 minutes in Instagram, switch directly to TikTok.
        val tSwitch = baseElapsedMs + 20 * 60_000L
        sm.onDistractingAppEntered("com.zhiliaoapp.musically", tSwitch, baseWallMs + 20 * 60_000L)

        assertEquals(SessionState.TRACKING_ACTIVE, sm.snapshot.state)
        assertEquals("com.zhiliaoapp.musically", sm.snapshot.activePackage)
        assertEquals(20 * 60_000L, sm.snapshot.currentActiveElapsedMs(tSwitch))

        // Spend 25 more minutes in TikTok -> hits 45 minutes total -> REST_ENFORCED.
        val tRest = tSwitch + 25 * 60_000L
        sm.onTick(tRest, baseWallMs + 45 * 60_000L)

        assertEquals(SessionState.REST_ENFORCED, sm.snapshot.state)
        assertEquals(23 * 60_000L, sm.snapshot.remainingRestMs(tRest))

        val events = sm.drainEvents().map { it.type }
        assertTrue(events.contains(AccountabilityEventType.SESSION_STARTED))
        assertTrue(events.contains(AccountabilityEventType.REST_ENFORCED_STARTED))
        assertFalse(events.contains(AccountabilityEventType.SESSION_RESET))
    }

    @Test
    fun briefExitUnder90sPausesAndResumesTimer() {
        val sm = ContinuousSessionStateMachine(config)

        sm.onDistractingAppEntered("com.instagram.android", baseElapsedMs, baseWallMs)
        val tExit = baseElapsedMs + 30 * 60_000L
        sm.onDistractingAppExited("com.instagram.android", tExit, baseWallMs + 30 * 60_000L)

        assertEquals(SessionState.TRACKING_ACTIVE, sm.snapshot.state)
        assertTrue(sm.snapshot.isPaused)
        assertEquals(30 * 60_000L, sm.snapshot.activeAccumulatedMs)

        // Wait 60 seconds (< 90s grace), then re-enter another distracting app.
        val tReenter = tExit + 60_000L
        sm.onDistractingAppEntered("com.google.android.youtube", tReenter, baseWallMs + 31 * 60_000L)

        assertEquals(SessionState.TRACKING_ACTIVE, sm.snapshot.state)
        assertFalse(sm.snapshot.isPaused)
        assertEquals(30 * 60_000L, sm.snapshot.currentActiveElapsedMs(tReenter))
        assertEquals("com.google.android.youtube", sm.snapshot.activePackage)

        // Remaining active budget should be 15 minutes.
        assertEquals(15 * 60_000L, sm.snapshot.remainingActiveMs(tReenter, config))
        val events = sm.drainEvents().map { it.type }
        assertTrue(events.contains(AccountabilityEventType.SESSION_PAUSED))
        assertTrue(events.contains(AccountabilityEventType.SESSION_RESUMED))
        assertFalse(events.contains(AccountabilityEventType.SESSION_RESET))
    }

    @Test
    fun exitOver90sResetsTimer() {
        val sm = ContinuousSessionStateMachine(config)

        sm.onDistractingAppEntered("com.instagram.android", baseElapsedMs, baseWallMs)
        val tExit = baseElapsedMs + 25 * 60_000L
        sm.onDistractingAppExited("com.instagram.android", tExit, baseWallMs + 25 * 60_000L)

        // Exceed 90s grace by 1 second.
        val tExpired = tExit + 91_000L
        sm.onTick(tExpired, baseWallMs + 25 * 60_000L + 91_000L)

        assertEquals(SessionState.IDLE, sm.snapshot.state)
        assertEquals(0L, sm.snapshot.activeAccumulatedMs)
        assertNull(sm.snapshot.activePackage)

        val events = sm.drainEvents()
        assertTrue(events.any { it.type == AccountabilityEventType.SESSION_RESET })
    }

    @Test
    fun screenOffResetsActiveTrackingImmediately() {
        val sm = ContinuousSessionStateMachine(config)

        sm.onDistractingAppEntered("com.reddit.frontpage", baseElapsedMs, baseWallMs)
        val tOff = baseElapsedMs + 40 * 60_000L
        sm.onScreenOff(tOff, baseWallMs + 40 * 60_000L)

        assertEquals(SessionState.IDLE, sm.snapshot.state)
        assertEquals(0L, sm.snapshot.activeAccumulatedMs)
        assertFalse(sm.snapshot.isScreenOn)

        val resetEvent = sm.drainEvents().last()
        assertEquals(AccountabilityEventType.SESSION_RESET, resetEvent.type)
        assertEquals("screen_off", resetEvent.detail)
    }

    @Test
    fun restEnforcedSurvivesScreenOffAndCompletesAfter23Minutes() {
        val sm = ContinuousSessionStateMachine(config)

        sm.onDistractingAppEntered("com.instagram.android", baseElapsedMs, baseWallMs)
        val tRestStart = baseElapsedMs + 45 * 60_000L
        sm.onTick(tRestStart, baseWallMs + 45 * 60_000L)
        assertEquals(SessionState.REST_ENFORCED, sm.snapshot.state)

        // Screen off during enforced rest must NOT clear rest enforcement.
        sm.onScreenOff(tRestStart + 60_000L, baseWallMs + 46 * 60_000L)
        assertEquals(SessionState.REST_ENFORCED, sm.snapshot.state)

        // Complete rest after 23 minutes.
        val tRestEnd = tRestStart + 23 * 60_000L
        sm.onTick(tRestEnd, baseWallMs + 68 * 60_000L)
        assertEquals(SessionState.IDLE, sm.snapshot.state)

        val events = sm.drainEvents().map { it.type }
        assertTrue(events.contains(AccountabilityEventType.REST_COMPLETED))
    }

    @Test
    fun emergencyOverrideLogsEmergencyOverrideUsedAndExitsRest() {
        val sm = ContinuousSessionStateMachine(config)

        sm.onDistractingAppEntered("com.instagram.android", baseElapsedMs, baseWallMs)
        val tRestStart = baseElapsedMs + 45 * 60_000L
        sm.onTick(tRestStart, baseWallMs + 45 * 60_000L)
        sm.drainEvents()

        val applied = sm.onEmergencyOverride(
            elapsedRealtimeMs = tRestStart + 120_000L,
            wallTimeMs = baseWallMs + 47 * 60_000L,
            reason = "urgent_call",
        )

        assertTrue(applied)
        assertEquals(SessionState.IDLE, sm.snapshot.state)
        val events = sm.drainEvents()
        assertEquals(1, events.size)
        assertEquals(AccountabilityEventType.EMERGENCY_OVERRIDE_USED, events.first().type)
        assertEquals("urgent_call", events.first().detail)
    }

    @Test
    fun emergencyOverrideNoOpsWhileIdle() {
        val sm = ContinuousSessionStateMachine(config)
        val applied = sm.onEmergencyOverride(baseElapsedMs, baseWallMs)
        assertFalse(applied)
        assertTrue(sm.drainEvents().isEmpty())
    }

    @Test
    fun sleepWindowLockOverridesTrackingAndUnlocksCleanly() {
        val sm = ContinuousSessionStateMachine(config)

        sm.onDistractingAppEntered("com.instagram.android", baseElapsedMs, baseWallMs)
        sm.onSleepWindowChanged(true, baseElapsedMs + 60_000L, baseWallMs + 60_000L)
        assertEquals(SessionState.SLEEP_WINDOW_LOCKED, sm.snapshot.state)

        // Entering distracting app stays locked.
        sm.onDistractingAppEntered("com.instagram.android", baseElapsedMs + 120_000L, baseWallMs + 120_000L)
        assertEquals(SessionState.SLEEP_WINDOW_LOCKED, sm.snapshot.state)

        // Exiting sleep window returns to IDLE.
        sm.onSleepWindowChanged(false, baseElapsedMs + 8 * 3_600_000L, baseWallMs + 8 * 3_600_000L)
        assertEquals(SessionState.IDLE, sm.snapshot.state)

        val events = sm.drainEvents().map { it.type }
        assertTrue(events.contains(AccountabilityEventType.SLEEP_LOCK_ENTERED))
        assertTrue(events.contains(AccountabilityEventType.SLEEP_LOCK_EXITED))
    }
}
