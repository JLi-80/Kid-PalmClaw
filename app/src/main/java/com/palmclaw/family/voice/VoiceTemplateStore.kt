package com.palmclaw.family.voice

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.storage.dao.FamilyDao
import com.palmclaw.storage.entities.VoiceProfileEntity
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts the voice template at rest (Android Keystore AES-GCM in production; fake in tests). */
interface VoiceTemplateCipher {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(payload: ByteArray): ByteArray
}

class AndroidKeystoreVoiceTemplateCipher : VoiceTemplateCipher {
    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun decrypt(payload: ByteArray): ByteArray {
        require(payload.size > IV_BYTES) { "invalid voiced template payload" }
        val iv = payload.copyOfRange(0, IV_BYTES)
        val encrypted = payload.copyOfRange(IV_BYTES, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(encrypted)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "palmclaw_voice_template"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
    }
}

data class VoiceTemplateRecord(
    val memberId: String,
    val embedding: VoiceEmbedding,
    val threshold: Float
)

interface VoiceTemplateStore {
    suspend fun save(record: VoiceTemplateRecord)
    suspend fun list(): List<VoiceTemplateRecord>
}

class RoomVoiceTemplateStore(
    private val dao: FamilyDao,
    private val cipher: VoiceTemplateCipher,
    private val wallClock: FamilyWallClock
) : VoiceTemplateStore {
    override suspend fun save(record: VoiceTemplateRecord) {
        val existing = dao.getVoiceProfile(record.memberId)
        val now = wallClock.nowEpochMs()
        dao.putVoiceProfile(
            VoiceProfileEntity(
                memberId = record.memberId,
                modelId = record.embedding.modelId,
                modelVersion = record.embedding.modelVersion,
                embeddingCiphertext = cipher.encrypt(encodeFloats(record.embedding.values)),
                threshold = record.threshold,
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now
            )
        )
    }

    override suspend fun list(): List<VoiceTemplateRecord> = dao.getAllVoiceProfiles().mapNotNull { row ->
        val values = runCatching { decodeFloats(cipher.decrypt(row.embeddingCiphertext)) }.getOrNull()
            ?: return@mapNotNull null
        VoiceTemplateRecord(
            memberId = row.memberId,
            embedding = VoiceEmbedding(values, row.modelId, row.modelVersion),
            threshold = row.threshold
        )
    }

    private fun encodeFloats(values: FloatArray): ByteArray =
        ByteBuffer.allocate(values.size * 4).apply { values.forEach { putFloat(it) } }.array()

    private fun decodeFloats(bytes: ByteArray): FloatArray {
        require(bytes.size % 4 == 0) { "invalid embedding byte size" }
        val buffer = ByteBuffer.wrap(bytes).asFloatBuffer()
        return FloatArray(buffer.remaining()).also(buffer::get)
    }
}