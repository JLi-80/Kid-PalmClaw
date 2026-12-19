package com.palmclaw

import android.app.Application
import android.content.Context
import com.palmclaw.config.SessionChannelBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlavorCompositionChannelTest {
    @Test
    fun `feishu remains available in both flavors while kid omits other adapters`() {
        val bindings = listOf(
            SessionChannelBinding(
                sessionId = "feishu-session",
                channel = "feishu",
                chatId = "oc_chat",
                feishuAppId = "cli_app",
                feishuAppSecret = "secret"
            ),
            SessionChannelBinding(
                sessionId = "telegram-session",
                channel = "telegram",
                chatId = "1001",
                telegramBotToken = "token"
            )
        )

        val adapters = FlavorComposition.createChannelAdapterFactory(TestApplication()).create(bindings)
        val channels = adapters.map { it.channelName }.toSet()

        assertTrue("Feishu adapter must remain available", "feishu" in channels)
        if (BuildConfig.KID_EDITION) {
            assertEquals(setOf("feishu"), channels)
        } else {
            assertEquals(setOf("feishu", "telegram"), channels)
        }
    }

    private class TestApplication : Application() {
        override fun getApplicationContext(): Context = this
    }
}
