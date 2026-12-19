package com.palmclaw

import android.app.Application
import com.palmclaw.channels.ChannelAdapterFactory
import com.palmclaw.channels.ChannelDiscoveryService
import com.palmclaw.channels.ConfiguredChannelAdapterFactory
import com.palmclaw.channels.KidChannelDiscoveryAdapterFactory
import com.palmclaw.channels.KidChannelDiscoveryDiagnosticsSource
import com.palmclaw.channels.KidEmailSenderDetector
import com.palmclaw.channels.KidTelegramDiscoveryClient
import com.palmclaw.channels.ProcessChannelRuntimeSnapshotSource
import com.palmclaw.skills.KidSkillDirectoryInspector
import com.palmclaw.skills.SkillDirectoryInspector
import com.palmclaw.skills.SkillsLoader
import com.palmclaw.ui.domain.KidSkillRepository
import com.palmclaw.ui.domain.SkillRepository
import com.palmclaw.runtime.feature.RuntimeFeature
import com.palmclaw.runtime.feature.RuntimeFeatureContext

internal object FlavorComposition {
    fun createRuntimeFeatures(context: RuntimeFeatureContext): List<RuntimeFeature> = emptyList()

    fun createChannelAdapterFactory(app: Application): ChannelAdapterFactory =
        ConfiguredChannelAdapterFactory(app)

    fun createChannelDiscoveryService(app: Application): ChannelDiscoveryService =
        ChannelDiscoveryService(
            telegramClient = KidTelegramDiscoveryClient,
            emailDetector = KidEmailSenderDetector,
            diagnosticsSource = KidChannelDiscoveryDiagnosticsSource,
            runtimeSnapshotSource = ProcessChannelRuntimeSnapshotSource,
            adapterFactory = KidChannelDiscoveryAdapterFactory(app)
        )

    fun createSkillInspector(): SkillDirectoryInspector = KidSkillDirectoryInspector

    fun createSkillRepository(
        app: Application,
        skillsLoader: SkillsLoader
    ): SkillRepository = KidSkillRepository(skillsLoader)
}
