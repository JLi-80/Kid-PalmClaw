package com.palmclaw.family.voice

import android.content.Context
import java.io.File

/**
 * Optional local WeSpeaker ONNX asset drop-in:
 *   filesDir/voice/wespeaker_resnet.onnx
 *   filesDir/voice/wespeaker_resnet.sha256   (64 hex chars, matched before loading)
 *
 * If either file is missing, VoiceModelAssetLoader returns null and the caller keeps the
 * fail-closed UnconfiguredVoiceEmbeddingExtractor. Model bytes are never bundled in the APK yet.
 */
class VoiceModelAssetLoader(private val context: Context) {
    private val voiceDir: File get() = File(context.filesDir, "voice")
    private val modelFile: File get() = File(voiceDir, MODEL_FILE)
    private val shaFile: File get() = File(voiceDir, SHA_FILE)

    fun isAvailable(): Boolean = modelFile.isFile && shaFile.isFile

    fun load(): OnnxVoiceEmbeddingExtractor? {
        if (!isAvailable()) return null
        val sha = runCatching { shaFile.readText().trim().lowercase() }.getOrNull() ?: return null
        if (sha.length != 64) return null
        return OnnxVoiceEmbeddingExtractor(
            modelBytesProvider = { runCatching { modelFile.readBytes() }.getOrNull() },
            spec = VoiceModelSpec(
                modelId = MODEL_ID,
                modelVersion = MODEL_VERSION,
                expectedSha256 = sha,
                inputName = INPUT_NAME,
                outputName = OUTPUT_NAME
            ),
            featureExtractor = VoiceFbankExtractor()
        )
    }

    companion object {
        const val MODEL_FILE = "wespeaker_resnet.onnx"
        const val SHA_FILE = "wespeaker_resnet.sha256"
        const val MODEL_ID = "wespeaker-resnet"
        const val MODEL_VERSION = "v1"
        const val INPUT_NAME = "input"
        const val OUTPUT_NAME = "embedding"
    }
}