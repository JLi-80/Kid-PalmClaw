package com.palmclaw.runtime

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundWorkerCancellationGuardTest {
    @Test
    fun `background workers preserve coroutine cancellation`() {
        assertWorkerRethrowsCancellation("app/src/full/java/com/palmclaw/cron/CronDispatchWorker.kt")
        assertWorkerRethrowsCancellation("app/src/full/java/com/palmclaw/heartbeat/HeartbeatDispatchWorker.kt")
        assertWorkerRethrowsCancellation("app/src/full/java/com/palmclaw/runtime/AlwaysOnHealthCheckWorker.kt")
    }

    private fun assertWorkerRethrowsCancellation(sourcePath: String) {
        val source = resolveSource(sourcePath).readText()
        val cancellationCatch = source.indexOf("catch (cancelled: CancellationException)")
        val cancellationRethrow = source.indexOf("throw cancelled", cancellationCatch)
        val retryableCatch = source.indexOf("catch (error: Exception)")

        assertTrue("$sourcePath must catch cancellation explicitly", cancellationCatch >= 0)
        assertTrue("$sourcePath must rethrow cancellation", cancellationRethrow > cancellationCatch)
        assertTrue(
            "$sourcePath must classify ordinary failures only after cancellation",
            retryableCatch > cancellationRethrow
        )
    }

    private fun resolveSource(path: String): File = sequenceOf(
        File(path),
        File(path.removePrefix("app/"))
    ).first(File::exists)
}