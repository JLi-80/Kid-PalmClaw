package com.palmclaw.channels

import android.content.Context

internal object KidChannelDiscoveryDiagnosticsSource : ChannelDiscoveryDiagnosticsSource {
    override fun feishuSnapshots(): Map<String, FeishuGatewaySnapshot> =
        FeishuGatewayDiagnostics.getSnapshots()

    override fun weComSnapshot(adapterKey: String): WeComGatewaySnapshot = WeComGatewaySnapshot()

    override fun emailSnapshot(adapterKey: String): EmailGatewaySnapshot = EmailGatewaySnapshot()
}

internal object KidTelegramDiscoveryClient : TelegramDiscoveryClient {
    override fun discover(botToken: String): List<TelegramChatCandidate> =
        throw ChannelDiscoveryException(
            ChannelDiscoveryFailureKind.INVALID_INPUT,
            "Telegram channel is not available in kid edition."
        )
}

internal object KidEmailSenderDetector : EmailSenderDetector {
    override fun detect(config: EmailAccountConfig): List<EmailSenderCandidate> =
        throw ChannelDiscoveryException(
            ChannelDiscoveryFailureKind.INVALID_INPUT,
            "Email channel is not available in kid edition."
        )
}

internal class KidChannelDiscoveryAdapterFactory(context: Context) : ChannelDiscoveryAdapterFactory {
    private val appContext = context.applicationContext

    override fun createFeishu(
        request: FeishuDiscoveryRequest,
        adapterKey: String
    ): ChannelAdapter = FeishuChannelAdapter(
        adapterKey = adapterKey,
        appId = request.appId,
        appSecret = request.appSecret,
        encryptKey = request.encryptKey,
        verificationToken = request.verificationToken,
        allowedChatTargets = emptySet()
    )

    override fun createWeCom(
        request: WeComDiscoveryRequest,
        adapterKey: String
    ): ChannelAdapter = throw ChannelDiscoveryException(
        ChannelDiscoveryFailureKind.INVALID_INPUT,
        "WeCom channel is not available in kid edition."
    )
}
