package com.palmclaw.workspace

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class WorkspaceScopeTest {
    @Test fun memberSharedRootsAreIsolatedAndCreated() {
        val base = Files.createTempDirectory("palmclaw-workspace-scope").toFile()
        try {
            val manager = SessionWorkspaceManager(base, java.io.File(base, "sessions"), java.io.File(base, "trash"))
            val a = manager.sharedWorkspaceRoot("kid-a")
            val b = manager.sharedWorkspaceRoot("kid-b")
            assertNotEquals(a.canonicalPath, b.canonicalPath)
            assertTrue(a.isDirectory && b.isDirectory)
        } finally { base.deleteRecursively() }
    }
}