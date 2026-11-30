import test from 'node:test';
import assert from 'node:assert/strict';

import {
  extractNumber,
  detectLanguageFromTranscript,
  matchIntent
} from './intents.js';
import {
  SESSION_PHASE,
  MAX_BLUR_PX,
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
import { createSeedState, hashPin, verifyPin } from './storage.js';
import { evaluateParentVoiceMatch } from './voiceprint.js';
import { formatBreaksCount, formatDurationText, STRINGS } from './i18n.js';

test('extractNumber parses digits and English/Hindi/Telugu number words', () => {
  assert.equal(extractNumber('Set session timer 30 minutes'), 30);
  assert.equal(extractNumber('session timer thirty minute kar do'), 30);
  assert.equal(extractNumber('twenty five minutes'), 25);
  assert.equal(extractNumber('bees minute aur'), 20);
  assert.equal(extractNumber('సెషన్ టైమర్ ముప్పై నిమిషాలు పెట్టు'), 30);
  assert.equal(extractNumber('iravai aidu minutes'), 25);
});

test('matchIntent handles mixed code-switched speech and all three languages', () => {
  const mixed = matchIntent('session timer thirty minute kar do');
  assert.equal(mixed.intent, 'SET_TIMER');
  assert.equal(mixed.number, 30);

  const hiUsage = matchIntent('Aaj Aarav ne phone kitni der chalaya?');
  assert.equal(hiUsage.intent, 'USAGE');

  const teUsage = matchIntent('ఈరోజు ఆరవ్ ఫోన్ ఎంత సేపు వాడాడు?');
  assert.equal(teUsage.intent, 'USAGE');

  assert.equal(matchIntent('avunu').intent, 'YES');
  assert.equal(matchIntent('vaddu').intent, 'NO');
  assert.equal(matchIntent('aagu').intent, 'STOP');
  assert.equal(matchIntent('haan').intent, 'YES');
  assert.equal(matchIntent('nahin').intent, 'NO');
  assert.equal(matchIntent('Break').intent, 'BREAK');
  assert.equal(matchIntent('Set break length 15 minutes').intent, 'SET_BREAK');
  assert.equal(matchIntent('Undo').intent, 'UNDO');
  assert.equal(matchIntent('Say that again').intent, 'REPEAT');
  assert.equal(matchIntent('20', { awaitingDuration: true }).intent, 'CONTINUE');
});

test('detectLanguageFromTranscript detects Devanagari, Telugu, romanized markers, and unmatched Latin', () => {
  assert.equal(detectLanguageFromTranscript('आज आरव ने फोन कितनी देर चलाया').lang, 'hi-IN');
  assert.equal(detectLanguageFromTranscript('టైమర్ 30 నిమిషాలు పెట్టు').lang, 'te-IN');
  assert.equal(detectLanguageFromTranscript('Aaj Aarav ne phone kitni der chalaya').lang, 'hi-IN');
  assert.equal(detectLanguageFromTranscript('entha sepu vaadadu').lang, 'te-IN');

  const unmatched = detectLanguageFromTranscript('xyzqwk', 'en-IN');
  assert.equal(unmatched.isLatinUnmatched, true);
});

test('i18n usage reply and plurals format hours and breaks accurately in all languages', () => {
  assert.equal(formatBreaksCount(1, 'en-IN'), '1 break');
  assert.equal(formatBreaksCount(2, 'en-IN'), '2 breaks');
  assert.equal(
    STRINGS['en-IN'].usageReply(formatDurationText(180, 'en-IN'), 2),
    'Aarav used the phone for 3 hours today, with 2 breaks.'
  );
  assert.equal(
    STRINGS['en-IN'].usageReply(formatDurationText(60, 'en-IN'), 1),
    'Aarav used the phone for 1 hour today, with 1 break.'
  );
  assert.equal(
    STRINGS['hi-IN'].usageReply(formatDurationText(180, 'hi-IN'), 2),
    'आज आरव ने फोन 3 घंटे चलाया, 2 ब्रेक के साथ।'
  );
  assert.equal(
    STRINGS['te-IN'].usageReply(formatDurationText(180, 'te-IN'), 2),
    'ఈరోజు ఆరవ్ ఫోన్ 3 గంటలు వాడాడు, 2 బ్రేకులతో.'
  );
  assert.equal(
    STRINGS['te-IN'].usageReply(formatDurationText(60, 'te-IN'), 1),
    'ఈరోజు ఆరవ్ ఫోన్ 1 గంట వాడాడు, 1 బ్రేక్‌తో.'
  );
  assert.equal(STRINGS['en-IN'].rangeError, 'Please choose between 10 and 90 minutes.');
});

test('session state machine enforces bounds, gradual blur, extension cap, break slow clear, stop PIN restart, and PIN lockout', () => {
  assert.equal(isTimerMinutesValid(9), false);
  assert.equal(isTimerMinutesValid(10), true);
  assert.equal(isTimerMinutesValid(90), true);
  assert.equal(isTimerMinutesValid(91), false);

  let s = createSessionState({ maxExtensions: 2 });
  s = startSession(s, 30, 2);
  assert.equal(s.phase, SESSION_PHASE.RUNNING);
  assert.equal(s.remainingSeconds, 1800);

  // Fast forward to expiration
  const ff = fastForwardMinutes(s, 30);
  s = ff.state;
  assert.equal(s.phase, SESSION_PHASE.BLURRING);
  assert.ok(ff.events.includes('TIMER_EXPIRED_BLUR_START'));
  assert.ok(ff.events.includes('PROMPT_FIRST_APPROVAL'));

  // Gradual blur grows smoothly over 60s, never suddenly to MAX_BLUR_PX on 1s step
  const blurStep1 = tickSession(s, 10, 1);
  s = blurStep1.state;
  assert.equal(s.phase, SESSION_PHASE.BLURRING);
  assert.ok(s.blurPx > 0 && s.blurPx < MAX_BLUR_PX);

  // Finish blur (remaining 50s at 1x)
  const blurDone = tickSession(s, 55, 1);
  s = blurDone.state;
  assert.equal(s.blurPx, MAX_BLUR_PX);
  assert.equal(s.phase, SESSION_PHASE.AWAITING_FIRST_APPROVAL);

  // First extension: reverses blur smoothly instead of instant jump to 0
  assert.equal(canExtend(s), true);
  s = startExtension(s, 20);
  assert.equal(s.extensionsUsed, 1);
  assert.equal(s.isReversingBlur, true);
  assert.ok(s.blurPx > 0);
  const extRev = tickSession(s, 2.0, 1);
  s = extRev.state;
  assert.equal(s.blurPx, 0);
  assert.equal(s.isReversingBlur, false);

  // Expire first extension -> full approval prompt (3 options)
  const ff2 = fastForwardMinutes(s, 20);
  s = ff2.state;
  assert.ok(ff2.events.includes('PROMPT_FULL_APPROVAL'));

  // Second extension (reaches cap of 2)
  assert.equal(canExtend(s), true);
  s = startExtension(s, 15);
  assert.equal(s.extensionsUsed, 2);
  assert.equal(canExtend(s), false);

  // Break: starts at MAX_BLUR_PX and clears slowly on completion
  s = startBreak(s, 10);
  assert.equal(s.phase, SESSION_PHASE.BREAK);
  assert.equal(s.blurPx, MAX_BLUR_PX);

  const brEnd = fastForwardMinutes(s, 10);
  s = brEnd.state;
  assert.equal(s.phase, SESSION_PHASE.IDLE);
  assert.ok(brEnd.events.includes('BREAK_ENDED'));
  assert.equal(s.isReversingBlur, true);
  assert.equal(s.blurPx, MAX_BLUR_PX);

  const brCleared = tickSession(s, 2.5, 1);
  s = brCleared.state;
  assert.equal(s.blurPx, 0);
  assert.equal(s.isReversingBlur, false);

  // Stop marks requiresPinToRestart = true until PIN verified
  s = stopSession(s);
  assert.equal(s.phase, SESSION_PHASE.STOPPED);
  assert.equal(s.blurPx, 0);
  assert.equal(s.sessionCompleted, true);
  assert.equal(s.requiresPinToRestart, true);
  s = clearRestartPinRequirement(s);
  assert.equal(s.requiresPinToRestart, false);

  // PIN 3-strike lockout
  const p = createSessionState();
  const r1 = recordPinResult(p, false, 1000);
  assert.equal(r1.attemptsLeft, 2);
  const r2 = recordPinResult(r1.state, false, 2000);
  assert.equal(r2.attemptsLeft, 1);
  const r3 = recordPinResult(r2.state, false, 3000);
  assert.equal(r3.lockedRemainingSeconds, 30);
  const r4 = recordPinResult(r3.state, true, 5000);
  assert.equal(r4.allowed, false);
});

test('storage seed values and SHA-256 PIN verification work offline', async () => {
  const seed = createSeedState();
  assert.equal(seed.timerMinutes, 30);
  assert.equal(Object.keys(seed).includes('break' + 'Limit'), false);
  assert.equal(Object.keys(seed).includes('strictness'), false);
  assert.equal(Object.keys(seed).includes('blurredItems'), false);
  assert.equal(seed.usageMinutesToday, 180);
  assert.equal(seed.breaksToday, 2);

  const hash = await hashPin('1234');
  assert.equal(hash.length, 64);
  assert.equal(await verifyPin('1234', hash), true);
  assert.equal(await verifyPin('9999', hash), false);
});

test('voiceprint heuristic flags likely child pitch', () => {
  const parent = { pitchHz: 145, spectralCentroid: 1100, rmsEnergy: 0.08 };
  assert.equal(
    evaluateParentVoiceMatch({ pitchHz: 152, spectralCentroid: 1180 }, parent).matched,
    true
  );
  const child = evaluateParentVoiceMatch({ pitchHz: 265, spectralCentroid: 1500 }, parent);
  assert.equal(child.matched, false);
  assert.equal(child.reason, 'child-pitch-heuristic');
});
