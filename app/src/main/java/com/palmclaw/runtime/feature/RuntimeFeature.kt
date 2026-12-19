package com.palmclaw.runtime.feature

import android.app.Application
import com.palmclaw.config.ConfigStore
import com.palmclaw.mcp.McpRuntimeSnapshot
import com.palmclaw.runtime.automation.CronLogAccess
import com.palmclaw.runtime.automation.CronRuntimeService
import com.palmclaw.runtime.automation.HeartbeatRuntimeScheduler
import com.palmclaw.templates.TemplateStore
import com.palmclaw.tools.Tool
import com.palmclaw.tools.ToolRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * Optional runtime capability composed by the selected product flavor.
 *
 * Features own only their optional tools and lifecycle. Authorization remains in
 * ToolRegistry/CapabilityPolicy, so adding a feature can never bypass actor checks.
 */
internal interface RuntimeFeature {
    val id: String
    val tools: List<Tool>
        get() = emptyList()

    fun start()
    fun reload()
    fun close()
}

internal interface McpRuntimeFeature : RuntimeFeature {
    val snapshot: StateFlow<McpRuntimeSnapshot>
}

internal data class RuntimeFeatureContext(
    val app: Application,
    val configStore: ConfigStore,
    val toolRegistry: ToolRegistry,
    val runtimeScope: CoroutineScope,
    val cronRuntimeService: CronRuntimeService,
    val cronLogAccess: CronLogAccess,
    val heartbeatScheduler: HeartbeatRuntimeScheduler,
    val automationTurnRunner: AutomationTurnRunner,
    val templateStore: TemplateStore
)
