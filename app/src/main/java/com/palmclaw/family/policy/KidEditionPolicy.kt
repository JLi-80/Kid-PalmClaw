package com.palmclaw.family.policy

/** Compile-time kid edition defaults. They are defense-in-depth, not a substitute for CapabilityPolicy. */
object KidEditionPolicy {
    val excludedToolNames: Set<String> = setOf(
        "sessions_spawn", "sessions_list", "sessions_send", "session_status", "session_set",
        "runtime_get", "runtime_set", "heartbeat_get", "heartbeat_set", "heartbeat_trigger", "cron", "mcp_status"
    )

    fun isBuiltInToolAvailable(toolName: String): Boolean = toolName !in excludedToolNames
}