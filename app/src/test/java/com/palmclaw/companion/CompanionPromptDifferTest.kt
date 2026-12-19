package com.palmclaw.companion

import com.palmclaw.companion.prompt.CompanionPromptDiffer
import com.palmclaw.companion.prompt.PromptDiffKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionPromptDifferTest {
    @Test fun reportsAddedRemovedAndUnchanged() {
        val lines = CompanionPromptDiffer.diff("a\nb", "a\nc")
        assertEquals(PromptDiffKind.UNCHANGED, lines.first().kind)
        assertTrue(lines.any { it.kind == PromptDiffKind.REMOVED && it.text == "b" })
        assertTrue(lines.any { it.kind == PromptDiffKind.ADDED && it.text == "c" })
        assertEquals("与当前版本相同", CompanionPromptDiffer.summary("x", "x"))
    }
}