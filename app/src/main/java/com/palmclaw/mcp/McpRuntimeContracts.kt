package com.palmclaw.mcp

import com.palmclaw.config.McpHttpConfig
import com.palmclaw.mcp.transport.McpTransportKind
import kotlinx.coroutines.flow.StateFlow

interface McpRuntimeLifecycle {
    val snapshot: StateFlow<McpRuntimeSnapshot>

    suspend fun reconcile(config: McpHttpConfig): McpApplyResult

    /** Immediately revokes published tools and cancels lifecycle work. Idempotent. */
    fun close()
}

data class McpRuntimeSnapshot(
    val enabled: Boolean = false,
    val generation: Long = 0L,
    val servers: List<McpServerSnapshot> = emptyList(),
    val issues: List<McpRuntimeIssue> = emptyList()
)

data class McpRuntimeIssue(
    val code: String,
    val detail: String
)

enum class McpServerPhase {
    DISABLED,
    ACTION_REQUIRED,
    CONNECTING,
    READY,
    DEGRADED,
    ERROR
}

data class McpServerSnapshot(
    val serverId: String,
    val serverName: String,
    val endpoint: String,
    val configFingerprint: String? = null,
    val phase: McpServerPhase,
    val usable: Boolean,
    val detail: String? = null,
    val toolNames: List<String> = emptyList(),
    val toolCount: Int = toolNames.size,
    val resourceCount: Int = 0,
    val resourceTemplateCount: Int = 0,
    val promptCount: Int = 0,
    val completionSupported: Boolean = false,
    val transport: McpTransportKind? = null,
    val protocolVersion: String? = null,
    val endpointSecurity: McpEndpointSecurity? = null,
    val insecureWarning: String? = null,
    val generation: Long = 0L
)

data class McpApplyResult(
    val applied: Boolean,
    val snapshot: McpRuntimeSnapshot,
    val connectedServerIds: List<String> = emptyList(),
    val reusedServerIds: List<String> = emptyList(),
    val failedServerIds: List<String> = emptyList()
)
