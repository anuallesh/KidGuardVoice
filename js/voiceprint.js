/**
 * Experimental Parent Voice Check via Web Audio API.
 * Computes average pitch (autocorrelation), spectral centroid, and RMS energy
 * over a 3-second local capture. Nothing leaves the browser.
 *
 * Labelled clearly in UI: "Experimental: not a security guarantee".
 * The 4-digit PIN remains the authoritative authentication lock.
 */

export function isWebAudioSupported() {
  if (typeof window === 'undefined') return false;
  return Boolean(
    (window.AudioContext || window.webkitAudioContext) &&
      navigator.mediaDevices &&
      navigator.mediaDevices.getUserMedia
  );
}

/**
 * Estimates fundamental frequency (Hz) from time-domain audio buffer using autocorrelation.
 * Returns null when frame energy is below noise floor or pitch is outside human speech (70-450 Hz).
 */
export function estimatePitchAutocorrelation(buffer, sampleRate) {
  const size = buffer.length;
  let rms = 0;
  for (let i = 0; i < size; i++) {
    rms += buffer[i] * buffer[i];
  }
  rms = Math.sqrt(rms / size);
  if (rms < 0.012) {
    return { pitchHz: null, rms };
  }

  const minLag = Math.floor(sampleRate / 450);
  const maxLag = Math.min(Math.floor(sampleRate / 70), Math.floor(size / 2));

  let bestLag = -1;
  let bestCorr = 0;

  for (let lag = minLag; lag <= maxLag; lag++) {
    let corr = 0;
    let normA = 0;
    let normB = 0;
    for (let i = 0; i < size - lag; i++) {
      const a = buffer[i];
      const b = buffer[i + lag];
      corr += a * b;
      normA += a * a;
      normB += b * b;
    }
    const denom = Math.sqrt(normA * normB);
    const normalizedCorr = denom > 0 ? corr / denom : 0;
    if (normalizedCorr > bestCorr) {
      bestCorr = normalizedCorr;
      bestLag = lag;
    }
  }

  if (bestCorr < 0.35 || bestLag <= 0) {
    return { pitchHz: null, rms };
  }
  return { pitchHz: sampleRate / bestLag, rms };
}

/**
 * Computes spectral centroid (Hz) from magnitude spectrum.
 */
export function computeSpectralCentroid(byteFreqData, sampleRate, fftSize) {
  let weightedSum = 0;
  let totalMag = 0;
  const binHz = sampleRate / fftSize;

  for (let i = 1; i < byteFreqData.length; i++) {
    const mag = byteFreqData[i];
    if (mag > 0) {
      weightedSum += i * binHz * mag;
      totalMag += mag;
    }
  }
  return totalMag > 0 ? weightedSum / totalMag : 0;
}

/**
 * Compares live voice features against stored parent profile + child-pitch heuristic.
 * Pure function so it can be unit-tested deterministically.
 */
export function evaluateParentVoiceMatch(liveFeatures, enrolledProfile) {
  if (!enrolledProfile || !liveFeatures || !liveFeatures.pitchHz) {
    return { matched: false, reason: 'insufficient-audio' };
  }

  // Rough child-pitch heuristic: typical child voice (6-13 yrs) > 235 Hz when parent baseline is lower
  if (liveFeatures.pitchHz > 240 && enrolledProfile.pitchHz < 215) {
    return { matched: false, reason: 'child-pitch-heuristic' };
  }

  const pitchRatio = Math.abs(liveFeatures.pitchHz - enrolledProfile.pitchHz) / Math.max(80, enrolledProfile.pitchHz);
  const centroidDiff = Math.abs(liveFeatures.spectralCentroid - enrolledProfile.spectralCentroid);

  if (pitchRatio > 0.32 || centroidDiff > 900) {
    return { matched: false, reason: 'profile-mismatch' };
  }

  return { matched: true, reason: 'matched' };
}

/**
 * Records `durationMs` (default 3000ms) from the microphone and extracts averaged voice features.
 */
export async function captureVoiceProfile(durationMs = 3000, onProgress) {
  if (!isWebAudioSupported()) {
    throw new Error('Web Audio API or microphone is not supported in this browser.');
  }

  const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
  const AudioCtx = window.AudioContext || window.webkitAudioContext;
  const ctx = new AudioCtx();
  const source = ctx.createMediaStreamSource(stream);
  const analyser = ctx.createAnalyser();
  analyser.fftSize = 2048;
  source.connect(analyser);

  const timeBuf = new Float32Array(analyser.fftSize);
  const freqBuf = new Uint8Array(analyser.frequencyBinCount);

  const pitches = [];
  const centroids = [];
  const energies = [];

  const started = performance.now();

  return new Promise((resolve, reject) => {
    const sampleInterval = setInterval(() => {
      const elapsed = performance.now() - started;
      const pct = Math.min(100, Math.round((elapsed / durationMs) * 100));
      onProgress?.(pct);

      analyser.getFloatTimeDomainData(timeBuf);
      analyser.getByteFrequencyData(freqBuf);

      const { pitchHz, rms } = estimatePitchAutocorrelation(timeBuf, ctx.sampleRate);
      if (pitchHz) {
        pitches.push(pitchHz);
        centroids.push(computeSpectralCentroid(freqBuf, ctx.sampleRate, analyser.fftSize));
      }
      energies.push(rms);

      if (elapsed >= durationMs) {
        clearInterval(sampleInterval);
        stream.getTracks().forEach((t) => t.stop());
        ctx.close().catch(() => {});

        if (pitches.length < 3) {
          reject(new Error('Could not detect clear speech. Please speak clearly for 3 seconds.'));
          return;
        }

        const avg = (arr) => arr.reduce((a, b) => a + b, 0) / arr.length;
        resolve({
          pitchHz: Number(avg(pitches).toFixed(1)),
          spectralCentroid: Number(avg(centroids).toFixed(1)),
          rmsEnergy: Number(avg(energies).toFixed(4)),
          enrolledAt: Date.now()
        });
      }
    }, 65);
  });
}
