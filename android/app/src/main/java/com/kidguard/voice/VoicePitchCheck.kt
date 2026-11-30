package com.kidguard.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Experimental Parent Voice Pitch Heuristic (autocorrelation fundamental frequency estimator).
 * Labelled clearly in UI: "Experimental: not a security guarantee".
 * The 4-digit SHA-256 PIN remains the real authentication lock.
 */
object VoicePitchCheck {

    fun estimatePitchFromPcm16(pcmBytes: ByteArray, sampleRate: Int = 16000): Float? {
        if (pcmBytes.size < 1024) return null
        val sampleCount = pcmBytes.size / 2
        val floatSamples = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            val s = (hi shl 8) or lo
            floatSamples[i] = s / 32768f
        }
        return estimatePitchHz(floatSamples, sampleRate)
    }

    fun estimatePitchHz(samples: FloatArray, sampleRate: Int = 16000): Float? {
        if (samples.isEmpty()) return null
        var sumSq = 0.0
        for (v in samples) {
            sumSq += v * v
        }
        val rms = sqrt(sumSq / samples.size)
        if (rms < 0.012) return null

        val minLag = floor(sampleRate / 450.0).toInt().coerceAtLeast(1)
        val maxLag = minOf(floor(sampleRate / 70.0).toInt(), samples.size / 2)
        if (maxLag <= minLag) return null

        var bestLag = -1
        var bestCorr = 0.0

        for (lag in minLag..maxLag) {
            var corr = 0.0
            var normA = 0.0
            var normB = 0.0
            val limit = samples.size - lag
            for (i in 0 until limit) {
                val a = samples[i].toDouble()
                val b = samples[i + lag].toDouble()
                corr += a * b
                normA += a * a
                normB += b * b
            }
            val denom = sqrt(normA * normB)
            val normalized = if (denom > 0.0) corr / denom else 0.0
            if (normalized > bestCorr) {
                bestCorr = normalized
                bestLag = lag
            }
        }

        if (bestCorr < 0.35 || bestLag <= 0) return null
        return (sampleRate.toDouble() / bestLag).toFloat()
    }

    /**
     * Heuristic matching `voiceprint.js`:
     * Flags voice as likely child speech when fundamental frequency exceeds typical adult range
     * relative to enrolled parent pitch (or > 255 Hz uncalibrated child pitch floor).
     */
    fun isLikelyChildVoice(measuredPitchHz: Float?, parentBaselineHz: Float?): Boolean {
        if (measuredPitchHz == null || measuredPitchHz <= 0f) return false
        if (parentBaselineHz != null && parentBaselineHz > 0f) {
            if (measuredPitchHz > 240f && parentBaselineHz < 215f) return true
            val ratio = (measuredPitchHz - parentBaselineHz) / maxOf(80f, parentBaselineHz)
            if (ratio > 0.40f && measuredPitchHz > 230f) return true
            return false
        }
        return measuredPitchHz > 255f
    }

    @SuppressLint("MissingPermission")
    fun captureParentBaselinePitchHz(durationMs: Long = 2800L): Float? {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf
            )
        } catch (_: Exception) {
            return null
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return null
        }

        val frameShorts = ShortArray(2048)
        val pitches = mutableListOf<Float>()
        val started = System.currentTimeMillis()

        return try {
            recorder.startRecording()
            while (System.currentTimeMillis() - started < durationMs) {
                val read = recorder.read(frameShorts, 0, frameShorts.size)
                if (read > 512) {
                    val floats = FloatArray(read) { idx -> frameShorts[idx] / 32768f }
                    estimatePitchHz(floats, sampleRate)?.let { p ->
                        pitches.add(p)
                    }
                }
            }
            if (pitches.size >= 3) pitches.average().toFloat() else null
        } catch (_: Exception) {
            null
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
        }
    }
}
