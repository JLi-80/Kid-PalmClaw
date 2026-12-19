package com.palmclaw

import android.app.Application
import com.palmclaw.cron.CronLogStore
import com.palmclaw.cron.CronRepository
import com.palmclaw.cron.CronService
import com.palmclaw.heartbeat.HeartbeatService
import com.palmclaw.runtime.automation.CronLogAccess
import com.palmclaw.runtime.automation.CronRuntimeService
import com.palmclaw.runtime.automation.HeartbeatRuntimeScheduler
import com.palmclaw.storage.AppDatabase
import com.palmclaw.channels.ChannelBindingRuntimeProjector
import com.palmclaw.channels.ChannelRuntimeSnapshotSource
import com.palmclaw.config.ConfigStore
import com.palmclaw.runtime.alwayson.AlwaysOnControl
import com.palmclaw.runtime.alwayson.AlwaysOnCoordinator
import com.palmclaw.runtime.alwayson.AlwaysOnRuntimeAccess
import com.palmclaw.runtime.alwayson.AlwaysOnTrigger
import com.palmclaw.runtime.alwayson.AndroidAlwaysOnPlatform
import com.palmclaw.runtime.alwayson.ConfigStoreAlwaysOnConfigStore
import com.palmclaw.runtime.alwayson.GatewayAvailabilityAdapter
import com.palmclaw.runtime.alwayson.SupervisorAlwaysOnGatewayRuntimePort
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
import com.palmclaw.runtime.feature.DefaultAutomationRuntimeFeature
import com.palmclaw.runtime.feature.DefaultMcpRuntimeFeature
import com.palmclaw.runtime.feature.RuntimeFeature
import com.palmclaw.runtime.feature.RuntimeFeatureContext
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

internal object FlavorComposition {
    val uiFeatures: UiProductFeatures = UiProductFeatures()

    fun createRuntimeFeatures(context: RuntimeFeatureContext): List<RuntimeFeature> =
        listOf(DefaultMcpRuntimeFeature(context), DefaultAutomationRuntimeFeature(context))

    fun onApplicationCreated(app: Application) {
        AlwaysOnRuntimeAccess.requestReconcile(AlwaysOnTrigger.INITIALIZE)
    }

    fun createAlwaysOnControl(
        app: Application,
        configStore: ConfigStore,
        bindingProjector: ChannelBindingRuntimeProjector,
        snapshotSource: ChannelRuntimeSnapshotSource
    ): AlwaysOnControl {
        val coordinator = AlwaysOnCoordinator(
            platform = AndroidAlwaysOnPlatform(app),
            gateway = GatewayAvailabilityAdapter(
                bindingsProvider = configStore::getSessionChannelBindings,
                bindingProjector = bindingProjector,
                snapshotSource = snapshotSource,
                runtime = SupervisorAlwaysOnGatewayRuntimePort { app }
            ),
            configStore = ConfigStoreAlwaysOnConfigStore(configStore)
        )
        AlwaysOnRuntimeAccess.install(coordinator)
        return coordinator
    }

    fun createCronRuntimeService(app: Application): CronRuntimeService =
        CronService(
            context = app,
            repository = CronRepository(AppDatabase.getInstance(app).cronJobDao())
        )

    fun createCronLogAccess(app: Application): CronLogAccess = CronLogStore(app)

    fun createHeartbeatScheduler(app: Application): HeartbeatRuntimeScheduler =
        HeartbeatService(app)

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
