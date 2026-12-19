package com.palmclaw.family.safety

import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class GuardianAlertHttpResponse(val code: Int, val body: String)

fun interface GuardianAlertHttpTransport {
    suspend fun postJson(url: String, body: String, headers: Map<String, String>): GuardianAlertHttpResponse
}

class OkHttpGuardianAlertHttpTransport(
    private val client: OkHttpClient = defaultClient()
) : GuardianAlertHttpTransport {
    override suspend fun postJson(url: String, body: String, headers: Map<String, String>): GuardianAlertHttpResponse =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
                .build()
            client.newCall(request).execute().use { response ->
                GuardianAlertHttpResponse(response.code, response.body?.string().orEmpty())
            }
        }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
}

/**
 * Outbound-only guardian destination transport.
 *
 * WEBHOOK posts a small JSON document to an HTTPS URL. TELEGRAM sends one message through the
 * Bot API using the token stored under destination.secretRef. Only category, severity, child
 * display name, time and at most 120 chars of evidence are serialized (never the transcript).
 */
class HttpGuardianDestinationSender(
    private val transport: GuardianAlertHttpTransport = OkHttpGuardianAlertHttpTransport(),
    private val secretResolver: (String?) -> String? = { null }
) : GuardianDestinationSender {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun send(destination: GuardianAlertDestinationEntity, message: GuardianAlertMessage): Boolean {
        if (!destination.enabled) return false
        return try {
            when (destination.kind.trim().uppercase()) {
                KIND_WEBHOOK -> sendWebhook(destination, message)
                KIND_TELEGRAM -> sendTelegram(destination, message)
                else -> false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun sendWebhook(destination: GuardianAlertDestinationEntity, message: GuardianAlertMessage): Boolean {
        val url = destination.endpoint.trim()
        if (!url.startsWith("https://", ignoreCase = true)) return false
        val payload = json.encodeToString(
            WebhookPayload(
                category = message.category.name,
                severity = message.severity.name,
                childName = message.childDisplayName,
                time = message.createdAtMs,
                evidenceQuote = message.evidenceQuote.take(MAX_EVIDENCE_CHARS),
                signalId = message.signalId
            )
        )
        return transport.postJson(url, payload, JSON_HEADERS).code in 200..299
    }

    private suspend fun sendTelegram(destination: GuardianAlertDestinationEntity, message: GuardianAlertMessage): Boolean {
        val token = secretResolver(destination.secretRef)?.trim().orEmpty()
        val chatId = destination.endpoint.trim()
        if (token.isEmpty() || chatId.isEmpty()) return false
        val text = buildString {
            append("PalmClaw 安全提醒\n")
            append(message.childDisplayName).append(" · ")
                .append(message.category.name).append(" · ")
                .append(message.severity.name).append('\n')
            append(message.evidenceQuote.take(MAX_EVIDENCE_CHARS))
        }
        val payload = json.encodeToString(TelegramPayload(chat_id = chatId, text = text))
        val response = transport.postJson("https://api.telegram.org/bot$token/sendMessage", payload, JSON_HEADERS)
        if (response.code !in 200..299) return false
        return runCatching { json.decodeFromString<TelegramResult>(response.body).ok }.getOrDefault(false)
    }

    override suspend fun sendVerification(destination: GuardianAlertDestinationEntity): Boolean {
        if (!destination.enabled) return false
        return try {
            when (destination.kind.trim().uppercase()) {
                KIND_WEBHOOK -> {
                    val url = destination.endpoint.trim()
                    url.startsWith("https://", ignoreCase = true) &&
                        transport.postJson(url, json.encodeToString(VerificationPayload()), JSON_HEADERS).code in 200..299
                }
                KIND_TELEGRAM -> {
                    val token = secretResolver(destination.secretRef)?.trim().orEmpty()
                    val chatId = destination.endpoint.trim()
                    if (token.isEmpty() || chatId.isEmpty()) return false
                    val payload = json.encodeToString(TelegramPayload(chat_id = chatId, text = VERIFICATION_TEXT))
                    val response = transport.postJson(
                        "https://api.telegram.org/bot$token/sendMessage", payload, JSON_HEADERS
                    )
                    response.code in 200..299 &&
                        runCatching { json.decodeFromString<TelegramResult>(response.body).ok }.getOrDefault(false)
                }
                else -> false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            false
        }
    }

    @Serializable
    private data class VerificationPayload(
        val type: String = "palmclaw.guardian_alert.test",
        val text: String = VERIFICATION_TEXT
    )

    @Serializable
    private data class WebhookPayload(
        val category: String,
        val severity: String,
        val childName: String,
        val time: Long,
        val evidenceQuote: String,
        val signalId: String,
        val type: String = "palmclaw.guardian_alert.v1"
    )

    @Serializable
    private data class TelegramPayload(
        val chat_id: String,
        val text: String,
        val disable_web_page_preview: Boolean = true
    )

    @Serializable
    private data class TelegramResult(val ok: Boolean = false)

    companion object {
        const val KIND_WEBHOOK = "WEBHOOK"
        const val KIND_TELEGRAM = "TELEGRAM"
        const val MAX_EVIDENCE_CHARS = 120
        const val VERIFICATION_TEXT = "PalmClaw 告警通道测试：连接正常。"
        private val JSON_HEADERS = mapOf("Content-Type" to "application/json; charset=utf-8")
    }
}