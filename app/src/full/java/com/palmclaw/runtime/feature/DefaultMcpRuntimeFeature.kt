package com.palmclaw.runtime.feature

import android.util.Log
import com.palmclaw.config.ConfigStore
import com.palmclaw.mcp.DefaultMcpRuntimeLifecycle
import com.palmclaw.mcp.McpRuntimeSnapshot
import com.palmclaw.mcp.StateFlowMcpNetworkAvailability
import com.palmclaw.mcp.transport.OfficialKotlinMcpTransportFactory
import com.palmclaw.channels.ProcessChannelNetworkAvailability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal class DefaultMcpRuntimeFeature(
    private val context: RuntimeFeatureContext
) : McpRuntimeFeature {
    override val id: String = FEATURE_ID

    private val lifecycle = DefaultMcpRuntimeLifecycle(
        transportFactory = OfficialKotlinMcpTransportFactory(),
        toolRegistry = context.toolRegistry,
        parentScope = context.runtimeScope,
        networkAvailability = StateFlowMcpNetworkAvailability(
            ProcessChannelNetworkAvailability.available
        )
    )
    private val reloadLock = Any()
    private var reloadJob: Job? = null

    override val snapshot: StateFlow<McpRuntimeSnapshot> = lifecycle.snapshot

    override fun start() = reload()

    override fun reload() {
        val config = context.configStore.getMcpHttpConfig()
        synchronized(reloadLock) {
            reloadJob?.cancel()
            reloadJob = context.runtimeScope.launch {
                try {
                    val result = lifecycle.reconcile(config)
                    if (!result.applied) {
                        Log.w(TAG, "MCP configuration applied with unavailable servers")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.e(TAG, "MCP configuration failed (${failure.javaClass.simpleName})")
                }
            }
        }
    }

    override fun close() {
        synchronized(reloadLock) {
            reloadJob?.cancel()
            reloadJob = null
        }
        lifecycle.close()
    }

    private companion object {
        const val TAG = "McpRuntimeFeature"
        const val FEATURE_ID = "mcp"
    }
}
