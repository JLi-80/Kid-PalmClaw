package com.palmclaw.skills

import org.json.JSONObject

/** Small Markdown frontmatter parser shared by the built-in skills loader. */
internal object SkillTextParser {
    fun parseFrontmatter(content: String): Map<String, String> {
        if (!content.startsWith("---")) return emptyMap()
        val end = content.indexOf("\n---", startIndex = 3)
        if (end <= 0) return emptyMap()
        val frontmatter = content.substring(3, end).trim()
        val map = linkedMapOf<String, String>()
        var currentKey: String? = null
        val currentValueLines = mutableListOf<String>()

        fun flushCurrent() {
            val key = currentKey ?: return
            val combined = currentValueLines.joinToString("\n").trim()
            map[key] = if (combined.contains('\n')) combined else combined.trim('"', '\'')
            currentKey = null
            currentValueLines.clear()
        }

        frontmatter.lineSequence().forEach { rawLine ->
            val line = rawLine.replace(Regex("\\s+$"), "")
            val keyMatch = Regex("^([A-Za-z0-9_.-]+):(.*)$").matchEntire(line)
            if (keyMatch != null && !rawLine.startsWith("  ") && !rawLine.startsWith("\t")) {
                flushCurrent()
                currentKey = keyMatch.groupValues[1].trim()
                val inlineValue = keyMatch.groupValues[2].trim()
                if (inlineValue.isNotBlank() && inlineValue != "|" && inlineValue != ">") {
                    currentValueLines += inlineValue
                    flushCurrent()
                }
                return@forEach
            }
            if (currentKey != null) currentValueLines += rawLine.trimStart()
        }
        flushCurrent()
        return map
    }

    fun stripFrontmatter(content: String): String {
        if (!content.startsWith("---")) return content
        val end = content.indexOf("\n---", startIndex = 3)
        return if (end > 0) content.substring(end + 4).trim() else content
    }

    fun parseMetadataJson(raw: String?): JSONObject {
        if (raw.isNullOrBlank()) return JSONObject()
        return try {
            val parsed = JSONObject(raw)
            when {
                parsed.has("palmclaw") -> {
                    val palmclaw = parsed.optJSONObject("palmclaw") ?: JSONObject()
                    if (parsed.has("requires") && !palmclaw.has("requires")) {
                        palmclaw.put("requires", parsed.optJSONObject("requires"))
                    }
                    if (parsed.has("always") && !palmclaw.has("always")) {
                        palmclaw.put("always", parsed.optBoolean("always"))
                    }
                    palmclaw
                }

                parsed.length() == 1 -> {
                    val firstKey = parsed.keys().asSequence().firstOrNull()
                    firstKey?.let { key -> parsed.optJSONObject(key) ?: parsed } ?: JSONObject()
                }

                else -> parsed
            }
        } catch (_: Throwable) {
            JSONObject()
        }
    }
}
