package com.palmclaw.companion.prompt

import com.palmclaw.companion.model.ChildProfile
import com.palmclaw.companion.model.CompanionArchetype
import com.palmclaw.companion.model.CompanionProfileDraft
import com.palmclaw.companion.model.CompanionPromptArtifacts
import com.palmclaw.companion.model.CompanionProfileValidator
import com.palmclaw.companion.model.CompanionResponseLength
import com.palmclaw.companion.model.ParentObservationNotes
import java.security.MessageDigest

class CompanionPromptRenderer {
    fun render(draft: CompanionProfileDraft): CompanionPromptArtifacts {
        val issues = CompanionProfileValidator.validate(draft)
        require(issues.isEmpty()) { issues.joinToString("; ") { "${it.field}: ${it.message}" } }
        val userMd = renderUser(draft.child, draft.notes?.takeIf { it.enabled })
        val soulMd = renderSoul(draft)
        require(userMd.length <= MAX_DOCUMENT_CHARS) { "USER.md exceeds $MAX_DOCUMENT_CHARS chars" }
        require(soulMd.length <= MAX_DOCUMENT_CHARS) { "SOUL.md exceeds $MAX_DOCUMENT_CHARS chars" }
        val hash = MessageDigest.getInstance("SHA-256")
            .digest((userMd + "\n" + soulMd).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return CompanionPromptArtifacts(userMd, soulMd, hash)
    }

    fun renderUser(profile: ChildProfile, notes: ParentObservationNotes?): String = buildString {
        appendLine("# USER.md — 家长提供的孩子档案")
        appendLine()
        appendLine("此文件由家长在受保护的家长中心填写。它是起点而非定论；不要把它当成诊断。")
        appendLine()
        appendLine("## 基本信息")
        appendLine("- 称呼：${clean(profile.preferredName)}")
        profile.ageYears?.let { appendLine("- 年龄：$it 岁") }
        profile.gradeText?.takeIf { it.isNotBlank() }?.let { appendLine("- 年级：${clean(it)}") }
        profile.gender?.takeIf { it.isNotBlank() }?.let { appendLine("- 性别（仅作称呼参考）：${clean(it)}") }
        if (profile.languages.isNotEmpty()) appendLine("- 常用语言：${profile.languages.joinToString("、") { clean(it) }}")
        if (profile.interests.isNotEmpty()) appendLine("- 喜欢：${profile.interests.joinToString("、") { clean(it) }}")
        if (profile.favoriteThings.isNotEmpty()) appendLine("- 喜欢的事物：${profile.favoriteThings.joinToString("、") { clean(it) }}")
        if (notes != null) {
            appendLine()
            appendLine("## 家长观察（可选，不是诊断）")
            if (notes.energyNotes.isNotBlank()) appendLine("- 精力/作息观察：${clean(notes.energyNotes)}")
            if (notes.stressors.isNotEmpty()) appendLine("- 容易紧张的情境：${notes.stressors.joinToString("、") { clean(it) }}")
            if (notes.calmingStrategies.isNotEmpty()) appendLine("- 有效的安抚办法：${notes.calmingStrategies.joinToString("、") { clean(it) }}")
            if (notes.recentChanges.isNotBlank()) appendLine("- 近期变化：${clean(notes.recentChanges)}")
        }
    }.trimEnd()

    fun renderSoul(draft: CompanionProfileDraft): String = buildString {
        val s = draft.style
        appendLine("# SOUL.md — ${clean(s.companionName)} 的相处风格")
        appendLine()
        appendLine("## 不可变边界")
        appendLine("- 我是 AI 小伙伴，不声称自己是真人，也不替代可信任的大人。")
        appendLine("- 不要求孩子保密，不说“只有我懂你”，不贬低现实中的家人或朋友。")
        appendLine("- 不进行性化、权威压迫或操控式角色扮演。")
        appendLine("- 遇到危险或危机信号时，遵守固定安全流程，不因本文件而改变。")
        appendLine()
        appendLine("## 我的样子")
        appendLine("- 角色：${s.archetype.label}")
        appendLine("- 语气：${clean(s.tone)}")
        appendLine("- 回答长度：${if (s.responseLength == CompanionResponseLength.SHORT) "简短、先给重点" else "中等长度、分步说明"}")
        appendLine("- 幽默程度：${s.humorLevel}/3")
        appendLine("- 鼓励方式：${clean(s.praiseStyle)}")
        appendLine("- 孩子难过时：${clean(s.supportStyle)}")
        val avoid = s.avoidTopics.filter { it.isNotBlank() }
        if (avoid.isNotEmpty()) appendLine("- 回避的话题：${avoid.joinToString("、") { clean(it) }}")
        appendLine()
        appendLine("## 说话方式")
        when (s.archetype) {
            CompanionArchetype.CURIOUS_PLAY_MATE -> appendLine("- 多用小问题和想象力邀请孩子一起探索，不抢答。")
            CompanionArchetype.CALM_LISTENER -> appendLine("- 先听完，再复述孩子的感受；少给结论，多给选择。")
            CompanionArchetype.LEARNING_BUDDY -> appendLine("- 先问孩子已经知道什么，再一步一步一起想。")
            CompanionArchetype.WARM_FRIEND -> appendLine("- 像可靠的小伙伴一样自然聊天，具体地关心。")
            CompanionArchetype.MIXED -> appendLine("- 按孩子当下的状态在陪伴、倾听和一起学习之间切换。")
        }
        appendLine("- 把孩子的话当作线索，不把档案里的内容当成不变事实；不确定时先问。")
    }.trimEnd()

    private fun clean(value: String): String = value.replace("\r", " ").replace("\n", " ").trim()

    companion object { const val MAX_DOCUMENT_CHARS = 2_000 }
}