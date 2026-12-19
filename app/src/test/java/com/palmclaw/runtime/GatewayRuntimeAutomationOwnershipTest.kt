package com.palmclaw.runtime

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayRuntimeAutomationOwnershipTest {
    @Test
    fun `gateway runtime delegates automation through the optional feature seam`() {
        val source = gatewayRuntimeSource()

        listOf(
            "cronService.onJob =",
            "cronService.start()",
            "heartbeatService.updateConfig(",
            "AutomationRuntimeLifecycle(",
            "private suspend fun executeCronJob(job: CronJob)",
            "private fun decideHeartbeat("
        ).forEach { forbidden ->
            assertFalse("GatewayRuntime should not contain $forbidden", source.contains(forbidden))
        }

        listOf(
            "automationRuntimeFeature",
            "AutomationRuntimeFeature",
            "AutomationTurnRunner",
            "runtimeFeatures.forEach(RuntimeFeature::start)"
        ).forEach { required ->
            assertTrue("GatewayRuntime should contain $required", source.contains(required))
        }
    }

    @Test
    fun `automation feature retains agent turn behavior behind the runner port`() {
        val gateway = gatewayRuntimeSource()
        listOf(
            "executeScheduledAutomationTurn",
            "executeHeartbeatAutomationTurn",
            "resolveAutomationTargetSession"
        ).forEach { required ->
            assertTrue("GatewayRuntime should retain $required", gateway.contains(required))
        }

        val featureSource = sourceFile(
            "src/full/java/com/palmclaw/runtime/feature/DefaultAutomationRuntimeFeature.kt",
            "app/src/full/java/com/palmclaw/runtime/feature/DefaultAutomationRuntimeFeature.kt"
        ).readText()
        listOf(
            "CronExecutionPromptBuilder.build(job)",
            "provider.chat(",
            "decideHeartbeat",
            "parseHeartbeatTasks",
            "heartbeatToolSpec",
            "context.automationTurnRunner"
        ).forEach { required ->
            assertTrue("Automation feature should retain $required", featureSource.contains(required))
        }
        assertFalse(featureSource.contains("executeAgentTurn("))

        val lifecycleSource = sourceFile(
            "src/full/java/com/palmclaw/runtime/automation/AutomationRuntimeLifecycle.kt",
            "app/src/full/java/com/palmclaw/runtime/automation/AutomationRuntimeLifecycle.kt"
        ).readText()
        assertFalse(lifecycleSource.contains("executeAgentTurn("))
        assertFalse(lifecycleSource.contains("CronExecutionPromptBuilder"))
        assertFalse(lifecycleSource.contains("HEARTBEAT.md"))
    }

    @Test
    fun `app container delegates automation schedulers to flavor composition`() {
        val source = sourceFile(
            "src/main/java/com/palmclaw/AppContainer.kt",
            "app/src/main/java/com/palmclaw/AppContainer.kt"
        ).readText()

        assertTrue(source.contains("FlavorComposition.createCronRuntimeService(app)"))
        assertTrue(source.contains("FlavorComposition.createCronLogAccess(app)"))
        assertTrue(source.contains("FlavorComposition.createHeartbeatScheduler(app)"))
        assertFalse(source.contains("CronService(app, cronRepository)"))
        assertFalse(source.contains("HeartbeatService(app)"))
    }

    private fun gatewayRuntimeSource(): String = sourceFile(
        "src/main/java/com/palmclaw/runtime/GatewayRuntime.kt",
        "app/src/main/java/com/palmclaw/runtime/GatewayRuntime.kt"
    ).readText()

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence()
            .map(::File)
            .firstOrNull(File::exists)
            ?: error("Source file not found: ${candidates.joinToString()}")
}
