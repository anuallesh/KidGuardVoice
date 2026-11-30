package com.kidguard.voice

import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class SessionPhase {
    IDLE,
    RUNNING,
    BLURRING,
    AWAITING_FIRST_APPROVAL,
    AWAITING_EXTENSION_DURATION,
    AWAITING_FULL_APPROVAL,
    BREAK,
    STOPPED
}

enum class SessionEvent {
    TIMER_EXPIRED_BLUR_START,
    PROMPT_FIRST_APPROVAL,
    PROMPT_FULL_APPROVAL,
    BLUR_COMPLETED_LOCKED,
    REPEAT_APPROVAL_PROMPT,
    BREAK_ENDED
}

data class SessionState(
    val phase: SessionPhase = SessionPhase.IDLE,
    val remainingSeconds: Double = 0.0,
    val totalPhaseSeconds: Double = 0.0,
    val blurElapsedSeconds: Double = 0.0,
    val blurTotalSeconds: Double = 60.0,
    val blurPx: Float = 0f,
    val blurPercent: Int = 0,
    val isReversingBlur: Boolean = false,
    val extensionsUsed: Int = 0,
    val maxExtensions: Int = 2,
    val pendingChildRequest: Boolean = false,
    val sessionCompleted: Boolean = false,
    val requiresPinToRestart: Boolean = false,
    val unansweredElapsedSeconds: Double = 0.0,
    val pinFailures: Int = 0,
    val pinLockedUntilMs: Long = 0L
)

data class PinAttemptOutcome(
    val allowed: Boolean,
    val lockedRemainingSeconds: Int,
    val attemptsLeft: Int
)

object SessionController {
    const val MAX_BLUR_PX = 20f
    const val BLUR_DURATION_REAL_SECONDS = 60.0
    const val MIN_TIMER_MINUTES = 10
    const val MAX_TIMER_MINUTES = 90

    interface Listener {
        fun onSessionUpdated(state: SessionState, events: List<SessionEvent>)
    }

    private val listeners = CopyOnWriteArraySet<Listener>()
    @Volatile
    var state: SessionState = SessionState()
        private set

    fun addListener(listener: Listener) {
        listeners.add(listener)
        listener.onSessionUpdated(state, emptyList())
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun notifyListeners(events: List<SessionEvent>) {
        val snapshot = state
        for (l in listeners) {
            l.onSessionUpdated(snapshot, events)
        }
    }

    fun isTimerMinutesValid(minutes: Int): Boolean = minutes in MIN_TIMER_MINUTES..MAX_TIMER_MINUTES

    fun canExtend(): Boolean = state.extensionsUsed < state.maxExtensions

    fun startSession(timerMinutes: Int, maxExtensions: Int = 2) {
        val secs = timerMinutes * 60.0
        state = state.copy(
            phase = SessionPhase.RUNNING,
            remainingSeconds = secs,
            totalPhaseSeconds = secs,
            blurElapsedSeconds = 0.0,
            blurTotalSeconds = BLUR_DURATION_REAL_SECONDS,
            blurPx = 0f,
            blurPercent = 0,
            isReversingBlur = false,
            extensionsUsed = 0,
            maxExtensions = maxExtensions,
            pendingChildRequest = false,
            sessionCompleted = false,
            requiresPinToRestart = false,
            unansweredElapsedSeconds = 0.0
        )
        notifyListeners(emptyList())
    }

    fun startExtension(extensionMinutes: Int) {
        val secs = extensionMinutes * 60.0
        val currentBlur = state.blurPx
        state = state.copy(
            phase = SessionPhase.RUNNING,
            remainingSeconds = secs,
            totalPhaseSeconds = secs,
            blurElapsedSeconds = 0.0,
            blurPx = currentBlur,
            blurPercent = ((currentBlur / MAX_BLUR_PX) * 100f).roundToInt().coerceIn(0, 100),
            isReversingBlur = currentBlur > 0.2f,
            extensionsUsed = state.extensionsUsed + 1,
            pendingChildRequest = false,
            unansweredElapsedSeconds = 0.0
        )
        notifyListeners(emptyList())
    }

    fun startBreak(breakMinutes: Int) {
        val secs = breakMinutes * 60.0
        state = state.copy(
            phase = SessionPhase.BREAK,
            remainingSeconds = secs,
            totalPhaseSeconds = secs,
            blurElapsedSeconds = state.blurTotalSeconds,
            blurPx = MAX_BLUR_PX,
            blurPercent = 100,
            isReversingBlur = false,
            pendingChildRequest = false,
            unansweredElapsedSeconds = 0.0
        )
        notifyListeners(emptyList())
    }

    fun stopSession() {
        state = state.copy(
            phase = SessionPhase.STOPPED,
            remainingSeconds = 0.0,
            blurElapsedSeconds = 0.0,
            blurPx = 0f,
            blurPercent = 0,
            isReversingBlur = false,
            pendingChildRequest = false,
            sessionCompleted = true,
            requiresPinToRestart = true,
            unansweredElapsedSeconds = 0.0
        )
        notifyListeners(emptyList())
    }

    fun clearRestartPinRequirement() {
        state = state.copy(requiresPinToRestart = false)
        notifyListeners(emptyList())
    }

    fun setAwaitingDuration() {
        state = state.copy(
            phase = SessionPhase.AWAITING_EXTENSION_DURATION,
            unansweredElapsedSeconds = 0.0
        )
        notifyListeners(emptyList())
    }

    fun setPendingChildRequest(pending: Boolean) {
        state = state.copy(pendingChildRequest = pending)
        notifyListeners(emptyList())
    }

    fun resetToIdle() {
        state = SessionState(maxExtensions = state.maxExtensions)
        notifyListeners(emptyList())
    }

    fun tick(deltaRealSeconds: Double, demoSpeed: Int): List<SessionEvent> {
        val events = mutableListOf<SessionEvent>()
        val simDelta = deltaRealSeconds * demoSpeed
        var next = state

        when (next.phase) {
            SessionPhase.RUNNING -> {
                val rem = maxOf(0.0, next.remainingSeconds - simDelta)
                var blurPx = next.blurPx
                var reversing = next.isReversingBlur

                if (reversing) {
                    // Smoothly reverse blur back to 0 over ~1.5 seconds wall time
                    blurPx = maxOf(0f, blurPx - (deltaRealSeconds.toFloat() / 1.5f) * MAX_BLUR_PX)
                    if (blurPx <= 0.1f) {
                        blurPx = 0f
                        reversing = false
                    }
                } else {
                    // Subtle warning blur in last 15s of countdown (up to 15%)
                    val softFraction = if (rem in 0.01..15.0) ((15.0 - rem) / 15.0) * 0.15 else 0.0
                    blurPx = (softFraction * MAX_BLUR_PX).toFloat()
                }

                val blurPct = ((blurPx / MAX_BLUR_PX) * 100f).roundToInt().coerceIn(0, 100)
                next = next.copy(
                    remainingSeconds = rem,
                    blurPx = blurPx,
                    blurPercent = blurPct,
                    isReversingBlur = reversing
                )
                if (rem <= 0.0) {
                    next = next.copy(
                        phase = SessionPhase.BLURRING,
                        blurElapsedSeconds = 0.0,
                        isReversingBlur = false,
                        unansweredElapsedSeconds = 0.0
                    )
                    events.add(SessionEvent.TIMER_EXPIRED_BLUR_START)
                    events.add(
                        if (next.extensionsUsed == 0) SessionEvent.PROMPT_FIRST_APPROVAL
                        else SessionEvent.PROMPT_FULL_APPROVAL
                    )
                }
            }

            SessionPhase.BLURRING -> {
                // Smooth gradual blur: 60s at 1x, 6s at 10x, 4s at 60x
                val wallSecondsForBlur = if (demoSpeed >= 60) 4.0 else BLUR_DURATION_REAL_SECONDS / demoSpeed
                val blurStep = (deltaRealSeconds / wallSecondsForBlur) * BLUR_DURATION_REAL_SECONDS
                val elapsed = minOf(BLUR_DURATION_REAL_SECONDS, next.blurElapsedSeconds + blurStep)
                val progress = elapsed / BLUR_DURATION_REAL_SECONDS
                val effectiveFraction = (0.15 + progress * 0.85).coerceIn(0.0, 1.0)
                val blurPx = (effectiveFraction * MAX_BLUR_PX).toFloat()
                val blurPct = (effectiveFraction * 100.0).roundToInt()

                next = next.copy(
                    blurElapsedSeconds = elapsed,
                    blurPx = blurPx,
                    blurPercent = blurPct
                )

                if (elapsed >= BLUR_DURATION_REAL_SECONDS) {
                    next = next.copy(
                        blurPx = MAX_BLUR_PX,
                        blurPercent = 100,
                        phase = if (next.extensionsUsed == 0) SessionPhase.AWAITING_FIRST_APPROVAL
                        else SessionPhase.AWAITING_FULL_APPROVAL,
                        unansweredElapsedSeconds = 0.0
                    )
                    events.add(SessionEvent.BLUR_COMPLETED_LOCKED)
                }
            }

            SessionPhase.AWAITING_FIRST_APPROVAL,
            SessionPhase.AWAITING_FULL_APPROVAL,
            SessionPhase.AWAITING_EXTENSION_DURATION -> {
                val unanswered = next.unansweredElapsedSeconds + deltaRealSeconds
                val repeatInterval = when {
                    demoSpeed >= 60 -> 15.0
                    demoSpeed >= 10 -> 25.0
                    else -> 60.0
                }
                if (unanswered >= repeatInterval) {
                    next = next.copy(unansweredElapsedSeconds = 0.0)
                    events.add(SessionEvent.REPEAT_APPROVAL_PROMPT)
                } else {
                    next = next.copy(unansweredElapsedSeconds = unanswered)
                }
            }

            SessionPhase.BREAK -> {
                val rem = maxOf(0.0, next.remainingSeconds - simDelta)
                next = next.copy(
                    blurPx = MAX_BLUR_PX,
                    blurPercent = 100,
                    remainingSeconds = rem
                )
                if (rem <= 0.0) {
                    next = next.copy(
                        phase = SessionPhase.IDLE,
                        blurPx = MAX_BLUR_PX,
                        blurPercent = 100,
                        isReversingBlur = true,
                        blurElapsedSeconds = 0.0,
                        sessionCompleted = true
                    )
                    events.add(SessionEvent.BREAK_ENDED)
                }
            }

            SessionPhase.IDLE,
            SessionPhase.STOPPED -> {
                if (next.isReversingBlur && next.blurPx > 0f) {
                    var blurPx = maxOf(0f, next.blurPx - (deltaRealSeconds.toFloat() / 2.0f) * MAX_BLUR_PX)
                    var reversing = true
                    if (blurPx <= 0.1f) {
                        blurPx = 0f
                        reversing = false
                    }
                    val blurPct = ((blurPx / MAX_BLUR_PX) * 100f).roundToInt().coerceIn(0, 100)
                    next = next.copy(
                        blurPx = blurPx,
                        blurPercent = blurPct,
                        isReversingBlur = reversing
                    )
                }
            }
        }

        state = next
        notifyListeners(events)
        return events
    }

    fun fastForwardMinutes(minutes: Int = 10): List<SessionEvent> {
        if (state.phase != SessionPhase.RUNNING && state.phase != SessionPhase.BREAK) {
            return emptyList()
        }
        val jumpSecs = minutes * 60.0
        val newRem = maxOf(0.0, state.remainingSeconds - jumpSecs)
        state = state.copy(remainingSeconds = newRem)
        return if (newRem <= 0.0) {
            tick(0.1, 1)
        } else {
            notifyListeners(emptyList())
            emptyList()
        }
    }

    fun recordPinResult(isCorrect: Boolean, nowMs: Long = System.currentTimeMillis()): PinAttemptOutcome {
        if (nowMs < state.pinLockedUntilMs) {
            return PinAttemptOutcome(
                allowed = false,
                lockedRemainingSeconds = ceil((state.pinLockedUntilMs - nowMs) / 1000.0).toInt(),
                attemptsLeft = 0
            )
        }
        if (isCorrect) {
            state = state.copy(pinFailures = 0, pinLockedUntilMs = 0L)
            return PinAttemptOutcome(allowed = true, lockedRemainingSeconds = 0, attemptsLeft = 3)
        }
        val failures = state.pinFailures + 1
        return if (failures >= 3) {
            state = state.copy(pinFailures = 0, pinLockedUntilMs = nowMs + 30_000L)
            PinAttemptOutcome(allowed = false, lockedRemainingSeconds = 30, attemptsLeft = 0)
        } else {
            state = state.copy(pinFailures = failures)
            PinAttemptOutcome(allowed = false, lockedRemainingSeconds = 0, attemptsLeft = 3 - failures)
        }
    }
}
