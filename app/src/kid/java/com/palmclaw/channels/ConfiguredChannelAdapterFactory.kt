package com.palmclaw.channels

import android.app.Application
import android.util.Log
import com.palmclaw.config.SessionChannelBinding
import com.palmclaw.config.SessionChannelBindingRules

/** Kid factory deliberately instantiates only the Feishu adapter. */
internal class ConfiguredChannelAdapterFactory(
    @Suppress("UNUSED_PARAMETER") private val app: Application,
    private val reportWarning: (String) -> Unit = { message ->
        Log.w("KidChannelFactory", message)
    }
) : ChannelAdapterFactory {
    override fun create(bindings: List<SessionChannelBinding>): List<ChannelAdapter> {
        val feishuBindings = bindings
            .filter { it.enabled && it.channel.trim().equals("feishu", ignoreCase = true) }
            .mapNotNull { binding ->
                val appId = binding.feishuAppId.trim()
                val appSecret = binding.feishuAppSecret.trim()
                val chatId = normalizeFeishuTargetId(binding.chatId)
                if (appId.isBlank() || appSecret.isBlank()) {
                    null
                } else {
                    binding.copy(
                        channel = "feishu",
                        chatId = chatId,
                        feishuAppId = appId,
                        feishuAppSecret = appSecret,
                        feishuEncryptKey = binding.feishuEncryptKey.trim(),
                        feishuVerificationToken = binding.feishuVerificationToken.trim(),
                        feishuAllowedOpenIds = binding.feishuAllowedOpenIds
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                    )
                }
            }
        return buildList {
            groupFeishuBindingsByAdapterIdentity(feishuBindings).forEach { group ->
                val grouped = group.bindings
                val configuration = group.configuration
                val allowedTargets = grouped.map { it.chatId }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .toSet()
                val routeRules = grouped.filter { it.chatId.isNotBlank() }.associate { binding ->
                    binding.chatId to FeishuRouteRule(
                        responseMode = SessionChannelBindingRules.normalizeFeishuResponseMode(
                            binding.feishuResponseMode
                        ),
                        allowedOpenIds = binding.feishuAllowedOpenIds
                            .asSequence()
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .toSet()
                    )
                }
                if (group.hasConfigurationConflict) {
                    reportWarning(
                        "Feishu adapter ${group.adapterKey} has conflicting optional credentials; " +
                            "using the most complete stable configuration"
                    )
                }
                add(
                    FeishuChannelAdapter(
                        adapterKey = group.adapterKey,
                        appId = configuration.feishuAppId,
                        appSecret = configuration.feishuAppSecret,
                        encryptKey = configuration.feishuEncryptKey,
                        verificationToken = configuration.feishuVerificationToken,
                        allowedChatTargets = allowedTargets,
                        routeRules = routeRules
                    )
                )
            }
        }
    }
}
