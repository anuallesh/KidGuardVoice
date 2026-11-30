import {
  SUPPORTED_LANGS,
  LANG_LABELS,
  formatDurationText,
  getStrings
} from './i18n.js';
import {
  loadAppState,
  saveAppState,
  resetAppState,
  hashPin,
  verifyPin
} from './storage.js';
import {
  detectLanguageFromTranscript,
  matchIntent
} from './intents.js';
import {
  SESSION_PHASE,
  MAX_BLUR_PX,
  BLUR_DURATION_REAL_SECONDS,
  createSessionState,
  isTimerMinutesValid,
  startSession,
  startExtension,
  startBreak,
  stopSession,
  clearRestartPinRequirement,
  canExtend,
  tickSession,
  fastForwardMinutes,
  recordPinResult
} from './session.js';
import {
  isSpeechRecognitionSupported,
  isSpeechSynthesisSupported,
  getVoicesForLang,
  speakText,
  stopSpeaking,
  VoiceController
} from './speech.js';
import {
  isWebAudioSupported,
  captureVoiceProfile,
  evaluateParentVoiceMatch
} from './voiceprint.js';

// --- App Runtime State ---
let appState = loadAppState();
let session = createSessionState({ maxExtensions: appState.maxExtensions });

let activeTab = 'parent'; // 'parent' | 'child' | 'settings'
let isListening = false;
let isSpeaking = false;
let micDenied = false;
let isOnline = typeof navigator !== 'undefined' ? navigator.onLine : true;

let liveTranscript = '';
let lastReplyText = '';
let lastReplyLang = appState.preferredLang || 'en-IN';
let detectedLangBanner = '';
let consecutiveFailures = 0;
let pendingEchoConfirmation = null; // { intent, number, description, lang }
let undoStack = []; // { description, snapshot }

let youtubeEmbedActive = true;
let apkAvailable = false;
let pinModal = null; // { mode: 'setup' | 'verify' | 'change', reasonKey, onSuccess, input, error, resetConfirm }
let iosGuideOpen = false;
let voiceEnrollProgress = null; // null | number (0..100)
let voiceEnrollStatus = '';

// PWA Install state
let deferredInstallPrompt = null;
let isStandalone =
  typeof window !== 'undefined' &&
  (window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true);
let isIOS =
  typeof window !== 'undefined' && /iphone|ipad|ipod/i.test(window.navigator.userAgent || '');

// Support ?autostart=1 for automated test journeys without changing normal first-launch PIN setup
if (typeof window !== 'undefined' && new URLSearchParams(window.location.search).get('autostart') === '1') {
  if (!appState.pinHash) {
    hashPin('1234').then((h) => {
      appState.pinHash = h;
      saveAppState(appState);
      pinModal = null;
      render();
    });
  }
}

const appRoot = document.getElementById('app');

function activeLang() {
  return appState.languageMode === 'auto'
    ? appState.preferredLang || 'en-IN'
    : appState.languageMode;
}

function t() {
  return getStrings(activeLang());
}

function persist() {
  saveAppState(appState);
}

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function extractYouTubeId(url) {
  const raw = String(url || '').trim();
  if (!raw) return 'aqz-KE-bpKQ';
  const watch = raw.match(/[?&]v=([a-zA-Z0-9_-]{11})/);
  if (watch) return watch[1];
  const short = raw.match(/youtu\.be\/([a-zA-Z0-9_-]{11})/);
  if (short) return short[1];
  const shorts = raw.match(/youtube\.com\/shorts\/([a-zA-Z0-9_-]{11})/);
  if (shorts) return shorts[1];
  const embed = raw.match(/youtube(?:-nocookie)?\.com\/embed\/([a-zA-Z0-9_-]{11})/);
  if (embed) return embed[1];
  return 'aqz-KE-bpKQ';
}

function formatClock(totalSeconds) {
  const s = Math.max(0, Math.ceil(totalSeconds));
  const mins = Math.floor(s / 60);
  const secs = s % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

// --- Speech & Voice Orchestration ---
const voiceCtrl = new VoiceController({
  onListeningChange(listening) {
    isListening = listening;
    render();
  },
  onInterim(text) {
    liveTranscript = text;
    const el = document.querySelector('[data-transcript-text]');
    if (el) el.textContent = text;
  },
  onResult({ transcript, confidence, detectedLang }) {
    liveTranscript = transcript;
    if (appState.languageMode === 'auto' && detectedLang) {
      appState.preferredLang = detectedLang;
      detectedLangBanner = getStrings(detectedLang).autoDetectedBadge(LANG_LABELS[detectedLang]);
      persist();
    }
    handleParentCommand(transcript, confidence, detectedLang || activeLang());
  },
  onSilenceTimeout(meta = {}) {
    if (meta.isAutoListen) {
      return;
    }
    const dict = t();
    replyAndSpeak(dict.silenceTimeoutError, activeLang(), { autoListen: false });
  },
  onPermissionDenied() {
    micDenied = true;
    render();
  },
  onUnsupported() {
    render();
  }
});

async function replyAndSpeak(text, lang = activeLang(), { autoListen = false, skipSaveRepeat = false } = {}) {
  const dict = getStrings(lang);
  if (!skipSaveRepeat) {
    lastReplyText = text;
    lastReplyLang = lang;
  }
  isSpeaking = true;
  render();

  const voiceURI = appState.voiceURIByLang?.[lang] || '';
  await speakText(text, {
    lang,
    voiceURI,
    rate: appState.speechRate || 1.0
  });

  isSpeaking = false;
  render();

  if (autoListen && isSpeechRecognitionSupported() && !micDenied && !pinModal) {
    startVoiceListening({ isAutoListen: true });
  }
}

function startVoiceListening({ isAutoListen = false } = {}) {
  if (!isSpeechRecognitionSupported()) {
    render();
    return;
  }
  if (isListening) {
    voiceCtrl.stopListening();
    return;
  }
  voiceCtrl.listenOnce({
    languageMode: appState.languageMode,
    preferredLang: appState.preferredLang,
    simulateNoisy: appState.simulateNoisyInput,
    isAutoListen
  });
}

// --- Undo Helper ---
function pushUndo(description) {
  undoStack.push({
    description,
    snapshot: {
      timerMinutes: appState.timerMinutes,
      breakMinutes: appState.breakMinutes,
      extensionMinutes: appState.extensionMinutes
    }
  });
  if (undoStack.length > 10) undoStack.shift();
}

function performUndo(lang) {
  const dict = getStrings(lang);
  const last = undoStack.pop();
  if (!last) {
    replyAndSpeak(dict.undoReply(null), lang);
    return;
  }
  appState = { ...appState, ...last.snapshot };
  persist();
  replyAndSpeak(dict.undoReply(last.description), lang);
}

// --- PIN Protection Helpers ---
function openPinSetupModal() {
  pinModal = {
    mode: 'setup',
    reasonKey: 'pinSetupDesc',
    input: '',
    error: '',
    resetConfirm: false,
    onSuccess: () => {
      pinModal = null;
      render();
    }
  };
  render();
}

function requirePin(reasonKey, onSuccess) {
  if (!appState.pinHash) {
    onSuccess();
    return;
  }
  pinModal = {
    mode: 'verify',
    reasonKey,
    input: '',
    error: '',
    resetConfirm: false,
    onSuccess
  };
  render();
}

function isSessionActive() {
  return (
    session.phase === SESSION_PHASE.RUNNING ||
    session.phase === SESSION_PHASE.BLURRING ||
    session.phase === SESSION_PHASE.BREAK ||
    session.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
    session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION ||
    session.phase === SESSION_PHASE.AWAITING_FULL_APPROVAL
  );
}

// --- Parent Actions & Intent Execution ---
function needsParentPinForSettings() {
  return isSessionActive() || session.requiresPinToRestart;
}

function applyTimerChange(mins, lang) {
  const dict = getStrings(lang);
  if (!isTimerMinutesValid(mins)) {
    replyAndSpeak(dict.rangeError, lang);
    return;
  }
  const commit = () => {
    session = clearRestartPinRequirement(session);
    pushUndo(`${appState.timerMinutes}m session timer`);
    appState.timerMinutes = mins;
    persist();
    replyAndSpeak(dict.timerSetReply(mins), lang);
  };

  if (needsParentPinForSettings()) {
    requirePin('pinModalReasonEdit', commit);
  } else {
    commit();
  }
}

function applyBreakLengthChange(mins, lang) {
  const dict = getStrings(lang);
  const clamped = [5, 10, 15, 20].includes(mins) ? mins : Math.min(30, Math.max(5, mins));
  const commit = () => {
    session = clearRestartPinRequirement(session);
    pushUndo(`${appState.breakMinutes}m break`);
    appState.breakMinutes = clamped;
    persist();
    replyAndSpeak(dict.breakSetReply(clamped), lang);
  };

  if (needsParentPinForSettings()) {
    requirePin('pinModalReasonEdit', commit);
  } else {
    commit();
  }
}

function handleContinueAction(minsInput, lang) {
  const dict = getStrings(lang);
  if (!canExtend(session)) {
    replyAndSpeak(dict.extensionCapReached, lang);
    return;
  }
  if (!minsInput) {
    session = { ...session, phase: SESSION_PHASE.AWAITING_EXTENSION_DURATION };
    replyAndSpeak(dict.askContinueMinutes, lang, { autoListen: true });
    return;
  }
  const mins = Math.min(90, Math.max(5, minsInput));
  session = startExtension(session, mins);
  replyAndSpeak(dict.extensionStartedReply(mins), lang);
}

function handleBreakAction(lang) {
  const dict = getStrings(lang);
  const mins = appState.breakMinutes || 10;
  session = startBreak(session, mins);
  appState.breaksToday += 1;
  persist();
  activeTab = 'child';
  replyAndSpeak(`${dict.breakStartedReply(mins)} ${dict.breakChildLine}`, lang);
}

function handleStopAction(lang) {
  const dict = getStrings(lang);
  requirePin('pinModalReasonStop', () => {
    session = stopSession(session);
    replyAndSpeak(dict.stoppedReply, lang);
  });
}

function describeIntentForEcho(intent, number, lang) {
  const dict = getStrings(lang);
  switch (intent) {
    case 'SET_TIMER':
      return dict.timerSetReply(number || appState.timerMinutes);
    case 'SET_BREAK':
      return dict.breakSetReply(number || appState.breakMinutes);
    case 'CONTINUE':
      return `${dict.btnContinue} ${number || appState.extensionMinutes} min`;
    case 'BREAK':
      return dict.btnBreak;
    case 'STOP':
      return dict.btnStop;
    default:
      return intent;
  }
}

function executeIntent(intent, number, lang) {
  const dict = getStrings(lang);

  // Child 5-min request pending?
  if (session.pendingChildRequest && (intent === 'YES' || intent === 'NO')) {
    if (intent === 'YES') {
      session = {
        ...session,
        pendingChildRequest: false,
        remainingSeconds: session.remainingSeconds + 5 * 60,
        totalPhaseSeconds: session.totalPhaseSeconds + 5 * 60
      };
      replyAndSpeak(dict.childRequestApproved, lang);
    } else {
      session = { ...session, pendingChildRequest: false };
      replyAndSpeak(dict.childRequestDeclined, lang);
    }
    return;
  }

  switch (intent) {
    case 'USAGE': {
      const useText = formatDurationText(appState.usageMinutesToday, lang);
      replyAndSpeak(
        dict.usageReply(useText, appState.breaksToday),
        lang
      );
      break;
    }
    case 'SET_TIMER': {
      const target = number ?? appState.timerMinutes;
      applyTimerChange(target, lang);
      break;
    }
    case 'SET_BREAK': {
      const target = number ?? appState.breakMinutes;
      applyBreakLengthChange(target, lang);
      break;
    }
    case 'CONTINUE': {
      const targetMins =
        number ??
        (session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION
          ? appState.extensionMinutes
          : null);
      handleContinueAction(targetMins, lang);
      break;
    }
    case 'BREAK': {
      handleBreakAction(lang);
      break;
    }
    case 'STOP': {
      handleStopAction(lang);
      break;
    }
    case 'UNDO': {
      performUndo(lang);
      break;
    }
    case 'REPEAT': {
      if (lastReplyText) {
        replyAndSpeak(lastReplyText, lastReplyLang || lang, { skipSaveRepeat: true });
      } else {
        replyAndSpeak(dict.repeatFallback, lang);
      }
      break;
    }
    case 'YES': {
      if (
        session.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
        session.phase === SESSION_PHASE.AWAITING_FULL_APPROVAL ||
        session.phase === SESSION_PHASE.BLURRING
      ) {
        handleContinueAction(null, lang);
      } else {
        replyAndSpeak(dict.unknownIntentError, lang);
      }
      break;
    }
    case 'NO': {
      if (
        session.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
        session.phase === SESSION_PHASE.AWAITING_FULL_APPROVAL
      ) {
        handleBreakAction(lang);
      } else {
        replyAndSpeak(dict.echoCancelled, lang);
      }
      break;
    }
    default: {
      replyAndSpeak(dict.unknownIntentError, lang);
    }
  }
}

function handleParentCommand(transcript, confidence = 0.95, explicitLang = null) {
  const effectiveConfidence = appState.simulateNoisyInput ? 0.4 : confidence;
  let lang = explicitLang || activeLang();

  if (appState.languageMode === 'auto') {
    const det = detectLanguageFromTranscript(transcript, lang);
    lang = det.lang;
    appState.preferredLang = lang;
    detectedLangBanner = getStrings(lang).autoDetectedBadge(LANG_LABELS[lang]);
    persist();
  }

  const dict = getStrings(lang);

  // 1. Confidence < 0.6 -> noisy fallback + 2-failure example chips
  if (effectiveConfidence < 0.6) {
    consecutiveFailures += 1;
    replyAndSpeak(dict.lowConfidenceError, lang);
    return;
  }

  consecutiveFailures = 0;

  const { intent, number } = matchIntent(transcript, {
    awaitingDuration: session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION
  });

  // 2. Pending Echo Confirmation?
  if (pendingEchoConfirmation) {
    if (intent === 'YES') {
      const pending = pendingEchoConfirmation;
      pendingEchoConfirmation = null;
      executeIntent(pending.intent, pending.number, pending.lang);
      return;
    }
    if (intent === 'NO') {
      pendingEchoConfirmation = null;
      replyAndSpeak(dict.echoCancelled, lang);
      return;
    }
    // Otherwise clear stale confirmation and process new intent
    pendingEchoConfirmation = null;
  }

  if (intent === 'UNKNOWN') {
    replyAndSpeak(dict.unknownIntentError, lang);
    return;
  }

  // 3. Confidence 0.6 - 0.8 -> echo first before changing state
  const sensitiveIntents = [
    'SET_TIMER',
    'SET_BREAK',
    'CONTINUE',
    'BREAK',
    'STOP'
  ];
  if (effectiveConfidence >= 0.6 && effectiveConfidence < 0.8 && sensitiveIntents.includes(intent)) {
    const desc = describeIntentForEcho(intent, number, lang);
    pendingEchoConfirmation = { intent, number, description: desc, lang };
    replyAndSpeak(dict.echoConfirmPrompt(desc), lang, { autoListen: true });
    return;
  }

  executeIntent(intent, number, lang);
}

// --- Session Tick & Smooth Blur Loop ---
let lastTickMs = performance.now();
let usageAccumSeconds = 0;

function onSessionEvents(events) {
  const lang = activeLang();
  const dict = getStrings(lang);

  for (const ev of events) {
    if (ev === 'TIMER_EXPIRED_BLUR_START') {
      const prompt =
        session.extensionsUsed === 0 ? dict.firstApprovalPrompt : dict.secondApprovalPrompt;
      const combined = `${dict.gentleChildBlurLine} ${prompt}`;
      replyAndSpeak(combined, lang, { autoListen: true });
    } else if (ev === 'BLUR_COMPLETED_LOCKED') {
      render();
    } else if (ev === 'REPEAT_APPROVAL_PROMPT') {
      const prompt =
        session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION
          ? dict.askContinueMinutes
          : session.extensionsUsed === 0
          ? dict.firstApprovalPrompt
          : dict.secondApprovalPrompt;
      replyAndSpeak(prompt, lang, { autoListen: false });
    } else if (ev === 'BREAK_ENDED') {
      if (appState.autoRestartAfterBreak) {
        session = startSession(session, appState.timerMinutes, appState.maxExtensions);
        replyAndSpeak(dict.breakAutoRestarting(appState.timerMinutes), lang);
      } else {
        replyAndSpeak(dict.breakEndedPrompt, lang);
      }
    }
  }
}

function updateLiveTimerAndBlurDOM() {
  const timerEls = document.querySelectorAll('[data-timer-display]');
  timerEls.forEach((el) => {
    if (
      session.phase === SESSION_PHASE.RUNNING ||
      session.phase === SESSION_PHASE.BREAK
    ) {
      el.textContent = formatClock(session.remainingSeconds);
    } else {
      el.textContent = formatClock(appState.timerMinutes * 60);
    }
  });

  const statusLine = document.querySelector('[data-status-line]');
  if (statusLine) {
    statusLine.textContent = getSessionStatusLine();
  }

  const blurOverlay = document.querySelector('[data-blur-overlay]');
  if (blurOverlay) {
    const px = session.blurPx;
    const ratio = px / MAX_BLUR_PX;
    blurOverlay.style.backdropFilter = `blur(${px}px)`;
    blurOverlay.style.webkitBackdropFilter = `blur(${px}px)`;
    blurOverlay.style.backgroundColor = `rgba(18, 29, 52, ${(ratio * 0.62).toFixed(3)})`;
    blurOverlay.style.opacity = px > 0.05 ? '1' : '0';
  }

  const blurPctEl = document.querySelector('[data-blur-pct]');
  if (blurPctEl) {
    const pct = Math.round((session.blurPx / MAX_BLUR_PX) * 100);
    blurPctEl.textContent = `${pct}% (${session.blurPx.toFixed(1)}px)`;
  }

  const blurBarEl = document.querySelector('[data-blur-bar]');
  if (blurBarEl) {
    const pct = Math.round((session.blurPx / MAX_BLUR_PX) * 100);
    blurBarEl.style.width = `${pct}%`;
  }

  const ringCircle = document.querySelector('[data-countdown-ring-circle]');
  if (ringCircle && session.phase === SESSION_PHASE.BREAK && session.totalPhaseSeconds > 0) {
    const circumference = 2 * Math.PI * 54;
    const frac = Math.max(0, Math.min(1, session.remainingSeconds / session.totalPhaseSeconds));
    ringCircle.style.strokeDasharray = String(circumference);
    ringCircle.style.strokeDashoffset = String(circumference * (1 - frac));
  }
}

function animationLoop(nowMs) {
  const deltaSec = Math.min(0.25, Math.max(0, (nowMs - lastTickMs) / 1000));
  lastTickMs = nowMs;

  const prevPhase = session.phase;
  const prevReversing = session.isReversingBlur;

  if (
    session.isReversingBlur ||
    session.phase === SESSION_PHASE.RUNNING ||
    session.phase === SESSION_PHASE.BLURRING ||
    session.phase === SESSION_PHASE.BREAK ||
    session.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
    session.phase === SESSION_PHASE.AWAITING_FULL_APPROVAL ||
    session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION
  ) {
    const res = tickSession(session, deltaSec, appState.demoSpeed || 1);
    session = res.state;

    // Accumulate usage minutes during RUNNING phase
    if (session.phase === SESSION_PHASE.RUNNING) {
      usageAccumSeconds += deltaSec * (appState.demoSpeed || 1);
      if (usageAccumSeconds >= 60) {
        const wholeMins = Math.floor(usageAccumSeconds / 60);
        usageAccumSeconds -= wholeMins * 60;
        appState.usageMinutesToday += wholeMins;
        persist();
      }
    }

    if (res.events.length > 0) {
      onSessionEvents(res.events);
    }
    if (session.phase !== prevPhase || (prevReversing && !session.isReversingBlur)) {
      render();
    } else {
      updateLiveTimerAndBlurDOM();
    }
  }

  // Update PIN lockout countdown if active
  if (pinModal && session.pinLockedUntilMs > Date.now()) {
    const lockEl = document.querySelector('[data-pin-lock-msg]');
    if (lockEl) {
      const secs = Math.ceil((session.pinLockedUntilMs - Date.now()) / 1000);
      lockEl.textContent = t().pinLockedError(secs);
    }
  } else if (pinModal && session.pinLockedUntilMs > 0 && Date.now() >= session.pinLockedUntilMs) {
    session = { ...session, pinLockedUntilMs: 0 };
    pinModal.error = '';
    render();
  }

  requestAnimationFrame(animationLoop);
}

// --- UI Helpers ---
function getSessionStatusLine() {
  const dict = t();
  const mins = Math.floor(session.remainingSeconds / 60);
  const secs = Math.ceil(session.remainingSeconds % 60);
  switch (session.phase) {
    case SESSION_PHASE.RUNNING:
      return dict.sessionStatusRunning(mins, secs, session.extensionsUsed, session.maxExtensions);
    case SESSION_PHASE.BLURRING: {
      const pct = Math.round((session.blurPx / MAX_BLUR_PX) * 100);
      return dict.sessionStatusBlurring(pct);
    }
    case SESSION_PHASE.AWAITING_FIRST_APPROVAL:
    case SESSION_PHASE.AWAITING_EXTENSION_DURATION:
    case SESSION_PHASE.AWAITING_FULL_APPROVAL:
      return dict.sessionStatusBlurring(100);
    case SESSION_PHASE.BREAK:
      return dict.sessionStatusBreak(mins, secs);
    case SESSION_PHASE.STOPPED:
      return dict.sessionStatusStopped;
    default:
      return session.sessionCompleted ? dict.sessionStatusCompleted : dict.sessionStatusIdle;
  }
}

function renderIcons(name) {
  switch (name) {
    case 'shield':
      return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/></svg>`;
    case 'mic':
      return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="9" y="2" width="6" height="11" rx="3"/><path d="M5 10v2a7 7 0 0 0 14 0v-2"/><line x1="12" y1="19" x2="12" y2="22"/><line x1="8" y1="22" x2="16" y2="22"/></svg>`;
    case 'parent':
      return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/><path d="M9 12l2 2 4-4"/></svg>`;
    case 'child':
      return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="2" y="4" width="20" height="14" rx="3"/><polygon points="10 8 16 11 10 14 10 8"/></svg>`;
    case 'settings':
      return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09a1.65 1.65 0 0 0-1-1.51 1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09a1.65 1.65 0 0 0 1.51-1 1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33h.01a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82v.01a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"/></svg>`;
    case 'download':
      return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>`;
    default:
      return '';
  }
}

function renderParentTab(dict) {
  const lang = activeLang();
  const micSupported = isSpeechRecognitionSupported();
  const voicesForCurrent = getVoicesForLang(lang);
  const showNoVoiceNotice = isSpeechSynthesisSupported() && voicesForCurrent.length === 0;

  const isApprovalPending =
    session.phase === SESSION_PHASE.BLURRING ||
    session.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
    session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION ||
    session.phase === SESSION_PHASE.AWAITING_FULL_APPROVAL;

  const canContinue = canExtend(session);
  const replyToShow = lastReplyText || dict.initialReply;

  return `
    ${!isOnline ? `<div class="notice-banner info">${escapeHtml(dict.offlineNotice)}</div>` : ''}
    ${!micSupported ? `<div class="notice-banner">${escapeHtml(dict.micUnsupportedBanner)}</div>` : ''}
    ${micDenied ? `<div class="notice-banner">${escapeHtml(dict.micDeniedBanner)}</div>` : ''}
    ${showNoVoiceNotice ? `<div class="notice-banner info">${escapeHtml(dict.noVoiceNotice(LANG_LABELS[lang]))}</div>` : ''}

    ${
      session.pendingChildRequest
        ? `
        <section class="card" aria-label="Child Request" style="border-color:var(--coral);background:var(--coral-soft);">
          <h2 class="card-title">${escapeHtml(dict.childRequestCardTitle)}</h2>
          <div class="action-grid-2">
            <button type="button" class="btn btn-teal" data-action="child-req-yes">${escapeHtml(dict.btnYes)} (+5 min)</button>
            <button type="button" class="btn btn-outline" data-action="child-req-no">${escapeHtml(dict.btnNo)}</button>
          </div>
        </section>
      `
        : ''
    }

    ${
      isApprovalPending
        ? `
        <section class="card" aria-label="Parent Approval Controls" data-approval-card style="border-color:var(--teal);background:var(--teal-soft);">
          <h2 class="card-title">
            ${escapeHtml(
              session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION
                ? dict.askContinueMinutes
                : session.extensionsUsed === 0
                ? dict.firstApprovalPrompt
                : dict.secondApprovalPrompt
            )}
          </h2>
          ${
            session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION
              ? `
                <div class="preset-row">
                  ${[10, 15, 20, 30]
                    .map(
                      (m) => `
                      <button type="button" class="preset-btn" data-action="extend-mins" data-mins="${m}">
                        ${escapeHtml(dict.btnExtendMins(m))}
                      </button>
                    `
                    )
                    .join('')}
                </div>
              `
              : session.extensionsUsed === 0
              ? `
                <div class="action-grid-2">
                  <button type="button" class="btn btn-teal" data-action="approve-continue">${escapeHtml(dict.btnContinue)}</button>
                  <button type="button" class="btn btn-coral" data-action="approve-break">${escapeHtml(dict.btnBreak)}</button>
                </div>
              `
              : `
                ${!canContinue ? `<div class="meta-line">${escapeHtml(dict.extensionCapReached)}</div>` : ''}
                <div class="action-grid-3">
                  <button type="button" class="btn btn-teal" data-action="approve-continue" ${!canContinue ? 'disabled' : ''}>${escapeHtml(dict.btnContinue)}</button>
                  <button type="button" class="btn btn-coral" data-action="approve-break">${escapeHtml(dict.btnBreak)}</button>
                  <button type="button" class="btn btn-danger" data-action="approve-stop">${escapeHtml(dict.btnStop)}</button>
                </div>
              `
          }
        </section>
      `
        : ''
    }

    <section class="mic-stage" aria-label="Voice Control">
      <div class="mic-btn-wrap ${isListening ? 'listening' : ''}">
        <div class="mic-pulse-ring" aria-hidden="true"></div>
        <button
          type="button"
          class="mic-btn"
          data-action="toggle-mic"
          aria-label="${escapeHtml(isListening ? dict.listening : dict.tapToSpeak)}"
          aria-pressed="${isListening ? 'true' : 'false'}"
        >
          ${renderIcons('mic')}
        </button>
      </div>
      <div class="mic-caption">
        ${escapeHtml(isListening ? dict.listening : isSpeaking ? dict.speaking : dict.tapToSpeak)}
      </div>

      ${detectedLangBanner ? `<div class="meta-line"><span>${escapeHtml(detectedLangBanner)}</span></div>` : ''}

      <div class="transcript-box">
        <div class="transcript-kicker">${escapeHtml(dict.transcriptLabel)}</div>
        <div class="transcript-text" data-transcript-text>
          ${escapeHtml(liveTranscript || dict.transcriptEmpty)}
        </div>
      </div>

      <form class="text-command-form" data-form="text-command">
        <label class="sr-only" for="text-cmd-input" style="position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0,0,0,0);">${escapeHtml(dict.textFallbackPlaceholder)}</label>
        <input
          id="text-cmd-input"
          class="text-input"
          type="text"
          name="command"
          placeholder="${escapeHtml(dict.textFallbackPlaceholder)}"
          autocomplete="off"
        />
        <button type="submit" class="btn btn-primary">${escapeHtml(dict.sendCommand)}</button>
      </form>

      <div class="reply-box" aria-live="polite">
        <div class="transcript-kicker">${escapeHtml(dict.replyLabel)}</div>
        <p class="reply-text" data-reply-text>${escapeHtml(replyToShow)}</p>
      </div>

      ${
        pendingEchoConfirmation
          ? `
            <div class="action-grid-2" style="width:100%;">
              <button type="button" class="btn btn-teal" data-action="echo-yes">${escapeHtml(dict.btnYes)}</button>
              <button type="button" class="btn btn-outline" data-action="echo-no">${escapeHtml(dict.btnNo)}</button>
            </div>
          `
          : ''
      }

      ${
        consecutiveFailures >= 2
          ? `
            <div class="example-commands" data-example-commands>
              <div class="transcript-kicker">${escapeHtml(dict.tryExamplesTitle)}</div>
              ${dict.exampleCommands
                .map(
                  (cmd) => `
                  <button type="button" class="btn example-cmd-btn" data-action="run-example" data-cmd="${escapeHtml(cmd)}">
                    ${escapeHtml(cmd)}
                  </button>
                `
                )
                .join('')}
            </div>
          `
          : ''
      }
    </section>

    <section class="card" aria-label="Session Setup">
      <h2 class="card-title">${escapeHtml(dict.setupHeading)}</h2>
      <div class="meta-line" data-status-line>${escapeHtml(getSessionStatusLine())}</div>

      <div>
        <div class="transcript-kicker">${escapeHtml(dict.timerLabel)}</div>
        <div class="preset-row">
          ${[15, 30, 45, 60]
            .map(
              (m) => `
              <button type="button" class="preset-btn ${appState.timerMinutes === m ? 'active' : ''}" data-action="set-timer-preset" data-mins="${m}">
                ${m}m
              </button>
            `
            )
            .join('')}
        </div>
        <form class="text-command-form" data-form="custom-timer" style="margin-top:8px;">
          <input
            class="text-input"
            type="number"
            name="customMins"
            min="1"
            max="180"
            value="${appState.timerMinutes}"
            aria-label="${escapeHtml(dict.customMinutesPlaceholder)}"
            placeholder="${escapeHtml(dict.customMinutesPlaceholder)}"
          />
          <button type="submit" class="btn btn-outline">${escapeHtml(dict.btnSet)}</button>
        </form>
      </div>

      <div>
        <div class="transcript-kicker">${escapeHtml(dict.breakLabel)}</div>
        <div class="preset-row">
          ${[5, 10, 15, 20]
            .map(
              (m) => `
              <button type="button" class="preset-btn ${appState.breakMinutes === m ? 'active' : ''}" data-action="set-break-preset" data-mins="${m}">
                ${m}m
              </button>
            `
            )
            .join('')}
        </div>
      </div>

      <div>
        <div class="transcript-kicker">${escapeHtml(dict.extensionLabel)}</div>
        <div class="preset-row">
          ${[10, 15, 20, 30]
            .map(
              (m) => `
              <button type="button" class="preset-btn ${appState.extensionMinutes === m ? 'active' : ''}" data-action="set-ext-preset" data-mins="${m}">
                ${m}m
              </button>
            `
            )
            .join('')}
        </div>
      </div>

      <button type="button" class="btn btn-primary btn-full" data-action="start-session">
        ${escapeHtml(dict.startSessionBtn)}
      </button>

      ${
        isSessionActive() &&
        !(
          session.extensionsUsed === 0 &&
          (session.phase === SESSION_PHASE.BLURRING ||
            session.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
            session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION)
        )
          ? `
            <button type="button" class="btn btn-outline btn-full" data-action="approve-stop">
              ${escapeHtml(dict.btnStop)}
            </button>
          `
          : ''
      }
    </section>

    <section class="card" aria-label="Today's Activity">
      <h2 class="card-title">${escapeHtml(dict.statusHeading)}</h2>
      <div class="stats-grid">
        <div class="stat-cell">
          <div class="stat-label">${escapeHtml(dict.statUsageLabel)}</div>
          <div class="stat-value tabular-nums">${escapeHtml(formatDurationText(appState.usageMinutesToday, lang))}</div>
        </div>
        <div class="stat-cell">
          <div class="stat-label">${escapeHtml(dict.statBreaksLabel)}</div>
          <div class="stat-value tabular-nums">${appState.breaksToday}</div>
        </div>
      </div>
    </section>
  `;
}

function renderChildTab(dict) {
  const videoId = extractYouTubeId(appState.youtubeUrl);
  const timerValue =
    session.phase === SESSION_PHASE.RUNNING || session.phase === SESSION_PHASE.BREAK
      ? formatClock(session.remainingSeconds)
      : formatClock(appState.timerMinutes * 60);

  const blurPx = session.blurPx || 0;
  const blurPct = Math.round((blurPx / MAX_BLUR_PX) * 100);
  const ratio = blurPx / MAX_BLUR_PX;

  const isLockedOrBreak =
    session.phase === SESSION_PHASE.BLURRING ||
    session.phase === SESSION_PHASE.AWAITING_FIRST_APPROVAL ||
    session.phase === SESSION_PHASE.AWAITING_EXTENSION_DURATION ||
    session.phase === SESSION_PHASE.AWAITING_FULL_APPROVAL ||
    session.phase === SESSION_PHASE.BREAK;

  const circumference = 2 * Math.PI * 54;
  const breakFrac =
    session.phase === SESSION_PHASE.BREAK && session.totalPhaseSeconds > 0
      ? Math.max(0, Math.min(1, session.remainingSeconds / session.totalPhaseSeconds))
      : 1;
  const dashOffset = circumference * (1 - breakFrac);

  return `
    <div class="child-stage">
      <div class="child-surface">
        <div class="child-topbar">
          <span>${escapeHtml(dict.childWatchingBadge)}</span>
          <span class="tabular-nums" data-timer-display style="font-weight:700;font-size:1.05rem;">${timerValue}</span>
        </div>

        <div class="video-container">
          <div class="video-offline-fallback">
            <svg width="48" height="48" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true">
              <circle cx="12" cy="12" r="10"/>
              <polygon points="10 8 16 12 10 16 10 8" fill="currentColor"/>
            </svg>
            <div style="font-weight:700;font-size:1.05rem;">${escapeHtml(dict.childOfflineVideoTitle)}</div>
            <div style="font-size:1rem;opacity:0.9;">${escapeHtml(dict.childOfflineVideoSub)}</div>
            ${
              isOnline && appState.youtubeUrl && !youtubeEmbedActive
                ? `<button type="button" class="btn btn-coral" style="min-height:44px;padding:8px 14px;font-size:1rem;" data-action="toggle-yt-embed">${escapeHtml(dict.loadYoutubeBtn)}</button>`
                : ''
            }
          </div>
          ${
            youtubeEmbedActive && isOnline && appState.youtubeUrl && session.phase !== SESSION_PHASE.BREAK
              ? `<iframe
                  src="https://www.youtube-nocookie.com/embed/${escapeHtml(videoId)}?rel=0&modestbranding=1"
                  title="Aarav safe video player"
                  allow="autoplay; encrypted-media"
                  allowfullscreen
                ></iframe>`
              : ''
          }
        </div>

        <div class="child-controls">
          <div class="meta-line" data-status-line>${escapeHtml(getSessionStatusLine())}</div>

          <button
            type="button"
            class="btn btn-teal btn-full"
            data-action="child-ask-five"
            ${session.pendingChildRequest || session.phase !== SESSION_PHASE.RUNNING ? 'disabled' : ''}
          >
            ${escapeHtml(session.pendingChildRequest ? dict.childAskSent : dict.childAskFiveBtn)}
          </button>

          <button
            type="button"
            class="btn btn-coral btn-full"
            data-action="fast-forward-10"
            ${session.phase !== SESSION_PHASE.RUNNING && session.phase !== SESSION_PHASE.BREAK ? 'disabled' : ''}
          >
            ${escapeHtml(dict.childFastForwardBtn)}
          </button>
        </div>
      </div>

      <div
        class="blur-overlay ${isLockedOrBreak ? 'interactive' : ''}"
        data-blur-overlay
        style="
          backdrop-filter: blur(${blurPx}px);
          -webkit-backdrop-filter: blur(${blurPx}px);
          background-color: rgba(18, 29, 52, ${(ratio * 0.62).toFixed(3)});
          opacity: ${isLockedOrBreak || blurPx > 0.05 ? '1' : '0'};
        "
      >
        ${
          session.phase === SESSION_PHASE.BREAK
            ? `
              <div class="blur-overlay-card">
                <div class="countdown-ring-wrap">
                  <svg width="132" height="132" viewBox="0 0 132 132">
                    <circle cx="66" cy="66" r="54" stroke="rgba(255,255,255,0.22)" stroke-width="10" fill="none"/>
                    <circle
                      data-countdown-ring-circle
                      cx="66" cy="66" r="54"
                      stroke="#F4845F" stroke-width="10" stroke-linecap="round" fill="none"
                      stroke-dasharray="${circumference}"
                      stroke-dashoffset="${dashOffset}"
                    />
                  </svg>
                  <div class="countdown-ring-text" data-timer-display>${timerValue}</div>
                </div>
                <div style="font-family:var(--font-display);font-size:1.25rem;font-weight:700;">
                  ${escapeHtml(dict.childBreakTitle)}
                </div>
                <div style="font-size:1rem;opacity:0.92;">
                  ${escapeHtml(dict.childBreakHint)}
                </div>
              </div>
            `
            : session.phase === SESSION_PHASE.BLURRING
            ? `
              <div class="blur-overlay-card">
                <div style="font-family:var(--font-display);font-size:1.15rem;font-weight:700;">
                  ${escapeHtml(dict.childBlurHint)}
                </div>
                <div style="width:100%;height:8px;border-radius:999px;background:rgba(255,255,255,0.2);overflow:hidden;">
                  <div data-blur-bar style="height:100%;width:${blurPct}%;background:#F4845F;transition:width 0.1s linear;"></div>
                </div>
                <div class="tabular-nums" data-blur-pct style="font-size:1rem;opacity:0.9;">
                  ${blurPct}% (${blurPx.toFixed(1)}px)
                </div>
              </div>
            `
            : isLockedOrBreak
            ? `
              <div class="blur-overlay-card">
                <div style="font-family:var(--font-display);font-size:1.25rem;font-weight:700;">
                  ${escapeHtml(dict.childLockedTitle)}
                </div>
                <div style="font-size:1rem;opacity:0.92;">
                  ${escapeHtml(dict.childLockedHint)}
                </div>
              </div>
            `
            : ''
        }
      </div>
    </div>
  `;
}

function renderSettingsTab(dict) {
  const lang = activeLang();
  const voices = getVoicesForLang(lang);
  const selectedVoiceURI = appState.voiceURIByLang?.[lang] || '';
  const demoCommands = dict.demoScripts[lang] || dict.demoScripts['en-IN'];

  return `
    <section class="card" aria-label="Voice Settings">
      <h2 class="card-title">${escapeHtml(dict.voiceSettingsHeading)}</h2>

      ${
        isSpeechSynthesisSupported() && voices.length === 0
          ? `<div class="notice-banner info">${escapeHtml(dict.noVoiceNotice(LANG_LABELS[lang]))}</div>`
          : ''
      }

      <div>
        <label class="transcript-kicker" for="voice-select" style="display:block;">${escapeHtml(dict.voicePickerLabel)}</label>
        <select id="voice-select" class="text-input" style="width:100%;" data-select="voice">
          <option value="">${escapeHtml(dict.voiceDefaultOption)}</option>
          ${voices
            .map(
              (v) => `
              <option value="${escapeHtml(v.voiceURI)}" ${selectedVoiceURI === v.voiceURI ? 'selected' : ''}>
                ${escapeHtml(v.name)} (${escapeHtml(v.lang)})
              </option>
            `
            )
            .join('')}
        </select>
      </div>

      <div>
        <label class="transcript-kicker" for="speech-rate-range" style="display:flex;justify-content:space-between;">
          <span>${escapeHtml(dict.speechRateLabel)}</span>
          <span class="tabular-nums">${(appState.speechRate || 1.0).toFixed(1)}x</span>
        </label>
        <input
          id="speech-rate-range"
          type="range"
          min="0.7"
          max="1.4"
          step="0.1"
          value="${appState.speechRate || 1.0}"
          data-input="speech-rate"
          style="width:100%;min-height:44px;"
        />
      </div>

      <button type="button" class="btn btn-teal btn-full" data-action="test-voice">
        ${escapeHtml(dict.testVoiceBtn)}
      </button>
    </section>

    <section class="card" aria-label="Experimental Parent Voice Check">
      <h2 class="card-title">${escapeHtml(dict.voiceprintTitle)}</h2>
      <div class="meta-line" style="color:var(--coral-dark);font-weight:600;">
        ${escapeHtml(dict.voiceprintBadge)}
      </div>
      <p style="margin:0;font-size:1rem;color:var(--text-muted);">${escapeHtml(dict.voiceprintDesc)}</p>

      <div class="meta-line">
        <span>
          ${escapeHtml(
            voiceEnrollProgress !== null
              ? `${dict.voiceprintRecording} (${voiceEnrollProgress}%)`
              : appState.voiceProfile
              ? dict.voiceprintEnrolled(appState.voiceProfile.pitchHz)
              : dict.voiceprintNotEnrolled
          )}
        </span>
      </div>
      ${voiceEnrollStatus ? `<div class="notice-banner info">${escapeHtml(voiceEnrollStatus)}</div>` : ''}

      <div class="action-grid-2">
        <button
          type="button"
          class="btn btn-primary"
          data-action="enroll-voice"
          ${voiceEnrollProgress !== null ? 'disabled' : ''}
        >
          ${escapeHtml(dict.voiceprintEnrollBtn)}
        </button>
        <button
          type="button"
          class="btn btn-outline"
          data-action="clear-voice"
          ${!appState.voiceProfile ? 'disabled' : ''}
        >
          ${escapeHtml(dict.voiceprintClearBtn)}
        </button>
      </div>
      ${
        appState.voiceProfile
          ? `
            <button type="button" class="btn btn-outline btn-full" data-action="verify-voice-experimental">
              ${escapeHtml(dict.verifyVoiceBtn)}
            </button>
          `
          : ''
      }
    </section>

    <section class="card" aria-label="Session Rules">
      <h2 class="card-title">${escapeHtml(dict.sessionRulesHeading)}</h2>

      <div>
        <div class="transcript-kicker">${escapeHtml(dict.maxExtensionsLabel)}</div>
        <div class="action-grid-3">
          ${[1, 2, 3]
            .map(
              (n) => `
              <button type="button" class="preset-btn ${appState.maxExtensions === n ? 'active' : ''}" data-action="set-max-ext" data-val="${n}">
                ${n}
              </button>
            `
            )
            .join('')}
        </div>
      </div>

      <label style="display:flex;align-items:center;gap:10px;min-height:44px;font-size:1rem;">
        <input type="checkbox" data-check="auto-restart" ${appState.autoRestartAfterBreak ? 'checked' : ''} style="width:20px;height:20px;" />
        <span>${escapeHtml(dict.autoRestartLabel)}</span>
      </label>
    </section>

    <section class="card" aria-label="Demo Tools">
      <h2 class="card-title">${escapeHtml(dict.demoToolsHeading)}</h2>
      <div>
        <div class="transcript-kicker">${escapeHtml(dict.demoSpeedLabel)}</div>
        <div class="action-grid-3">
          ${[1, 10, 60]
            .map(
              (spd) => `
              <button type="button" class="preset-btn ${appState.demoSpeed === spd ? 'active' : ''}" data-action="set-demo-speed" data-speed="${spd}">
                ${spd}x
              </button>
            `
            )
            .join('')}
        </div>
      </div>

      <label style="display:flex;align-items:center;gap:10px;min-height:44px;font-size:1rem;">
        <input type="checkbox" data-check="simulate-noise" ${appState.simulateNoisyInput ? 'checked' : ''} style="width:20px;height:20px;" />
        <span>${escapeHtml(dict.simulateNoiseLabel)}</span>
      </label>

      <div class="transcript-kicker">${escapeHtml(dict.demoScriptHeading)}</div>
      <div style="display:flex;flex-direction:column;gap:8px;">
        ${demoCommands
          .map(
            (c) => `
            <button type="button" class="btn example-cmd-btn" data-action="run-example" data-cmd="${escapeHtml(c.text)}">
              ${escapeHtml(c.label)} · "${escapeHtml(c.text)}"
            </button>
          `
          )
          .join('')}
      </div>
    </section>

    <section class="card" aria-label="PIN Security and APK">
      <h2 class="card-title">${escapeHtml(dict.pinDataHeading)}</h2>
      ${
        apkAvailable
          ? `<a class="btn btn-primary btn-full" style="text-decoration:none;" href="/downloads/kidguard-voice.apk" download="kidguard-voice.apk">${escapeHtml(dict.apkDownloadBtn)}</a>`
          : `<div class="notice-banner info" data-apk-fallback>${escapeHtml(dict.apkNotBuiltNotice)}</div>`
      }
      <button type="button" class="btn btn-outline btn-full" data-action="reset-app">
        ${escapeHtml(dict.pinForgotBtn)}
      </button>
    </section>
  `;
}

function renderDesktopCompanion(dict) {
  const lang = activeLang();
  const demoCommands = dict.demoScripts[lang] || dict.demoScripts['en-IN'];

  return `
    <aside class="desktop-companion" aria-label="Demo Script and Controls">
      <div class="card">
        <h1 class="card-title" style="font-size:1.5rem;">KidGuard Voice</h1>
        <p style="margin:0;color:var(--text-muted);font-size:1rem;">
          ${escapeHtml(dict.appSubtitle)}
        </p>
        <div class="meta-line">
          <span data-status-line>${escapeHtml(getSessionStatusLine())}</span>
        </div>
        <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:10px;align-items:center;">
          ${
            apkAvailable
              ? `<a class="btn btn-primary" style="text-decoration:none;" href="/downloads/kidguard-voice.apk" download="kidguard-voice.apk">${escapeHtml(dict.apkDownloadBtn)}</a>`
              : `<div class="notice-banner info" data-apk-fallback style="flex:1;">${escapeHtml(dict.apkNotBuiltNotice)}</div>`
          }
          <a class="btn btn-outline" style="text-decoration:none;" href="/downloads/BUILD_APK.txt" target="_blank" rel="noopener">
            ${escapeHtml(dict.apkGuideBtn)}
          </a>
        </div>
      </div>

      <div class="card">
        <h2 class="card-title">${escapeHtml(dict.demoScriptHeading)}</h2>
        <div style="display:flex;flex-direction:column;gap:8px;">
          ${demoCommands
            .map(
              (c) => `
              <button type="button" class="btn example-cmd-btn" data-action="run-example" data-cmd="${escapeHtml(c.text)}">
                ${escapeHtml(c.label)} · "${escapeHtml(c.text)}"
              </button>
            `
            )
            .join('')}
        </div>
      </div>
    </aside>
  `;
}

function renderPinModal(dict) {
  if (!pinModal) return '';
  const isSetup = pinModal.mode === 'setup';
  const lockedLeft =
    session.pinLockedUntilMs > Date.now()
      ? Math.ceil((session.pinLockedUntilMs - Date.now()) / 1000)
      : 0;
  const digits = pinModal.input || '';

  return `
    <div class="modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="pin-modal-heading">
      <div class="modal-card">
        <h2 id="pin-modal-heading" class="card-title">
          ${escapeHtml(isSetup ? dict.pinSetupTitle : dict.pinModalTitle)}
        </h2>
        <p style="margin:0;font-size:1rem;color:var(--text-muted);">
          ${escapeHtml(dict[pinModal.reasonKey] || dict.pinModalReasonDefault)}
        </p>

        <div class="pin-dots" aria-label="${digits.length} of 4 digits entered">
          ${[0, 1, 2, 3].map((i) => `<span class="pin-dot ${i < digits.length ? 'filled' : ''}"></span>`).join('')}
        </div>

        ${
          lockedLeft > 0
            ? `<div class="notice-banner" data-pin-lock-msg>${escapeHtml(dict.pinLockedError(lockedLeft))}</div>`
            : pinModal.error
            ? `<div class="notice-banner">${escapeHtml(pinModal.error)}</div>`
            : ''
        }

        <div class="keypad-grid">
          ${['1', '2', '3', '4', '5', '6', '7', '8', '9', 'Clear', '0', '⌫']
            .map((key) => {
              const action = key === 'Clear' ? 'pin-clear' : key === '⌫' ? 'pin-back' : 'pin-digit';
              return `
                <button
                  type="button"
                  class="keypad-btn"
                  data-action="${action}"
                  data-digit="${escapeHtml(key)}"
                  ${lockedLeft > 0 ? 'disabled' : ''}
                >
                  ${escapeHtml(key)}
                </button>
              `;
            })
            .join('')}
        </div>

        <div class="action-grid-2">
          ${
            !isSetup
              ? `<button type="button" class="btn btn-outline" data-action="pin-cancel">${escapeHtml(dict.btnCancel)}</button>`
              : '<span></span>'
          }
          <button
            type="button"
            class="btn btn-teal"
            data-action="pin-submit"
            ${digits.length !== 4 || lockedLeft > 0 ? 'disabled' : ''}
          >
            ${escapeHtml(isSetup ? dict.pinSaveBtn : dict.btnVerify)}
          </button>
        </div>

        ${
          !isSetup
            ? `
              <button type="button" class="btn btn-outline btn-full" data-action="pin-forgot" style="font-size:1rem;">
                ${escapeHtml(pinModal.resetConfirm ? dict.pinResetConfirmPrompt : dict.pinForgotBtn)}
              </button>
            `
            : ''
        }
      </div>
    </div>
  `;
}

function renderIOSModal(dict) {
  if (!iosGuideOpen) return '';
  return `
    <div class="modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="ios-modal-heading">
      <div class="modal-card">
        <h2 id="ios-modal-heading" class="card-title">${escapeHtml(dict.iosInstallTitle)}</h2>
        <p style="margin:0;color:var(--text-muted);">${escapeHtml(dict.iosInstallSteps)}</p>
        <button type="button" class="btn btn-primary btn-full" data-action="close-ios-guide">${escapeHtml(dict.btnClose)}</button>
      </div>
    </div>
  `;
}

function render() {
  const dict = t();
  const scrollContainer = document.querySelector('.phone-scroll-area');
  const savedScroll = scrollContainer ? scrollContainer.scrollTop : 0;

  const installBtnHtml = !isStandalone
    ? deferredInstallPrompt
      ? `<button type="button" class="install-btn" data-action="install-pwa">${renderIcons('download')}<span>${escapeHtml(dict.installApp)}</span></button>`
      : isIOS
      ? `<button type="button" class="install-btn" data-action="open-ios-guide">${renderIcons('download')}<span>${escapeHtml(dict.installIOS)}</span></button>`
      : ''
    : '';

  appRoot.innerHTML = `
    <div class="workspace-grid">
      <div class="phone-frame" data-session-phase="${escapeHtml(session.phase)}">
        <div class="android-status-bar" aria-hidden="true">
          <span>KidGuard</span>
          <span>${isOnline ? 'On-Device' : 'Offline'}</span>
        </div>

        <header class="top-bar">
          <div class="brand-mark">
            ${renderIcons('shield')}
            <span>${escapeHtml(dict.appName)}</span>
          </div>

          <div class="top-actions">
            <label for="lang-select" style="position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0,0,0,0);">${escapeHtml(dict.langLabel)}</label>
            <select id="lang-select" class="lang-select" data-select="language" aria-label="${escapeHtml(dict.langLabel)}">
              <option value="auto" ${appState.languageMode === 'auto' ? 'selected' : ''}>${escapeHtml(LANG_LABELS.auto)}</option>
              ${SUPPORTED_LANGS.map(
                (l) => `<option value="${l}" ${appState.languageMode === l ? 'selected' : ''}>${escapeHtml(LANG_LABELS[l])}</option>`
              ).join('')}
            </select>
            ${installBtnHtml}
          </div>
        </header>

        <div class="phone-scroll-area">
          <main class="phone-content">
            ${
              activeTab === 'parent'
                ? renderParentTab(dict)
                : activeTab === 'child'
                ? renderChildTab(dict)
                : renderSettingsTab(dict)
            }
          </main>
        </div>

        <nav class="bottom-nav" aria-label="Main Tabs">
          <button
            type="button"
            class="nav-tab ${activeTab === 'parent' ? 'active' : ''}"
            data-action="switch-tab"
            data-tab="parent"
            aria-current="${activeTab === 'parent' ? 'page' : 'false'}"
          >
            ${renderIcons('parent')}
            <span>${escapeHtml(dict.tabs.parent)}</span>
          </button>
          <button
            type="button"
            class="nav-tab ${activeTab === 'child' ? 'active' : ''}"
            data-action="switch-tab"
            data-tab="child"
            aria-current="${activeTab === 'child' ? 'page' : 'false'}"
          >
            ${renderIcons('child')}
            <span>${escapeHtml(dict.tabs.child)}</span>
          </button>
          <button
            type="button"
            class="nav-tab ${activeTab === 'settings' ? 'active' : ''}"
            data-action="switch-tab"
            data-tab="settings"
            aria-current="${activeTab === 'settings' ? 'page' : 'false'}"
          >
            ${renderIcons('settings')}
            <span>${escapeHtml(dict.tabs.settings)}</span>
          </button>
        </nav>
      </div>

      ${renderDesktopCompanion(dict)}
    </div>

    ${renderPinModal(dict)}
    ${renderIOSModal(dict)}
  `;

  const nextScrollContainer = document.querySelector('.phone-scroll-area');
  if (nextScrollContainer && savedScroll > 0) {
    nextScrollContainer.scrollTop = savedScroll;
  }
}

// --- Event Delegation ---
async function submitPinInput() {
  if (!pinModal || pinModal.input.length !== 4) return;
  const dict = t();

  if (pinModal.mode === 'setup') {
    appState.pinHash = await hashPin(pinModal.input);
    persist();
    const cb = pinModal.onSuccess;
    pinModal = null;
    cb?.();
    render();
    return;
  }

  const isCorrect = await verifyPin(pinModal.input, appState.pinHash);
  const res = recordPinResult(session, isCorrect, Date.now());
  session = res.state;

  if (res.allowed) {
    const cb = pinModal.onSuccess;
    pinModal = null;
    cb?.();
    render();
  } else if (res.lockedRemainingSeconds > 0) {
    pinModal.input = '';
    pinModal.error = dict.pinLockedError(res.lockedRemainingSeconds);
    render();
  } else {
    pinModal.input = '';
    pinModal.error = dict.pinWrongError(res.attemptsLeft);
    render();
  }
}

appRoot.addEventListener('click', async (e) => {
  const btn = e.target.closest('[data-action]');
  if (!btn) return;
  const action = btn.dataset.action;
  const lang = activeLang();
  const dict = getStrings(lang);

  switch (action) {
    case 'switch-tab': {
      activeTab = btn.dataset.tab || 'parent';
      render();
      break;
    }
    case 'open-parent-tab': {
      activeTab = 'parent';
      render();
      break;
    }
    case 'toggle-mic': {
      startVoiceListening();
      break;
    }
    case 'run-example': {
      const cmd = btn.dataset.cmd || '';
      liveTranscript = cmd;
      activeTab = 'parent';
      handleParentCommand(cmd, 0.95);
      break;
    }
    case 'echo-yes': {
      if (pendingEchoConfirmation) {
        const pending = pendingEchoConfirmation;
        pendingEchoConfirmation = null;
        executeIntent(pending.intent, pending.number, pending.lang);
      }
      break;
    }
    case 'echo-no': {
      pendingEchoConfirmation = null;
      replyAndSpeak(dict.echoCancelled, lang);
      break;
    }
    case 'child-req-yes': {
      executeIntent('YES', null, lang);
      break;
    }
    case 'child-req-no': {
      executeIntent('NO', null, lang);
      break;
    }
    case 'approve-continue': {
      handleContinueAction(null, lang);
      break;
    }
    case 'extend-mins': {
      const mins = parseInt(btn.dataset.mins, 10);
      handleContinueAction(mins, lang);
      break;
    }
    case 'approve-break': {
      handleBreakAction(lang);
      break;
    }
    case 'approve-stop': {
      handleStopAction(lang);
      break;
    }
    case 'set-timer-preset': {
      const mins = parseInt(btn.dataset.mins, 10);
      applyTimerChange(mins, lang);
      break;
    }
    case 'set-break-preset': {
      const mins = parseInt(btn.dataset.mins, 10);
      applyBreakLengthChange(mins, lang);
      break;
    }
    case 'set-ext-preset': {
      const mins = parseInt(btn.dataset.mins, 10);
      const commit = () => {
        session = clearRestartPinRequirement(session);
        pushUndo(`${appState.extensionMinutes}m extension`);
        appState.extensionMinutes = mins;
        persist();
        render();
      };
      if (needsParentPinForSettings()) {
        requirePin('pinModalReasonEdit', commit);
      } else {
        commit();
      }
      break;
    }
    case 'start-session': {
      if (!isTimerMinutesValid(appState.timerMinutes)) {
        replyAndSpeak(dict.rangeError, lang);
        return;
      }
      const launchSession = () => {
        session = startSession(session, appState.timerMinutes, appState.maxExtensions);
        activeTab = 'child';
        render();
      };
      if (session.requiresPinToRestart) {
        requirePin('pinModalReasonRestart', launchSession);
      } else {
        launchSession();
      }
      break;
    }
    case 'child-ask-five': {
      session = { ...session, pendingChildRequest: true };
      activeTab = 'parent';
      replyAndSpeak(dict.childRequestSpoken, lang, { autoListen: true });
      break;
    }
    case 'toggle-yt-embed': {
      youtubeEmbedActive = !youtubeEmbedActive;
      render();
      break;
    }
    case 'fast-forward-10': {
      const res = fastForwardMinutes(session, 10);
      session = res.state;
      if (res.events.length > 0) {
        onSessionEvents(res.events);
      }
      render();
      break;
    }
    case 'test-voice': {
      replyAndSpeak(dict.testVoiceSample, lang, { skipSaveRepeat: true });
      break;
    }
    case 'enroll-voice': {
      voiceEnrollProgress = 0;
      voiceEnrollStatus = '';
      render();
      try {
        const profile = await captureVoiceProfile(3000, (pct) => {
          voiceEnrollProgress = pct;
          render();
        });
        appState.voiceProfile = profile;
        persist();
        voiceEnrollProgress = null;
        voiceEnrollStatus = dict.voiceprintEnrolled(profile.pitchHz);
        render();
      } catch (err) {
        voiceEnrollProgress = null;
        voiceEnrollStatus = err instanceof Error ? err.message : 'Microphone unavailable for voice enrollment.';
        render();
      }
      break;
    }
    case 'clear-voice': {
      appState.voiceProfile = null;
      voiceEnrollStatus = '';
      persist();
      render();
      break;
    }
    case 'verify-voice-experimental': {
      voiceEnrollStatus = dict.voiceprintRecording;
      render();
      try {
        const live = await captureVoiceProfile(2500);
        const result = evaluateParentVoiceMatch(live, appState.voiceProfile);
        if (result.matched) {
          voiceEnrollStatus = `Matched parent profile (~${Math.round(live.pitchHz)} Hz).`;
          render();
        } else {
          voiceEnrollStatus = dict.voiceprintMismatch;
          replyAndSpeak(dict.voiceprintMismatch, lang);
          requirePin('pinModalReasonDefault', () => {
            voiceEnrollStatus = 'PIN verified.';
            render();
          });
        }
      } catch {
        voiceEnrollStatus = dict.voiceprintMismatch;
        replyAndSpeak(dict.voiceprintMismatch, lang);
        requirePin('pinModalReasonDefault', () => render());
      }
      break;
    }
    case 'set-max-ext': {
      const val = parseInt(btn.dataset.val, 10);
      if (val >= 1 && val <= 3) {
        const commit = () => {
          session = clearRestartPinRequirement(session);
          appState.maxExtensions = val;
          session = { ...session, maxExtensions: val };
          persist();
          render();
        };
        if (needsParentPinForSettings()) {
          requirePin('pinModalReasonEdit', commit);
        } else {
          commit();
        }
      }
      break;
    }
    case 'set-demo-speed': {
      const spd = parseInt(btn.dataset.speed, 10);
      if ([1, 10, 60].includes(spd)) {
        appState.demoSpeed = spd;
        persist();
        render();
      }
      break;
    }
    case 'reset-app': {
      requirePin('pinModalReasonReset', () => {
        appState = resetAppState();
        session = createSessionState({ maxExtensions: appState.maxExtensions });
        lastReplyText = '';
        liveTranscript = '';
        openPinSetupModal();
      });
      break;
    }
    case 'pin-digit': {
      if (pinModal && pinModal.input.length < 4) {
        pinModal.input += btn.dataset.digit;
        pinModal.error = '';
        render();
      }
      break;
    }
    case 'pin-back': {
      if (pinModal && pinModal.input.length > 0) {
        pinModal.input = pinModal.input.slice(0, -1);
        render();
      }
      break;
    }
    case 'pin-clear': {
      if (pinModal) {
        pinModal.input = '';
        pinModal.error = '';
        render();
      }
      break;
    }
    case 'pin-submit': {
      await submitPinInput();
      break;
    }
    case 'pin-cancel': {
      pinModal = null;
      render();
      break;
    }
    case 'pin-forgot': {
      if (!pinModal) return;
      if (!pinModal.resetConfirm) {
        pinModal.resetConfirm = true;
        render();
      } else {
        appState = resetAppState();
        session = createSessionState({ maxExtensions: appState.maxExtensions });
        lastReplyText = '';
        liveTranscript = '';
        openPinSetupModal();
      }
      break;
    }
    case 'install-pwa': {
      if (deferredInstallPrompt) {
        await deferredInstallPrompt.prompt();
        const choice = await deferredInstallPrompt.userChoice;
        if (choice.outcome === 'accepted') {
          isStandalone = true;
          deferredInstallPrompt = null;
        }
        render();
      }
      break;
    }
    case 'open-ios-guide': {
      iosGuideOpen = true;
      render();
      break;
    }
    case 'close-ios-guide': {
      iosGuideOpen = false;
      render();
      break;
    }
  }
});

appRoot.addEventListener('change', (e) => {
  const target = e.target;
  if (target.matches('[data-select="language"]')) {
    const val = target.value;
    appState.languageMode = val;
    if (val !== 'auto') {
      appState.preferredLang = val;
      detectedLangBanner = '';
    }
    pendingEchoConfirmation = null;
    liveTranscript = '';
    persist();
    stopSpeaking();
    const newLang = activeLang();
    const newDict = getStrings(newLang);
    replyAndSpeak(newDict.initialReply, newLang, { autoListen: false });
  } else if (target.matches('[data-select="voice"]')) {
    const lang = activeLang();
    appState.voiceURIByLang[lang] = target.value;
    persist();
    render();
  } else if (target.matches('[data-input="speech-rate"]')) {
    appState.speechRate = parseFloat(target.value) || 1.0;
    persist();
    render();
  } else if (target.matches('[data-input="youtube-url"]')) {
    appState.youtubeUrl = target.value.trim();
    persist();
  } else if (target.matches('[data-check="auto-restart"]')) {
    appState.autoRestartAfterBreak = Boolean(target.checked);
    persist();
    render();
  } else if (target.matches('[data-check="simulate-noise"]')) {
    appState.simulateNoisyInput = Boolean(target.checked);
    persist();
    render();
  }
});

appRoot.addEventListener('submit', (e) => {
  e.preventDefault();
  const form = e.target;
  const lang = activeLang();

  if (form.matches('[data-form="text-command"]')) {
    const input = form.querySelector('input[name="command"]');
    const val = (input?.value || '').trim();
    if (!val) return;
    liveTranscript = val;
    if (input) input.value = '';
    handleParentCommand(val, 0.95);
  } else if (form.matches('[data-form="custom-timer"]')) {
    const input = form.querySelector('input[name="customMins"]');
    const mins = parseInt(input?.value || '', 10);
    applyTimerChange(mins, lang);
  }
});

// Keyboard support for PIN modal
window.addEventListener('keydown', (e) => {
  if (!pinModal) return;
  if (session.pinLockedUntilMs > Date.now()) return;
  if (/^[0-9]$/.test(e.key) && pinModal.input.length < 4) {
    pinModal.input += e.key;
    pinModal.error = '';
    render();
  } else if (e.key === 'Backspace' && pinModal.input.length > 0) {
    pinModal.input = pinModal.input.slice(0, -1);
    render();
  } else if (e.key === 'Enter' && pinModal.input.length === 4) {
    submitPinInput();
  }
});

// Voices loaded async in Chromium
if (isSpeechSynthesisSupported() && 'onvoiceschanged' in window.speechSynthesis) {
  window.speechSynthesis.onvoiceschanged = () => {
    if (activeTab === 'settings' || activeTab === 'parent') {
      render();
    }
  };
}

// Online/Offline & PWA events
window.addEventListener('online', () => {
  isOnline = true;
  render();
});
window.addEventListener('offline', () => {
  isOnline = false;
  render();
});
window.addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault();
  deferredInstallPrompt = e;
  render();
});
window.addEventListener('appinstalled', () => {
  isStandalone = true;
  deferredInstallPrompt = null;
  render();
});

// Register Service Worker safely
if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register('/sw.js').then((reg) => {
      reg.update().catch(() => {});
    }).catch(() => {});
  });
}

// Check if a real built APK exists in downloads/kidguard-voice.apk (verified via PK ZIP header)
if (typeof window !== 'undefined' && typeof fetch === 'function') {
  fetch('/downloads/kidguard-voice.apk', {
    method: 'GET',
    headers: { Range: 'bytes=0-3' }
  })
    .then(async (res) => {
      if (!res.ok) return false;
      const ct = (res.headers.get('content-type') || '').toLowerCase();
      if (ct.includes('text/html')) return false;
      const buf = new Uint8Array(await res.arrayBuffer());
      return buf.length >= 2 && buf[0] === 0x50 && buf[1] === 0x4b;
    })
    .then((ok) => {
      if (ok) {
        apkAvailable = true;
        render();
      }
    })
    .catch(() => {});
}

// Initial boot
if (!appState.pinHash) {
  openPinSetupModal();
} else {
  render();
}

requestAnimationFrame(animationLoop);
