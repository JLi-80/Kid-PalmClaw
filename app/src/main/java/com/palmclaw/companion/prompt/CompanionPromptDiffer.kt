package com.palmclaw.companion.prompt

enum class PromptDiffKind { UNCHANGED, ADDED, REMOVED }
data class PromptDiffLine(val kind: PromptDiffKind, val text: String)

/** Small LCS-based line diff for parent-readable profile prompt review. */
object CompanionPromptDiffer {
    fun diff(before: String, after: String): List<PromptDiffLine> {
        val a = before.split('\n')
        val b = after.split('\n')
        val n = a.size
        val m = b.size
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            lcs[i][j] = if (a[i] == b[j]) 1 + lcs[i + 1][j + 1] else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }
        val out = mutableListOf<PromptDiffLine>()
        var i = 0; var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { out += PromptDiffLine(PromptDiffKind.UNCHANGED, a[i]); i++; j++ }
                lcs[i + 1][j] >= lcs[i][j + 1] -> { out += PromptDiffLine(PromptDiffKind.REMOVED, a[i]); i++ }
                else -> { out += PromptDiffLine(PromptDiffKind.ADDED, b[j]); j++ }
            }
        }
        while (i < n) out += PromptDiffLine(PromptDiffKind.REMOVED, a[i++])
        while (j < m) out += PromptDiffLine(PromptDiffKind.ADDED, b[j++])
        return out
    }

    fun summary(before: String, after: String): String {
        val lines = diff(before, after).filter { it.kind != PromptDiffKind.UNCHANGED }
        if (lines.isEmpty()) return "与当前版本相同"
        return lines.joinToString("\n") { (if (it.kind == PromptDiffKind.ADDED) "+ " else "- ") + it.text }
    }
}