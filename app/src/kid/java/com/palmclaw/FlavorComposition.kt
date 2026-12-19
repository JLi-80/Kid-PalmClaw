package com.palmclaw

import android.app.Application
import com.palmclaw.runtime.automation.CronLogAccess
import com.palmclaw.runtime.automation.CronRuntimeService
import com.palmclaw.runtime.automation.DisabledCronLogAccess
import com.palmclaw.runtime.automation.DisabledCronRuntimeService
import com.palmclaw.runtime.automation.DisabledHeartbeatRuntimeScheduler
import com.palmclaw.runtime.automation.HeartbeatRuntimeScheduler
import com.palmclaw.channels.ChannelBindingRuntimeProjector
import com.palmclaw.channels.ChannelRuntimeSnapshotSource
import com.palmclaw.config.ConfigStore
import com.palmclaw.runtime.alwayson.AlwaysOnControl
import com.palmclaw.runtime.alwayson.DisabledAlwaysOnControl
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
    val uiFeatures: UiProductFeatures = UiProductFeatures(
        mcpSettings = false,
        automationSettings = false,
        alwaysOnSettings = false,
        skillMarketplace = false,
        skillPackages = false,
        nonFeishuChannels = false
    )

    fun onApplicationCreated(app: Application) = Unit

    fun createAlwaysOnControl(
        app: Application,
        configStore: ConfigStore,
        bindingProjector: ChannelBindingRuntimeProjector,
        snapshotSource: ChannelRuntimeSnapshotSource
    ): AlwaysOnControl = DisabledAlwaysOnControl()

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

    fun createCronRuntimeService(app: Application): CronRuntimeService = DisabledCronRuntimeService()

    fun createCronLogAccess(app: Application): CronLogAccess = DisabledCronLogAccess

    fun createHeartbeatScheduler(app: Application): HeartbeatRuntimeScheduler =
        DisabledHeartbeatRuntimeScheduler

    fun createSkillInspector(): SkillDirectoryInspector = KidSkillDirectoryInspector

    fun createSkillRepository(
        app: Application,
        skillsLoader: SkillsLoader
    ): SkillRepository = KidSkillRepository(skillsLoader)
}
