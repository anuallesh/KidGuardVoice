/**
 * Web Speech API wrapper (SpeechRecognition + speechSynthesis).
 * Handles 1.5s silence-after-speech stop, 8s total silence timeout,
 * language-filtered voice selection, Auto-mode single retry in next language,
 * and speak-then-auto-listen orchestration.
 */

import { detectLanguageFromTranscript } from './intents.js';
import { SUPPORTED_LANGS } from './i18n.js';

export function isSpeechRecognitionSupported() {
  if (typeof window === 'undefined') return false;
  return Boolean(window.SpeechRecognition || window.webkitSpeechRecognition);
}

export function isSpeechSynthesisSupported() {
  if (typeof window === 'undefined') return false;
  return 'speechSynthesis' in window && typeof window.SpeechSynthesisUtterance !== 'undefined';
}

export function getVoicesForLang(lang) {
  if (!isSpeechSynthesisSupported()) return [];
  const voices = window.speechSynthesis.getVoices() || [];
  const prefix = (lang || 'en-IN').split('-')[0].toLowerCase();
  const exact = voices.filter((v) => v.lang && v.lang.toLowerCase() === lang.toLowerCase());
  const prefixMatches = voices.filter(
    (v) => v.lang && v.lang.toLowerCase().startsWith(prefix) && !exact.includes(v)
  );
  return [...exact, ...prefixMatches];
}

export function speakText(text, { lang = 'en-IN', voiceURI = '', rate = 1.0 } = {}) {
  return new Promise((resolve) => {
    if (!text || !isSpeechSynthesisSupported()) {
      resolve(false);
      return;
    }

    try {
      window.speechSynthesis.cancel();
      const utterance = new window.SpeechSynthesisUtterance(text);
      utterance.lang = lang;
      utterance.rate = Math.min(1.6, Math.max(0.6, Number(rate) || 1.0));

      const allVoices = window.speechSynthesis.getVoices() || [];
      const available = getVoicesForLang(lang);
      if (allVoices.length > 0 && available.length === 0) {
        // No TTS voice installed for this language (common for te-IN); return immediately so UI stays responsive
        resolve(false);
        return;
      }

      if (voiceURI) {
        const chosen = available.find((v) => v.voiceURI === voiceURI);
        if (chosen) utterance.voice = chosen;
      } else if (available.length > 0) {
        utterance.voice = available[0];
      }

      let finished = false;
      let started = false;
      const done = (ok) => {
        if (finished) return;
        finished = true;
        clearTimeout(startGuard);
        clearTimeout(safetyTimer);
        resolve(ok);
      };

      // If browser TTS does not start within 1.2s (e.g. missing te-IN voice pack), release UI immediately
      const startGuard = setTimeout(() => {
        if (!started) done(false);
      }, 1200);

      // Safety timeout in case mobile browser stalls speechSynthesis.onend after starting
      const safetyMs = Math.max(2500, Math.min(12000, text.length * 95));
      const safetyTimer = setTimeout(() => done(true), safetyMs);

      utterance.onstart = () => {
        started = true;
      };
      utterance.onend = () => done(true);
      utterance.onerror = () => done(false);

      window.speechSynthesis.speak(utterance);
    } catch {
      resolve(false);
    }
  });
}

export function stopSpeaking() {
  if (isSpeechSynthesisSupported()) {
    try {
      window.speechSynthesis.cancel();
    } catch {
      // Ignore
    }
  }
}

export class VoiceController {
  constructor(callbacks = {}) {
    this.callbacks = callbacks;
    this.recognition = null;
    this.isListening = false;
    this.silenceTimer = null;
    this.maxTimer = null;
    this.autoRetryUsed = false;
    this.abortedByUser = false;
  }

  stopListening() {
    this.abortedByUser = true;
    this._clearTimers();
    if (this.recognition) {
      try {
        this.recognition.stop();
      } catch {
        // Ignore
      }
      this.recognition = null;
    }
    this.isListening = false;
    this.callbacks.onListeningChange?.(false);
  }

  _clearTimers() {
    if (this.silenceTimer) {
      clearTimeout(this.silenceTimer);
      this.silenceTimer = null;
    }
    if (this.maxTimer) {
      clearTimeout(this.maxTimer);
      this.maxTimer = null;
    }
  }

  /**
   * Starts speech recognition for up to 8s, stopping 1.5s after speech pauses.
   * In Auto mode, if transcript looks Latin-script and matches no keyword list,
   * retries once in the next language.
   */
  listenOnce({
    languageMode = 'auto',
    preferredLang = 'en-IN',
    simulateNoisy = false,
    isAutoRetry = false,
    triedLangs = [],
    isAutoListen = false
  } = {}) {
    if (!isSpeechRecognitionSupported()) {
      this.callbacks.onUnsupported?.();
      return;
    }

    // Cancel any active TTS so mic does not record our own prompt
    stopSpeaking();
    this._clearTimers();
    if (this.recognition) {
      try {
        this.recognition.abort();
      } catch {
        // Ignore
      }
    }

    const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
    const rec = new SpeechRec();
    const activeRecLang =
      languageMode === 'auto'
        ? isAutoRetry
          ? triedLangs[triedLangs.length - 1] || 'hi-IN'
          : preferredLang || 'en-IN'
        : languageMode;

    rec.lang = activeRecLang;
    rec.interimResults = true;
    rec.continuous = true;
    rec.maxAlternatives = 1;

    this.recognition = rec;
    this.isListening = true;
    this.abortedByUser = false;
    this.callbacks.onListeningChange?.(true);

    let latestTranscript = '';
    let latestConfidence = 0.85;
    let hasReceivedSpeech = false;
    let settled = false;

    const finalize = (reason) => {
      if (settled) return;
      settled = true;
      this._clearTimers();
      this.isListening = false;
      this.callbacks.onListeningChange?.(false);

      try {
        rec.stop();
      } catch {
        // Ignore
      }
      this.recognition = null;

      if (this.abortedByUser) return;

      const trimmed = latestTranscript.trim();
      if (!trimmed) {
        this.callbacks.onSilenceTimeout?.({ isAutoListen });
        return;
      }

      const finalConfidence = simulateNoisy ? 0.4 : latestConfidence;

      // Auto-mode language detection & single retry on unmatched Latin script
      if (languageMode === 'auto') {
        const detection = detectLanguageFromTranscript(trimmed, activeRecLang);
        if (detection.isLatinUnmatched && !isAutoRetry) {
          const nextTried = [...triedLangs, activeRecLang];
          const nextLang = SUPPORTED_LANGS.find((l) => !nextTried.includes(l)) || 'hi-IN';
          this.listenOnce({
            languageMode,
            preferredLang: nextLang,
            simulateNoisy,
            isAutoRetry: true,
            triedLangs: [...nextTried, nextLang]
          });
          return;
        }
        this.callbacks.onResult?.({
          transcript: trimmed,
          confidence: finalConfidence,
          detectedLang: detection.lang,
          reason
        });
        return;
      }

      this.callbacks.onResult?.({
        transcript: trimmed,
        confidence: finalConfidence,
        detectedLang: languageMode,
        reason
      });
    };

    // 8-second hard cap
    this.maxTimer = setTimeout(() => finalize('max-duration'), 8000);

    rec.onresult = (event) => {
      let combined = '';
      let confSum = 0;
      let confCount = 0;

      for (let i = 0; i < event.results.length; i++) {
        const res = event.results[i];
        combined += res[0].transcript + ' ';
        if (typeof res[0].confidence === 'number' && res[0].confidence > 0) {
          confSum += res[0].confidence;
          confCount++;
        }
      }

      latestTranscript = combined.trim();
      if (confCount > 0) {
        latestConfidence = confSum / confCount;
      }
      hasReceivedSpeech = true;
      this.callbacks.onInterim?.(latestTranscript);

      // Stop 1.5s after silence following speech
      if (this.silenceTimer) clearTimeout(this.silenceTimer);
      this.silenceTimer = setTimeout(() => finalize('silence-after-speech'), 1500);
    };

    rec.onerror = (event) => {
      if (settled) return;
      if (event.error === 'not-allowed' || event.error === 'service-not-allowed' || event.error === 'audio-capture') {
        settled = true;
        this._clearTimers();
        this.isListening = false;
        this.callbacks.onListeningChange?.(false);
        this.callbacks.onPermissionDenied?.(event.error);
        return;
      }
      if (event.error === 'no-speech' && !hasReceivedSpeech) {
        finalize('no-speech');
        return;
      }
      if (event.error === 'aborted') {
        return;
      }
      if (event.error === 'language-not-supported' && activeRecLang !== 'en-IN') {
        settled = true;
        this._clearTimers();
        this.isListening = false;
        this.recognition = null;
        this.listenOnce({
          languageMode: 'en-IN',
          preferredLang: 'en-IN',
          simulateNoisy,
          isAutoRetry: true,
          triedLangs: [activeRecLang, 'en-IN'],
          isAutoListen
        });
        return;
      }
      if (!hasReceivedSpeech && event.error === 'network') {
        settled = true;
        this._clearTimers();
        this.isListening = false;
        this.callbacks.onListeningChange?.(false);
        this.callbacks.onPermissionDenied?.('network');
        return;
      }
      finalize('error');
    };

    rec.onend = () => {
      if (!settled && !this.abortedByUser) {
        finalize('ended');
      }
    };

    try {
      rec.start();
    } catch {
      this._clearTimers();
      this.isListening = false;
      this.callbacks.onListeningChange?.(false);
      this.callbacks.onUnsupported?.();
    }
  }
}
