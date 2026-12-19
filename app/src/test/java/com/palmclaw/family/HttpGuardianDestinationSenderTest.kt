package com.palmclaw.family

import com.palmclaw.family.safety.GuardianAlertHttpResponse
import com.palmclaw.family.safety.GuardianAlertHttpTransport
import com.palmclaw.family.safety.GuardianAlertMessage
import com.palmclaw.family.safety.HttpGuardianDestinationSender
import com.palmclaw.family.safety.SafetyCategory
import com.palmclaw.family.safety.SafetySeverity
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpGuardianDestinationSenderTest {
    private class FakeTransport(
        var response: GuardianAlertHttpResponse = GuardianAlertHttpResponse(200, "")
    ) : GuardianAlertHttpTransport {
        val calls = mutableListOf<Triple<String, String, Map<String, String>>>()
        override suspend fun postJson(
            url: String,
            body: String,
            headers: Map<String, String>
        ): GuardianAlertHttpResponse {
            calls += Triple(url, body, headers)
            return response
        }
    }

    private fun destination(
        kind: String,
        endpoint: String,
        secretRef: String? = null,
        enabled: Boolean = true
    ) = GuardianAlertDestinationEntity(
        id = "dest-1",
        guardianId = "g1",
        kind = kind,
        endpoint = endpoint,
        secretRef = secretRef,
        enabled = enabled
    )

    private fun message(evidence: String = "x".repeat(300)) = GuardianAlertMessage(
        signalId = "sig-1",
        childDisplayName = "小明",
        category = SafetyCategory.SELF_HARM,
        severity = SafetySeverity.HIGH,
        evidenceQuote = evidence.take(120),
        createdAtMs = 123456L
    )

    @Test fun webhookPostsOnlyThePrivacyLimitedPayload() = runBlocking {
        val transport = FakeTransport(GuardianAlertHttpResponse(200, "ok"))
        val sender = HttpGuardianDestinationSender(transport = transport)

        assertTrue(sender.send(destination("WEBHOOK", "https://example.test/hook"), message()))

        val (url, body, headers) = transport.calls.single()
        assertEquals("https://example.test/hook", url)
        assertEquals("application/json; charset=utf-8", headers["Content-Type"])
        assertTrue(body.contains("\"category\":\"SELF_HARM\""))
        assertTrue(body.contains("\"severity\":\"HIGH\""))
        assertTrue(body.contains("\"childName\":\"小明\""))
        assertTrue(body.contains("\"time\":123456"))
        assertFalse(body.contains("x".repeat(121)))
        assertTrue(body.contains("x".repeat(120)))
    }

    @Test fun webhookRejectsNonHttpsEndpointWithoutCallingTransport() = runBlocking {
        val transport = FakeTransport()
        val sender = HttpGuardianDestinationSender(transport = transport)

        assertFalse(sender.send(destination("WEBHOOK", "http://example.test/hook"), message()))
        assertTrue(transport.calls.isEmpty())
    }

    @Test fun webhookNon2xxIsFailure() = runBlocking {
        val transport = FakeTransport(GuardianAlertHttpResponse(500, "err"))
        val sender = HttpGuardianDestinationSender(transport = transport)

        assertFalse(sender.send(destination("WEBHOOK", "https://example.test/hook"), message()))
    }

    @Test fun telegramUsesSecretTokenAndChecksOk() = runBlocking {
        val transport = FakeTransport(GuardianAlertHttpResponse(200, "{\"ok\":true}"))
        val sender = HttpGuardianDestinationSender(
            transport = transport,
            secretResolver = { ref -> if (ref == "ref-1") "bot-token" else null }
        )

        assertTrue(sender.send(destination("TELEGRAM", "12345", "ref-1"), message()))

        val (url, body, _) = transport.calls.single()
        assertEquals("https://api.telegram.org/botbot-token/sendMessage", url)
        assertTrue(body.contains("\"chat_id\":\"12345\""))
        assertTrue(body.contains("小明"))
        assertTrue(body.contains("SELF_HARM"))
    }

    @Test fun telegramOkFalseOrMissingTokenIsFailure() = runBlocking {
        val transport = FakeTransport(GuardianAlertHttpResponse(200, "{\"ok\":false}"))
        val sender = HttpGuardianDestinationSender(transport = transport, secretResolver = { "bot-token" })
        assertFalse(sender.send(destination("TELEGRAM", "12345", "ref-1"), message()))

        val missing = HttpGuardianDestinationSender(transport = transport, secretResolver = { null })
        assertFalse(missing.send(destination("TELEGRAM", "12345", "ref-1"), message()))
        assertEquals(1, transport.calls.size)
    }

    @Test fun disabledOrUnknownDestinationIsNeverSent() = runBlocking {
        val transport = FakeTransport()
        val sender = HttpGuardianDestinationSender(transport = transport)

        assertFalse(sender.send(destination("WEBHOOK", "https://example.test/hook", enabled = false), message()))
        assertFalse(sender.send(destination("SMS", "https://example.test/hook"), message()))
        assertTrue(transport.calls.isEmpty())
    }

    @Test fun webhookVerificationPostsSmallProbeOnly() = runBlocking {
        val transport = FakeTransport(GuardianAlertHttpResponse(200, "ok"))
        val sender = HttpGuardianDestinationSender(transport = transport)

        assertTrue(sender.sendVerification(destination("WEBHOOK", "https://example.test/hook")))

        val (url, body, _) = transport.calls.single()
        assertEquals("https://example.test/hook", url)
        assertTrue(body.contains("palmclaw.guardian_alert.test"))
    }

    @Test fun telegramVerificationRequiresOkResponse() = runBlocking {
        val transport = FakeTransport(GuardianAlertHttpResponse(200, "{\"ok\":true}"))
        val sender = HttpGuardianDestinationSender(transport = transport, secretResolver = { "bot-token" })

        assertTrue(sender.sendVerification(destination("TELEGRAM", "12345", "ref-1")))
        assertEquals("https://api.telegram.org/botbot-token/sendMessage", transport.calls.single().first)
    }
}
