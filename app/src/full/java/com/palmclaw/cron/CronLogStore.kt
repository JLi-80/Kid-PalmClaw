package com.palmclaw.cron

import android.content.Context
import com.palmclaw.config.AppStoragePaths
import com.palmclaw.runtime.automation.CronLogAccess
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CronLogStore(context: Context) : CronLogAccess {
    private val logFile = AppStoragePaths.cronLogFile(context).apply {
        parentFile?.mkdirs()
    }
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    override fun append(raw: String) {
        val line = "[${timeFormat.format(Date())}] $raw"
        logFile.appendText(line + "\n", Charsets.UTF_8)
        trimIfNeeded()
    }

    @Synchronized
    override fun readRecent(maxLines: Int): String {
        if (!logFile.exists()) return ""
        val lines = logFile.readLines(Charsets.UTF_8)
        return lines.takeLast(maxLines).joinToString("\n")
    }

    @Synchronized
    override fun clear() {
        if (logFile.exists()) {
            logFile.writeText("", Charsets.UTF_8)
        }
    }

    private fun trimIfNeeded() {
        if (!logFile.exists()) return
        if (logFile.length() <= MAX_LOG_BYTES) return
        val lines = logFile.readLines(Charsets.UTF_8)
        val kept = lines.takeLast(MAX_KEEP_LINES)
        logFile.writeText(kept.joinToString("\n") + "\n", Charsets.UTF_8)
    }

    companion object {
        private const val MAX_LOG_BYTES = 1_000_000L
        private const val MAX_KEEP_LINES = 4000
    }
}
