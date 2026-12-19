package com.palmclaw

import android.app.Application
import com.palmclaw.channels.AndroidChannelDiscoveryAdapterFactory
import com.palmclaw.channels.ChannelAdapterFactory
import com.palmclaw.channels.ChannelDiscoveryService
import com.palmclaw.channels.ConfiguredChannelAdapterFactory
import com.palmclaw.channels.DefaultEmailSenderDetector
import com.palmclaw.channels.ProcessChannelDiscoveryDiagnosticsSource
import com.palmclaw.channels.ProcessChannelRuntimeSnapshotSource
import com.palmclaw.channels.TelegramApiDiscoveryClient
import com.palmclaw.skills.ClawHubClient
import com.palmclaw.skills.SkillDirectoryInspector
import com.palmclaw.skills.SkillInstallService
import com.palmclaw.skills.SkillPackageInspector
import com.palmclaw.skills.SkillsLoader
import com.palmclaw.ui.domain.DefaultSkillRepository
import com.palmclaw.ui.domain.SkillRepository
import com.palmclaw.runtime.feature.DefaultMcpRuntimeFeature
import com.palmclaw.runtime.feature.RuntimeFeature
import com.palmclaw.runtime.feature.RuntimeFeatureContext
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

internal object FlavorComposition {
    fun createRuntimeFeatures(context: RuntimeFeatureContext): List<RuntimeFeature> =
        listOf(DefaultMcpRuntimeFeature(context))

    fun createSkillInspector(): SkillDirectoryInspector = SkillPackageInspector()

    fun createChannelAdapterFactory(app: Application): ChannelAdapterFactory =
        ConfiguredChannelAdapterFactory(app)

    fun createChannelDiscoveryService(app: Application): ChannelDiscoveryService {
        val telegramClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
        return ChannelDiscoveryService(
            telegramClient = TelegramApiDiscoveryClient(telegramClient),
            emailDetector = DefaultEmailSenderDetector,
            diagnosticsSource = ProcessChannelDiscoveryDiagnosticsSource,
            runtimeSnapshotSource = ProcessChannelRuntimeSnapshotSource,
            adapterFactory = AndroidChannelDiscoveryAdapterFactory(app)
        )
    }

    fun createSkillRepository(
        app: Application,
        skillsLoader: SkillsLoader
    ): SkillRepository {
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
        val clawHubClient = ClawHubClient(client)
        val installService = SkillInstallService(app, clawHubClient)
        return DefaultSkillRepository(skillsLoader, clawHubClient, installService)
    }
}
