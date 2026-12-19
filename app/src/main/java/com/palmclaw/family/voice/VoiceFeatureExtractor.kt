package com.palmclaw.family.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class VoiceFeatureMatrix(val frames: Int, val features: Int, val values: FloatArray)

/** Feature contract for the ONNX voice model: [frames * features] float matrix. */
interface VoiceFeatureExtractor {
    fun extract(samples: FloatArray): VoiceFeatureMatrix
}

/** Default slice: pass the raw 16 kHz waveform as a [1, N] tensor. */
object RawWaveformFeatureExtractor : VoiceFeatureExtractor {
    override fun extract(samples: FloatArray): VoiceFeatureMatrix =
        VoiceFeatureMatrix(frames = 1, features = samples.size, values = samples)
}

/**
 * Log-mel filterbank features for a WeSpeaker-style model: 25 ms window, 10 ms shift,
 * 512-point FFT, 80 mel bands (20 Hz..Nyquist). Pure Kotlin, deterministic and unit-testable.
 */
class VoiceFbankExtractor(
    private val sampleRate: Int = VoiceClip.SAMPLE_RATE_HZ,
    private val frameLengthMs: Int = 25,
    private val frameShiftMs: Int = 10,
    private val nMels: Int = 80,
    private val fftSize: Int = 512
) : VoiceFeatureExtractor {
    private val frameLength: Int = sampleRate * frameLengthMs / 1000
    private val frameShift: Int = sampleRate * frameShiftMs / 1000
    private val window: FloatArray = FloatArray(frameLength) { index ->
        (0.5 - 0.5 * cos(2.0 * PI * index / (frameLength - 1))).toFloat()
    }
    private val filters: Array<DoubleArray> = buildMelFilters()

    override fun extract(samples: FloatArray): VoiceFeatureMatrix {
        if (samples.size < frameLength) return VoiceFeatureMatrix(0, nMels, FloatArray(0))
        val frameCount = 1 + (samples.size - frameLength) / frameShift
        val out = FloatArray(frameCount * nMels)
        for (frame in 0 until frameCount) {
            val offset = frame * frameShift
            val re = DoubleArray(fftSize)
            val im = DoubleArray(fftSize)
            var previous = 0.0
            for (i in 0 until frameLength) {
                val current = samples[offset + i].toDouble()
                re[i] = (current - 0.97 * previous) * window[i]
                previous = current
            }
            fft(re, im)
            val power = DoubleArray(fftSize / 2 + 1) { re[it] * re[it] + im[it] * im[it] }
            for (mel in 0 until nMels) {
                val filter = filters[mel]
                var sum = 0.0
                for (bin in filter.indices) sum += filter[bin] * power[bin]
                out[frame * nMels + mel] = ln(max(sum, 1e-10)).toFloat()
            }
        }
        return VoiceFeatureMatrix(frameCount, nMels, out)
    }

    private fun buildMelFilters(): Array<DoubleArray> {
        val melMin = 2595.0 * log10(1.0 + 20.0 / 700.0)
        val melMax = 2595.0 * log10(1.0 + (sampleRate / 2.0) / 700.0)
        val points = DoubleArray(nMels + 2) { melMin + (melMax - melMin) * it / (nMels + 1) }
        val hz = DoubleArray(nMels + 2) { 700.0 * (10.0.pow(points[it] / 2595.0) - 1.0) }
        val bins = IntArray(nMels + 2) {
            floor((fftSize + 1) * hz[it] / sampleRate).toInt().coerceIn(0, fftSize / 2)
        }
        return Array(nMels) { mel ->
            val filter = DoubleArray(fftSize / 2 + 1)
            val left = bins[mel]
            val center = max(left + 1, bins[mel + 1])
            val right = max(center + 1, bins[mel + 2])
            for (bin in left until center) filter[bin] = (bin - left).toDouble() / (center - left)
            for (bin in center until right) filter[bin] = (right - bin).toDouble() / (right - center)
            filter
        }
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var length = 2
        while (length <= n) {
            val angle = -2.0 * PI / length
            val wLenCos = cos(angle)
            val wLenSin = sin(angle)
            var start = 0
            while (start < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until length / 2) {
                    val a = start + k
                    val b = a + length / 2
                    val vRe = re[b] * wRe - im[b] * wIm
                    val vIm = re[b] * wIm + im[b] * wRe
                    re[b] = re[a] - vRe
                    im[b] = im[a] - vIm
                    re[a] += vRe
                    im[a] += vIm
                    val nextRe = wRe * wLenCos - wIm * wLenSin
                    wIm = wRe * wLenSin + wIm * wLenCos
                    wRe = nextRe
                }
                start += length
            }
            length = length shl 1
        }
    }
}