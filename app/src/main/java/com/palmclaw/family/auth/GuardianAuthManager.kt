package com.palmclaw.family.auth

import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.model.GrantScope
import com.palmclaw.family.model.GuardianGrant
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class GuardianCredentialRecord(
    val memberId: String,
    val saltBase64: String,
    val pinHashBase64: String,
    val iterations: Int,
    val failedAttempts: Int = 0,
    val lockedUntilEpochMs: Long = 0L,
    val biometricAllowed: Boolean = false
)

interface GuardianCredentialStore {
    suspend fun get(memberId: String): GuardianCredentialRecord?
    suspend fun upsert(record: GuardianCredentialRecord)
}

class InMemoryGuardianCredentialStore : GuardianCredentialStore {
    private val values = ConcurrentHashMap<String, GuardianCredentialRecord>()
    override suspend fun get(memberId: String): GuardianCredentialRecord? = values[memberId]
    override suspend fun upsert(record: GuardianCredentialRecord) { values[record.memberId] = record }
}

sealed interface GuardianUnlockResult {
    data class Success(val grant: GuardianGrant) : GuardianUnlockResult
    data object InvalidCredentials : GuardianUnlockResult
    data class Locked(val untilEpochMs: Long) : GuardianUnlockResult
    data class InvalidPinFormat(val message: String) : GuardianUnlockResult
}

/**
 * Owns short-lived local guardian grants. The credential is a salted PBKDF2 verifier; PIN plaintext
 * and grant ids are never written to Room or logs. Grants are confined to process memory.
 */
class GuardianAuthManager(
    private val credentialStore: GuardianCredentialStore,
    private val elapsedClock: FamilyElapsedClock,
    private val wallClock: FamilyWallClock,
    private val random: SecureRandom = SecureRandom(),
    private val iterations: Int = DEFAULT_ITERATIONS,
    private val unlockDurationMs: Long = DEFAULT_UNLOCK_DURATION_MS
) {
    private val grants = ConcurrentHashMap<String, GuardianGrant>()

    suspend fun setPin(memberId: String, pin: String, scopes: Set<GrantScope> = DEFAULT_UNLOCK_SCOPES): Boolean {
        if (!isValidPin(pin)) return false
        val salt = ByteArray(16).also(random::nextBytes)
        val hash = derive(pin, salt, iterations)
        credentialStore.upsert(
            GuardianCredentialRecord(
                memberId = memberId,
                saltBase64 = Base64.getEncoder().encodeToString(salt),
                pinHashBase64 = Base64.getEncoder().encodeToString(hash),
                iterations = iterations
            )
        )
        return true
    }

    suspend fun unlock(
        memberId: String,
        pin: String,
        scopes: Set<GrantScope> = DEFAULT_UNLOCK_SCOPES
    ): GuardianUnlockResult {
        if (!isValidPin(pin)) return GuardianUnlockResult.InvalidPinFormat("PIN must be 6 to 12 digits.")
        val record = credentialStore.get(memberId) ?: return GuardianUnlockResult.InvalidCredentials
        val now = wallClock.nowEpochMs()
        if (record.lockedUntilEpochMs > now) return GuardianUnlockResult.Locked(record.lockedUntilEpochMs)
        val salt = Base64.getDecoder().decode(record.saltBase64)
        val actual = derive(pin, salt, record.iterations)
        val expected = Base64.getDecoder().decode(record.pinHashBase64)
        if (!MessageDigest.isEqual(actual, expected)) {
            val failures = record.failedAttempts + 1
            val lockedUntil = if (failures >= MAX_FAILURES) now + FAILURE_LOCK_MS else 0L
            credentialStore.upsert(
                record.copy(
                    failedAttempts = if (lockedUntil > 0) 0 else failures,
                    lockedUntilEpochMs = lockedUntil
                )
            )
            return if (lockedUntil > 0) GuardianUnlockResult.Locked(lockedUntil) else GuardianUnlockResult.InvalidCredentials
        }
        if (record.failedAttempts != 0 || record.lockedUntilEpochMs != 0L) {
            credentialStore.upsert(record.copy(failedAttempts = 0, lockedUntilEpochMs = 0L))
        }
        val grant = issue(memberId = memberId, scopes = scopes)
        return GuardianUnlockResult.Success(grant)
    }

    /** Re-verification for member/credential administration: adds MEMBER_ADMIN and CREDENTIALS scopes. */
    suspend fun unlockAdmin(memberId: String, pin: String): GuardianUnlockResult =
        unlock(memberId, pin, ADMIN_UNLOCK_SCOPES)

    /** BiometricPrompt success calls this only after platform authentication; it is not a PIN bypass. */
    fun issueAfterBiometric(memberId: String, scopes: Set<GrantScope> = DEFAULT_UNLOCK_SCOPES): GuardianGrant =
        issue(memberId, scopes)

    fun issue(memberId: String, scopes: Set<GrantScope> = DEFAULT_UNLOCK_SCOPES): GuardianGrant {
        val grant = GuardianGrant(
            grantId = UUID.randomUUID().toString(),
            memberId = memberId,
            scopes = scopes,
            expiresAtElapsedMs = elapsedClock.nowElapsedMs() + unlockDurationMs
        )
        grants[grant.grantId] = grant
        return grant
    }

    fun isValid(grant: GuardianGrant?): Boolean {
        if (grant == null) return false
        if (grant.isExpired(elapsedClock.nowElapsedMs())) {
            grants.remove(grant.grantId)
            return false
        }
        return grants[grant.grantId] == grant
    }

    fun touch(grantId: String) {
        val current = grants[grantId] ?: return
        grants[grantId] = current.copy(expiresAtElapsedMs = elapsedClock.nowElapsedMs() + unlockDurationMs)
    }

    fun revoke(grantId: String) { grants.remove(grantId) }
    fun invalidateAll() { grants.clear() }

    private fun derive(pin: String, salt: ByteArray, usedIterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, usedIterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val DEFAULT_ITERATIONS = 120_000
        private const val MAX_FAILURES = 5
        private const val FAILURE_LOCK_MS = 30_000L
        private const val DEFAULT_UNLOCK_DURATION_MS = 10 * 60 * 1000L
        val DEFAULT_UNLOCK_SCOPES: Set<GrantScope> = setOf(GrantScope.CENTER_READ, GrantScope.POLICY_EDIT)
        val ADMIN_UNLOCK_SCOPES: Set<GrantScope> =
            DEFAULT_UNLOCK_SCOPES + setOf(GrantScope.MEMBER_ADMIN, GrantScope.CREDENTIALS)

        fun isValidPin(pin: String): Boolean = pin.length in 6..12 && pin.all(Char::isDigit)
    }
}