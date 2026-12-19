package com.palmclaw.family

import com.palmclaw.family.auth.GuardianAuthManager
import com.palmclaw.family.auth.GuardianUnlockResult
import com.palmclaw.family.auth.InMemoryGuardianCredentialStore
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.FamilyWallClock
import com.palmclaw.family.model.GuardianGrant
import com.palmclaw.family.voice.VoiceClip
import com.palmclaw.family.voice.VoiceEmbedding
import com.palmclaw.family.voice.VoiceEmbeddingExtractor
import com.palmclaw.family.voice.VoiceIdentityService
import com.palmclaw.family.voice.VoiceTemplateRecord
import com.palmclaw.family.voice.VoiceTemplateStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceIdentityServiceTest {
    private class FakeTemplateStore : VoiceTemplateStore {
        val records = mutableListOf<VoiceTemplateRecord>()
        override suspend fun save(record: VoiceTemplateRecord) {
            records.removeAll { it.memberId == record.memberId }
            records += record
        }
        override suspend fun list(): List<VoiceTemplateRecord> = records.toList()
    }

    private class FakeExtractor(private val byIndex: List<VoiceEmbedding?>) : VoiceEmbeddingExtractor {
        var index = 0
        override suspend fun extract(clip: VoiceClip): VoiceEmbedding? = byIndex.getOrNull(index++)
    }

    private fun clip(level: Float = 0.1f, ms: Int = 1_000): VoiceClip =
        VoiceClip(FloatArray(VoiceClip.SAMPLE_RATE_HZ * ms / 1_000) { level })

    private class Fixture {
        val elapsed = FamilyElapsedClock { 0L }
        val auth = GuardianAuthManager(
            InMemoryGuardianCredentialStore(), elapsed, FamilyWallClock { 0L }, iterations = 1_000
        )
        val store = FakeTemplateStore()
        lateinit var grant: GuardianGrant

        suspend fun setUp() {
            auth.setPin("g1", "123456")
            grant = (auth.unlock("g1", "123456") as GuardianUnlockResult.Success).grant
        }
    }

    private fun embedding(x: Float, y: Float) = VoiceEmbedding(floatArrayOf(x, y), "wespeaker-resnet", "v1")

    @Test fun enrollRequiresValidGuardianGrant() = runBlocking {
        val f = Fixture()
        f.setUp()
        val bogus = f.grant.copy(grantId = "bogus")
        val service = VoiceIdentityService(f.store, FakeExtractor(listOf(embedding(1f, 0f))), f.auth)
        val result = service.enroll("c1", bogus, listOf(clip(), clip(), clip()))
        assertFalse(result.accepted)
        assertEquals("guardian_grant_required", result.reason)
        assertTrue(f.store.records.isEmpty())
    }

    @Test fun enrollRejectsBadQualityAndInconsistentSamples() = runBlocking {
        val f = Fixture()
        f.setUp()
        val short = VoiceClip(FloatArray(100) { 0.1f })
        val service = VoiceIdentityService(f.store, FakeExtractor(listOf(embedding(1f, 0f))), f.auth)
        assertFalse(service.enroll("c1", f.grant, listOf(short, short, short)).accepted)

        val inconsistent = VoiceIdentityService(
            f.store,
            FakeExtractor(listOf(embedding(1f, 0f), embedding(0f, 1f), embedding(-1f, 0f))),
            f.auth
        )
        val result = inconsistent.enroll("c1", f.grant, listOf(clip(), clip(), clip()))
        assertFalse(result.accepted)
        assertEquals("samples_inconsistent", result.reason)
    }

    @Test fun enrollStoresNormalizedAverageTemplate() = runBlocking {
        val f = Fixture()
        f.setUp()
        val service = VoiceIdentityService(
            f.store,
            FakeExtractor(listOf(embedding(3f, 0f), embedding(3f, 0f), embedding(3f, 0f))),
            f.auth
        )
        val result = service.enroll("c1", f.grant, listOf(clip(), clip(), clip()))
        assertTrue(result.accepted)
        val record = f.store.records.single()
        assertEquals("c1", record.memberId)
        assertEquals(0.78f, record.threshold)
        assertEquals(1f, record.embedding.values[0], 1e-4f)
        assertEquals(0f, record.embedding.values[1], 1e-4f)
    }

    @Test fun verifyAcceptedOnlyWhenScoreAndMarginPass() = runBlocking {
        val f = Fixture()
        f.setUp()
        f.store.records += VoiceTemplateRecord("c1", embedding(1f, 0f), 0.78f)
        f.store.records += VoiceTemplateRecord("g1", embedding(0f, 1f), 0.78f)
        val service = VoiceIdentityService(f.store, FakeExtractor(listOf(embedding(1f, 0f))), f.auth)

        val accepted = service.verify(listOf(clip()))
        assertTrue(accepted.accepted)
        assertEquals("c1", accepted.memberId)

        val ambiguousStore = FakeTemplateStore()
        ambiguousStore.records += VoiceTemplateRecord("c1", embedding(1f, 0f), 0.78f)
        ambiguousStore.records += VoiceTemplateRecord("g2", embedding(1f, 0.02f), 0.78f)
        val ambiguous = VoiceIdentityService(
            ambiguousStore,
            FakeExtractor(listOf(embedding(1f, 0f))),
            f.auth
        ).verify(listOf(clip()))
        assertFalse(ambiguous.accepted)

        val low = VoiceIdentityService(f.store, FakeExtractor(listOf(embedding(1f, 0f))), f.auth)
            .verify(listOf(clip(ms = 100)))
        assertFalse(low.accepted)
        assertEquals(null, low.memberId)
    }

    @Test fun verifyWithNoTemplateNeverAccepts() = runBlocking {
        val f = Fixture()
        f.setUp()
        val service = VoiceIdentityService(f.store, FakeExtractor(listOf(embedding(1f, 0f))), f.auth)
        val result = service.verify(listOf(clip()))
        assertFalse(result.accepted)
        assertEquals(null, result.memberId)
        assertNotNull(result.score)
    }
}