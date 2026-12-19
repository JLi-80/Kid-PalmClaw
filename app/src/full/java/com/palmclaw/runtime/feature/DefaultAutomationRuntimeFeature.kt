package com.palmclaw.runtime.feature

import com.palmclaw.config.AppLimits
import com.palmclaw.config.AppStoragePaths
import com.palmclaw.config.CronConfig
import com.palmclaw.config.HeartbeatConfig
import com.palmclaw.config.HeartbeatDoc
import com.palmclaw.cron.CronJob
import com.palmclaw.providers.ChatMessage
import com.palmclaw.providers.LlmProviderFactory
import com.palmclaw.providers.ToolSpec
import com.palmclaw.templates.TemplateStore
import com.palmclaw.runtime.automation.AutomationRuntimeLifecycle
import com.palmclaw.runtime.automation.CronRuntimeService
import com.palmclaw.runtime.automation.CronServiceRuntimeScheduler
import com.palmclaw.runtime.automation.HeartbeatRuntimeScheduler
import com.palmclaw.runtime.automation.HeartbeatServiceRuntimeScheduler
import com.palmclaw.cron.CronConfigUpdate
import com.palmclaw.tools.Tool
import com.palmclaw.tools.createCronToolSet
import java.io.File
import java.util.Locale
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject

internal class DefaultAutomationRuntimeFeature(
    private val context: RuntimeFeatureContext
) : AutomationRuntimeFeature {
    override val id: String = "automation"
    private val configStore = context.configStore
    private val cronRuntime: CronRuntimeService = context.cronRuntimeService
    private val heartbeatScheduler: HeartbeatRuntimeScheduler = context.heartbeatScheduler
    private val heartbeatDocFile: File = AppStoragePaths.heartbeatDocFile(context.app)
    private val lifecycle = AutomationRuntimeLifecycle(
        cronScheduler = CronServiceRuntimeScheduler(cronRuntime),
        heartbeatScheduler = HeartbeatServiceRuntimeScheduler(heartbeatScheduler),
        onCronJob = ::executeCronJob,
        onCronLog = context.cronLogAccess::append
    )
    private val providerFactory = LlmProviderFactory()
    private val templateStore: TemplateStore = context.templateStore
    private var started = false

    override val tools: List<Tool> = createCronToolSet(
        cronService = cronRuntime,
        onSetServiceEnabled = { enabled ->
            persistCronSettings(CronConfigUpdate(enabled = enabled))
        },
        onUpdateConfig = ::persistCronSettings
    )

    override fun start() {
        if (started) return
        started = true
        lifecycle.start(
            cronConfig = configStore.getCronConfig(),
            heartbeatConfig = configStore.getHeartbeatConfig()
        )
    }

    override fun reload() {
        if (!started) {
            start()
            return
        }
        lifecycle.reload(
            cronConfig = configStore.getCronConfig(),
            heartbeatConfig = configStore.getHeartbeatConfig()
        )
    }

    override fun close() {
        if (!started) return
        started = false
        lifecycle.close()
    }

    override suspend fun processDueCronJobs(resync: Boolean) {
        ensureStarted()
        lifecycle.processDueCronJobs(resync)
    }

    override suspend fun triggerHeartbeatNow(): String {
        if (!configStore.getHeartbeatConfig().enabled) {
            throw IllegalStateException("Heartbeat is disabled")
        }
        ensureStarted()
        return processHeartbeatTick() ?: "Heartbeat completed with no action."
    }

    override suspend fun processHeartbeatTick(): String? {
        ensureStarted()
        configStore.saveHeartbeatLastTriggeredAtMs(System.currentTimeMillis())
        val content = readHeartbeatDoc().trim()
        if (content.isBlank()) return null

        val parsed = parseHeartbeatTasks(content)
        val tasks = if (parsed.hasActiveSection) {
            parsed.tasks.trim().ifBlank { return null }
        } else {
            val decision = decideHeartbeat(content)
            if (decision.action != HEARTBEAT_ACTION_RUN) return null
            decision.tasks.trim().ifBlank { return null }
        }
        return context.automationTurnRunner.runHeartbeatTurn(tasks)
    }

    override fun applyHeartbeatConfig(config: HeartbeatConfig) {
        ensureStarted()
        lifecycle.applyHeartbeatConfig(config)
    }

    override fun armNextHeartbeatAlarm(timestampMs: Long) {
        ensureStarted()
        lifecycle.armNextHeartbeatAlarm(timestampMs)
    }

    private fun ensureStarted() {
        if (!started) start()
    }

    private suspend fun executeCronJob(job: CronJob): String? {
        val prompt = com.palmclaw.cron.CronExecutionPromptBuilder.build(job)
        val fallback = buildString {
            append("Scheduled reminder: ")
            append(job.payload.message.trim())
        }
        return context.automationTurnRunner.runScheduledTurn(
            requestedSessionId = job.payload.sessionId,
            prompt = prompt,
            deliverRemote = job.payload.deliver,
            fallbackMessage = fallback
        )
    }

    private suspend fun persistCronSettings(update: CronConfigUpdate): CronConfig {
        val current = configStore.getCronConfig()
        val minEveryMs = update.minEveryMs ?: current.minEveryMs
        if (minEveryMs !in AppLimits.MIN_CRON_MIN_EVERY_MS..AppLimits.MAX_CRON_MIN_EVERY_MS) {
            throw IllegalArgumentException(
                "Cron min interval ms must be between ${AppLimits.MIN_CRON_MIN_EVERY_MS} and ${AppLimits.MAX_CRON_MIN_EVERY_MS}"
            )
        }
        val maxJobs = update.maxJobs ?: current.maxJobs
        if (maxJobs !in AppLimits.MIN_CRON_MAX_JOBS..AppLimits.MAX_CRON_MAX_JOBS) {
            throw IllegalArgumentException(
                "Cron max jobs must be between ${AppLimits.MIN_CRON_MAX_JOBS} and ${AppLimits.MAX_CRON_MAX_JOBS}"
            )
        }
        val config = CronConfig(
            enabled = update.enabled ?: current.enabled,
            minEveryMs = minEveryMs,
            maxJobs = maxJobs
        )
        configStore.saveCronConfig(config)
        lifecycle.applyCronConfig(config)
        return config
    }

    private suspend fun decideHeartbeat(content: String): HeartbeatDecision {
        val provider = providerFactory.create(configStore.getConfig())
        val response = provider.chat(
            messages = listOf(
                ChatMessage(
                    role = "system",
                    content = "You are a heartbeat agent. Call heartbeat tool with action=skip or run."
                ),
                ChatMessage(
                    role = "user",
                    content = "Review HEARTBEAT.md and decide if there are active tasks.\n\n$content"
                )
            ),
            toolsSpec = listOf(heartbeatToolSpec())
        )
        val call = response.assistant.toolCalls.firstOrNull { it.name == HEARTBEAT_TOOL_NAME }
            ?: return HeartbeatDecision(action = HEARTBEAT_ACTION_SKIP, tasks = "")
        return runCatching {
            val args = JSONObject(call.argumentsJson)
            val action = args.optString("action").lowercase(Locale.US)
            val tasks = args.optString("tasks")
            when (action) {
                HEARTBEAT_ACTION_RUN -> HeartbeatDecision(action = HEARTBEAT_ACTION_RUN, tasks = tasks)
                else -> HeartbeatDecision(action = HEARTBEAT_ACTION_SKIP, tasks = "")
            }
        }.getOrElse {
            HeartbeatDecision(action = HEARTBEAT_ACTION_SKIP, tasks = "")
        }
    }

    private fun heartbeatToolSpec(): ToolSpec = ToolSpec(
        name = HEARTBEAT_TOOL_NAME,
        description = "Report heartbeat decision after reviewing HEARTBEAT.md.",
        parameters = buildJsonObject {
            put("type", "object")
            put("required", buildJsonArray { add(JsonPrimitive("action")) })
            put("properties", buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add(JsonPrimitive(HEARTBEAT_ACTION_SKIP))
                        add(JsonPrimitive(HEARTBEAT_ACTION_RUN))
                    })
                })
                put("tasks", buildJsonObject { put("type", "string") })
            })
        }
    )

    private fun parseHeartbeatTasks(content: String): ParsedHeartbeatTasks {
        val lines = content.replace("\r\n", "\n").lines()
        val activeIndex = lines.indexOfFirst { it.trim().equals("## Active Tasks", ignoreCase = true) }
        if (activeIndex < 0) {
            return ParsedHeartbeatTasks(hasActiveSection = false, tasks = "")
        }
        val sectionLines = lines.drop(activeIndex + 1).takeWhile { !it.trim().startsWith("## ") }
        val cleaned = cleanHeartbeatTaskLines(sectionLines)
        return ParsedHeartbeatTasks(hasActiveSection = true, tasks = cleaned.joinToString("\n").trim())
    }

    private fun cleanHeartbeatTaskLines(lines: List<String>): List<String> {
        val result = mutableListOf<String>()
        var inComment = false
        for (raw in lines) {
            var line = raw
            if (inComment) {
                val end = line.indexOf("-->")
                if (end < 0) continue
                line = line.substring(end + 3)
                inComment = false
            }
            while (true) {
                val start = line.indexOf("<!--")
                if (start < 0) break
                val end = line.indexOf("-->", start + 4)
                line = if (end >= 0) {
                    line.removeRange(start, end + 3)
                } else {
                    inComment = true
                    line.substring(0, start)
                }
            }
            val text = line.trim()
            if (text.isBlank()) continue
            if (text.startsWith("#")) continue
            if (text == "---" || text == "***" || text == "___") continue
            result += text
        }
        return result
    }

    private fun readHeartbeatDoc(): String {
        heartbeatDocFile.parentFile?.mkdirs()
        if (!heartbeatDocFile.exists()) {
            heartbeatDocFile.writeText(
                templateStore.loadTemplate(HeartbeatDoc.FILE_NAME).orEmpty(),
                Charsets.UTF_8
            )
        }
        return runCatching { heartbeatDocFile.readText(Charsets.UTF_8) }
            .getOrDefault(templateStore.loadTemplate(HeartbeatDoc.FILE_NAME).orEmpty())
    }

    private data class HeartbeatDecision(val action: String, val tasks: String)
    private data class ParsedHeartbeatTasks(val hasActiveSection: Boolean, val tasks: String)

    private companion object {
        const val HEARTBEAT_TOOL_NAME = "heartbeat"
        const val HEARTBEAT_ACTION_SKIP = "skip"
        const val HEARTBEAT_ACTION_RUN = "run"
    }
}
