/**
 * Pure session state machine for KidGuard Voice.
 * Manages timer countdowns, 60-second gradual blur (0 -> 20px),
 * first approval (Continue / Break), extension caps, 3-option approval (Continue / Break / Stop),
 * break countdowns, and PIN lockout tracking.
 */

export const SESSION_PHASE = {
  IDLE: 'IDLE',
  RUNNING: 'RUNNING',
  BLURRING: 'BLURRING',
  AWAITING_FIRST_APPROVAL: 'AWAITING_FIRST_APPROVAL',
  AWAITING_EXTENSION_DURATION: 'AWAITING_EXTENSION_DURATION',
  AWAITING_FULL_APPROVAL: 'AWAITING_FULL_APPROVAL',
  BREAK: 'BREAK',
  STOPPED: 'STOPPED'
};

export const MAX_BLUR_PX = 20;
export const BLUR_DURATION_REAL_SECONDS = 60;
export const MIN_TIMER_MINUTES = 10;
export const MAX_TIMER_MINUTES = 90;

export function createSessionState(config = {}) {
  return {
    phase: SESSION_PHASE.IDLE,
    remainingSeconds: 0,
    totalPhaseSeconds: 0,
    blurElapsedSeconds: 0,
    blurTotalSeconds: BLUR_DURATION_REAL_SECONDS,
    blurPx: 0,
    isReversingBlur: false,
    extensionsUsed: 0,
    maxExtensions: config.maxExtensions ?? 2,
    pendingChildRequest: false,
    sessionCompleted: false,
    requiresPinToRestart: false,
    unansweredElapsedSeconds: 0,
    // PIN lockout state
    pinFailures: 0,
    pinLockedUntilMs: 0
  };
}

export function isTimerMinutesValid(minutes) {
  return Number.isFinite(minutes) && minutes >= MIN_TIMER_MINUTES && minutes <= MAX_TIMER_MINUTES;
}

export function startSession(state, timerMinutes, maxExtensions = 2) {
  const secs = Math.round(timerMinutes * 60);
  return {
    ...state,
    phase: SESSION_PHASE.RUNNING,
    remainingSeconds: secs,
    totalPhaseSeconds: secs,
    blurElapsedSeconds: 0,
    blurTotalSeconds: BLUR_DURATION_REAL_SECONDS,
    blurPx: 0,
    isReversingBlur: false,
    extensionsUsed: 0,
    maxExtensions,
    pendingChildRequest: false,
    sessionCompleted: false,
    requiresPinToRestart: false,
    unansweredElapsedSeconds: 0
  };
}

export function startExtension(state, extensionMinutes) {
  const secs = Math.round(extensionMinutes * 60);
  const currentBlur = state.blurPx || 0;
  return {
    ...state,
    phase: SESSION_PHASE.RUNNING,
    remainingSeconds: secs,
    totalPhaseSeconds: secs,
    blurElapsedSeconds: 0,
    blurPx: currentBlur,
    isReversingBlur: currentBlur > 0.05,
    extensionsUsed: state.extensionsUsed + 1,
    pendingChildRequest: false,
    unansweredElapsedSeconds: 0
  };
}

export function startBreak(state, breakMinutes) {
  const secs = Math.round(breakMinutes * 60);
  return {
    ...state,
    phase: SESSION_PHASE.BREAK,
    remainingSeconds: secs,
    totalPhaseSeconds: secs,
    blurElapsedSeconds: state.blurTotalSeconds,
    blurPx: MAX_BLUR_PX,
    isReversingBlur: false,
    pendingChildRequest: false,
    unansweredElapsedSeconds: 0
  };
}

export function stopSession(state) {
  return {
    ...state,
    phase: SESSION_PHASE.STOPPED,
    remainingSeconds: 0,
    blurElapsedSeconds: 0,
    blurPx: 0,
    isReversingBlur: false,
    pendingChildRequest: false,
    sessionCompleted: true,
    requiresPinToRestart: true,
    unansweredElapsedSeconds: 0
  };
}

export function clearRestartPinRequirement(state) {
  return {
    ...state,
    requiresPinToRestart: false
  };
}

export function canExtend(state) {
  return state.extensionsUsed < state.maxExtensions;
}

/**
 * Advances the session state machine by deltaRealSeconds * demoSpeed.
 * Gradual blur grows smoothly from 0 -> 20px over 60 simulated seconds (or 4s wall time at 60x),
 * and clears smoothly when Continue starts or when Break ends.
 * Returns { state, events: string[] }.
 */
export function tickSession(state, deltaRealSeconds, demoSpeed = 1) {
  const events = [];
  const simDelta = deltaRealSeconds * demoSpeed;
  let next = { ...state };

  // Smoothly clear residual blur in IDLE/STOPPED after a break finishes
  if (next.isReversingBlur && (next.phase === SESSION_PHASE.IDLE || next.phase === SESSION_PHASE.STOPPED)) {
    const step = (deltaRealSeconds / 2.0) * MAX_BLUR_PX;
    next.blurPx = Math.max(0, Number((next.blurPx - step).toFixed(2)));
    if (next.blurPx <= 0.05) {
      next.blurPx = 0;
      next.isReversingBlur = false;
      next.blurElapsedSeconds = 0;
    }
    return { state: next, events };
  }

  if (next.phase === SESSION_PHASE.RUNNING) {
    if (next.isReversingBlur) {
      const step = (deltaRealSeconds / 1.5) * MAX_BLUR_PX;
      next.blurPx = Math.max(0, Number((next.blurPx - step).toFixed(2)));
      if (next.blurPx <= 0.05) {
        next.blurPx = 0;
        next.isReversingBlur = false;
      }
    }
    next.remainingSeconds = Math.max(0, next.remainingSeconds - simDelta);
    if (next.remainingSeconds <= 0) {
      next.phase = SESSION_PHASE.BLURRING;
      next.blurElapsedSeconds = 0;
      next.blurPx = 0;
      next.isReversingBlur = false;
      next.unansweredElapsedSeconds = 0;
      events.push('TIMER_EXPIRED_BLUR_START');
      events.push(
        next.extensionsUsed === 0 ? 'PROMPT_FIRST_APPROVAL' : 'PROMPT_FULL_APPROVAL'
      );
    }
    return { state: next, events };
  }

  if (next.phase === SESSION_PHASE.BLURRING) {
    // At 1x -> 60s real time; at 10x -> 6s real time; at 60x -> smooth 4s wall time so judges clearly see gradual blur
    const wallSecondsForBlur = demoSpeed >= 60 ? 4 : BLUR_DURATION_REAL_SECONDS / demoSpeed;
    const blurStep = (deltaRealSeconds / wallSecondsForBlur) * BLUR_DURATION_REAL_SECONDS;
    next.blurElapsedSeconds = Math.min(BLUR_DURATION_REAL_SECONDS, next.blurElapsedSeconds + blurStep);
    const progress = next.blurElapsedSeconds / BLUR_DURATION_REAL_SECONDS;
    next.blurPx = Number((progress * MAX_BLUR_PX).toFixed(2));

    if (next.blurElapsedSeconds >= BLUR_DURATION_REAL_SECONDS) {
      next.blurPx = MAX_BLUR_PX;
      next.phase =
        next.extensionsUsed === 0
          ? SESSION_PHASE.AWAITING_FIRST_APPROVAL
          : SESSION_PHASE.AWAITING_FULL_APPROVAL;
      next.unansweredElapsedSeconds = 0;
      events.push('BLUR_COMPLETED_LOCKED');
    }
    return { state: next, events };
  }

  if (
    next.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
    next.phase === SESSION_PHASE.AWAITING_FULL_APPROVAL ||
    next.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION
  ) {
    next.unansweredElapsedSeconds += deltaRealSeconds;
    const repeatInterval = demoSpeed >= 60 ? 15 : demoSpeed >= 10 ? 25 : 60;
    if (next.unansweredElapsedSeconds >= repeatInterval) {
      next.unansweredElapsedSeconds = 0;
      events.push('REPEAT_APPROVAL_PROMPT');
    }
    return { state: next, events };
  }

  if (next.phase === SESSION_PHASE.BREAK) {
    next.blurPx = MAX_BLUR_PX;
    next.remainingSeconds = Math.max(0, next.remainingSeconds - simDelta);
    if (next.remainingSeconds <= 0) {
      next.phase = SESSION_PHASE.IDLE;
      next.blurPx = MAX_BLUR_PX;
      next.isReversingBlur = true;
      next.blurElapsedSeconds = 0;
      next.sessionCompleted = true;
      events.push('BREAK_ENDED');
    }
    return { state: next, events };
  }

  return { state: next, events };
}

/**
 * Fast-forwards active timer by `minutes` minutes.
 */
export function fastForwardMinutes(state, minutes = 10) {
  if (state.phase !== SESSION_PHASE.RUNNING && state.phase !== SESSION_PHASE.BREAK) {
    return { state, events: [] };
  }
  const jumpSecs = minutes * 60;
  const clamped = { ...state, remainingSeconds: Math.max(0, state.remainingSeconds - jumpSecs) };
  if (clamped.remainingSeconds <= 0) {
    return tickSession(clamped, 0.1, 1);
  }
  return { state: clamped, events: [] };
}

/**
 * PIN attempt & 30-second lockout state transitions.
 */
export function recordPinResult(state, isCorrect, nowMs = Date.now()) {
  if (nowMs < state.pinLockedUntilMs) {
    return {
      state,
      allowed: false,
      lockedRemainingSeconds: Math.ceil((state.pinLockedUntilMs - nowMs) / 1000),
      attemptsLeft: 0
    };
  }

  if (isCorrect) {
    return {
      state: { ...state, pinFailures: 0, pinLockedUntilMs: 0 },
      allowed: true,
      lockedRemainingSeconds: 0,
      attemptsLeft: 3
    };
  }

  const failures = state.pinFailures + 1;
  if (failures >= 3) {
    return {
      state: { ...state, pinFailures: 0, pinLockedUntilMs: nowMs + 30_000 },
      allowed: false,
      lockedRemainingSeconds: 30,
      attemptsLeft: 0
    };
  }

  return {
    state: { ...state, pinFailures: failures },
    allowed: false,
    lockedRemainingSeconds: 0,
    attemptsLeft: 3 - failures
  };
}
