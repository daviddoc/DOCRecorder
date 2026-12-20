package com.example.audio

import com.example.domain.DspConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

data class DspMeterResult(
    val rmsNormalized: Float,
    val peakNormalized: Float,
    val rmsDb: Float,
    val softClipped: Boolean
)

/**
 * Pure Kotlin studio-grade real-time PCM16 DSP processor:
 * - 2nd-order Butterworth High-Pass Biquad filter (70-120 Hz) per channel
 * - Software gain boost (0..+24 dB)
 * - Smooth tanh() soft-clipping limiter to prevent harsh digital distortion
 */
class RealTimeDsp(
    private val sampleRateHz: Int,
    private val channels: Int
) {
    private class BiquadState {
        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0
    }

    private val states = Array(channels.coerceAtLeast(1)) { BiquadState() }
    private var lastCutoffHz = -1f

    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0

    private fun updateHighPassCoefficients(cutoffHz: Float) {
        val clampedCutoff = cutoffHz.coerceIn(40f, (sampleRateHz * 0.4f))
        if (abs(clampedCutoff - lastCutoffHz) < 0.5f) return
        lastCutoffHz = clampedCutoff

        val w0 = 2.0 * PI * clampedCutoff / sampleRateHz.toDouble()
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val q = 0.7071067811865476 // Butterworth Q = 1 / sqrt(2)
        val alpha = sinW0 / (2.0 * q)

        val a0 = 1.0 + alpha
        b0 = ((1.0 + cosW0) / 2.0) / a0
        b1 = (-(1.0 + cosW0)) / a0
        b2 = ((1.0 + cosW0) / 2.0) / a0
        a1 = (-2.0 * cosW0) / a0
        a2 = (1.0 - alpha) / a0
    }

    fun processInPlace(samples: ShortArray, count: Int, config: DspConfig): DspMeterResult {
        if (count <= 0) {
            return DspMeterResult(0f, 0f, -60f, false)
        }

        if (config.highPassEnabled) {
            updateHighPassCoefficients(config.highPassCutoffHz)
        }

        val linearGain = 10.0.pow(config.gainDb.coerceIn(0f, 24f) / 20.0)
        var sumSquares = 0.0
        var peak = 0.0
        var clipped = false
        val chCount = channels.coerceAtLeast(1)

        for (i in 0 until count) {
            var x = samples[i].toDouble() / 32768.0

            if (config.highPassEnabled) {
                val st = states[i % chCount]
                val y = b0 * x + b1 * st.x1 + b2 * st.x2 - a1 * st.y1 - a2 * st.y2
                st.x2 = st.x1
                st.x1 = x
                st.y2 = st.y1
                st.y1 = y
                x = y
            }

            if (linearGain > 1.001) {
                x *= linearGain
            }

            if (config.softClipperEnabled && abs(x) > 0.85) {
                clipped = true
                // Smooth soft-clipping knee via hyperbolic tangent
                val sign = if (x >= 0.0) 1.0 else -1.0
                val excess = abs(x) - 0.85
                x = sign * (0.85 + 0.15 * tanh(excess / 0.15))
            }

            val finalSample = x.coerceIn(-1.0, 1.0)
            val absSample = abs(finalSample)
            if (absSample > peak) peak = absSample
            sumSquares += finalSample * finalSample

            val pcm = (finalSample * 32767.0).toInt().coerceIn(-32768, 32767)
            samples[i] = pcm.toShort()
        }

        val rms = sqrt(sumSquares / count.toDouble()).toFloat()
        val rmsDb = if (rms > 1e-6f) (20.0 * log10(rms.toDouble())).toFloat().coerceIn(-60f, 0f) else -60f
        // Map -55 dB..0 dB into visually responsive [0..1] bar height
        val normalizedRms = ((rmsDb + 55f) / 55f).coerceIn(0f, 1f)

        return DspMeterResult(
            rmsNormalized = normalizedRms,
            peakNormalized = peak.toFloat().coerceIn(0f, 1f),
            rmsDb = rmsDb,
            softClipped = clipped
        )
    }
}
