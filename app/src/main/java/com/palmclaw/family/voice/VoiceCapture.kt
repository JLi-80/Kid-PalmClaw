package com.palmclaw.family.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Converts Android 16-bit little-endian PCM to the [-1, 1] float samples used by VoiceClip. */
object VoicePcmCodec {
    fun pcm16ToFloat(bytes: ByteArray): FloatArray {
        val count = bytes.size / 2
        return FloatArray(count) { index ->
            val low = bytes[index * 2].toInt() and 0xFF
            val high = bytes[index * 2 + 1].toInt()
            ((high shl 8) or low).toShort().toFloat() / 32768f
        }
    }

    fun floatToPcm16(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (index in samples.indices) {
            val value = (samples[index].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            out[index * 2] = (value.toInt() and 0xFF).toByte()
            out[index * 2 + 1] = (value.toInt() shr 8).toByte()
        }
        return out
    }
}

/** Leading/trailing silence trimmer used after a push-to-talk capture. */
object VoiceSilenceTrimmer {
    fun trim(
        samples: FloatArray,
        sampleRate: Int = VoiceClip.SAMPLE_RATE_HZ,
        frameMs: Int = 20,
        threshold: Float = 0.01f,
        padMs: Int = 100
    ): FloatArray {
        if (samples.isEmpty()) return samples
        val frameSize = max(1, sampleRate * frameMs / 1000)
        val frameCount = (samples.size + frameSize - 1) / frameSize
        fun rms(frame: Int): Float {
            val start = frame * frameSize
            val end = min(samples.size, start + frameSize)
            if (end <= start) return 0f
            var sum = 0.0
            for (i in start until end) sum += samples[i] * samples[i]
            return sqrt(sum / (end - start)).toFloat()
        }
        var first = -1
        var last = -1
        for (frame in 0 until frameCount) {
            if (rms(frame) >= threshold) {
                if (first < 0) first = frame
                last = frame
            }
        }
        if (first < 0) return FloatArray(0)
        val pad = sampleRate * padMs / 1000
        val start = max(0, first * frameSize - pad)
        val end = min(samples.size, (last + 1) * frameSize + pad)
        return samples.copyOfRange(start, end)
    }
}

/**
 * Push-to-talk recorder: 16 kHz, 16-bit, mono PCM held in memory only, max 60 seconds.
 * No raw audio is written to disk; the caller passes the VoiceClip to transcriber / verifier.
 */
class VoiceCaptureController(private val context: Context) {
    @Volatile private var recording = false
    @Volatile private var stopRequested = false
    private var recorder: AudioRecord? = null
    private var worker: Thread? = null
    private val pcm = ByteArrayOutputStream()
    private var totalSamples = 0

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    val isRecording: Boolean get() = recording

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (recording || !hasRecordPermission()) return false
        val minBuffer = AudioRecord.getMinBufferSize(
            VoiceClip.SAMPLE_RATE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return false
        val audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                VoiceClip.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minBuffer, VoiceClip.SAMPLE_RATE_HZ / 5 * 2)
            )
        } catch (_: Throwable) {
            return false
        }
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            return false
        }
        pcm.reset()
        totalSamples = 0
        stopRequested = false
        try {
            audioRecord.startRecording()
        } catch (_: Throwable) {
            audioRecord.release()
            return false
        }
        recorder = audioRecord
        recording = true
        worker = thread(name = "VoiceCapture", isDaemon = true) { readLoop(audioRecord) }
        return true
    }

    private fun readLoop(audioRecord: AudioRecord) {
        val chunk = ShortArray(1_600)
        val maxSamples = VoiceClip.SAMPLE_RATE_HZ * MAX_CAPTURE_MS / 1000
        while (!stopRequested) {
            val read = audioRecord.read(chunk, 0, chunk.size)
            if (read <= 0) break
            synchronized(pcm) {
                for (i in 0 until read) {
                    val value = chunk[i].toInt()
                    pcm.write(value and 0xFF)
                    pcm.write((value shr 8) and 0xFF)
                }
                totalSamples += read
            }
            if (totalSamples >= maxSamples) break
        }
    }

    /** Stops recording and returns the trimmed clip, or null when there is no usable audio. */
    fun stop(): VoiceClip? {
        if (!recording) return null
        stopRequested = true
        runCatching { worker?.join(1_500) }
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        recording = false
        val bytes = synchronized(pcm) { pcm.toByteArray() }
        pcm.reset()
        val samples = VoicePcmCodec.pcm16ToFloat(bytes)
        val trimmed = VoiceSilenceTrimmer.trim(samples)
        return if (trimmed.isEmpty()) null else VoiceClip(trimmed)
    }

    fun cancel() {
        stopRequested = true
        runCatching { worker?.join(1_500) }
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        recording = false
        pcm.reset()
    }

    companion object {
        const val MAX_CAPTURE_MS = 60_000
    }
}