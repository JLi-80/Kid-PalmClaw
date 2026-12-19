package com.palmclaw.tools

import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.family.policy.DefaultCapabilityPolicy
import com.palmclaw.providers.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRegistryAuthorityTest {
    private class RecordingTool(override val name: String, private val onRun: () -> Unit) : Tool {
        override val description: String = "test"
        override val jsonSchema: JsonObject = buildJsonObject {}
        override suspend fun run(argumentsJson: String): ToolResult {
            onRun()
            return ToolResult("id", "ran", false)
        }
    }

    @Test fun childCannotInvokeGuardianOnlyToolEvenIfItIsRegistered() = runBlocking {
        var invoked = false
        val registry = ToolRegistry(
            initialTools = mapOf(
                "runtime_set" to RecordingTool("runtime_set") { invoked = true },
                "message" to RecordingTool("message") { invoked = true }
            ),
            debugLog = {},
            capabilityPolicy = DefaultCapabilityPolicy(FamilyElapsedClock { 1_000L })
        )
        val denied = registry.execute(ToolCall("1", "runtime_set", "{}"), TurnAuthority.localChild("kid"))
        assertTrue(denied.isError)
        assertEquals("permission_denied", denied.metadata?.get("error")?.jsonPrimitive?.content)
        assertFalse(invoked)
        assertFalse(registry.toToolSpecList(TurnAuthority.localChild("kid")).any { it.name == "runtime_set" })
        assertTrue(registry.toToolSpecList(TurnAuthority.localChild("kid")).any { it.name == "message" })

        val allowed = registry.execute(ToolCall("2", "message", "{}"), TurnAuthority.localChild("kid"))
        assertFalse(allowed.isError)
        assertTrue(invoked)
    }
}