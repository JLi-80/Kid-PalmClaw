package com.palmclaw.companion.model

import kotlinx.serialization.Serializable

@Serializable
enum class CompanionArchetype(val label: String) {
    WARM_FRIEND("温暖朋友"),
    CURIOUS_PLAY_MATE("好奇玩伴"),
    CALM_LISTENER("安静倾听者"),
    LEARNING_BUDDY("学习伙伴"),
    MIXED("混合")
}

@Serializable
enum class CompanionResponseLength { SHORT, MEDIUM }

@Serializable
data class ChildProfile(
    val memberId: String,
    val preferredName: String,
    val ageYears: Int? = null,
    val gradeText: String? = null,
    val gender: String? = null,
    val languages: List<String> = emptyList(),
    val interests: List<String> = emptyList(),
    val favoriteThings: List<String> = emptyList()
)

@Serializable
data class CompanionStyle(
    val memberId: String,
    val companionName: String = "小爪",
    val archetype: CompanionArchetype = CompanionArchetype.WARM_FRIEND,
    val tone: String = "温暖、自然、不夸张",
    val responseLength: CompanionResponseLength = CompanionResponseLength.SHORT,
    val humorLevel: Int = 1,
    val praiseStyle: String = "具体、适度",
    val supportStyle: String = "先倾听，再一起想办法",
    val avoidTopics: List<String> = emptyList()
)

/** Optional parent observations. This is never a diagnosis, score, or clinical label. */
@Serializable
data class ParentObservationNotes(
    val memberId: String,
    val enabled: Boolean = false,
    val energyNotes: String = "",
    val stressors: List<String> = emptyList(),
    val calmingStrategies: List<String> = emptyList(),
    val recentChanges: String = ""
)

@Serializable
data class CompanionProfileDraft(
    val child: ChildProfile,
    val style: CompanionStyle,
    val notes: ParentObservationNotes? = null
)

@Serializable
data class CompanionPromptArtifacts(
    val userMd: String,
    val soulMd: String,
    val promptHash: String
)

data class ValidationIssue(val field: String, val message: String)

object CompanionProfileValidator {
    fun validate(draft: CompanionProfileDraft): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val c = draft.child
        val s = draft.style
        if (c.preferredName.trim().length !in 1..20) issues += ValidationIssue("child.preferredName", "称呼需为 1–20 字")
        if (c.ageYears != null && c.ageYears !in 3..18) issues += ValidationIssue("child.ageYears", "年龄需在 3–18 岁")
        if ((c.gradeText?.length ?: 0) > 20) issues += ValidationIssue("child.gradeText", "年级最多 20 字")
        if (c.interests.size > 20 || c.interests.any { it.length > 30 }) issues += ValidationIssue("child.interests", "兴趣最多 20 项、每项 30 字")
        if (c.favoriteThings.size > 20 || c.favoriteThings.any { it.length > 30 }) issues += ValidationIssue("child.favoriteThings", "喜欢的事物最多 20 项")
        if (s.companionName.trim().length !in 1..20) issues += ValidationIssue("style.companionName", "伙伴名字需为 1–20 字")
        if (s.humorLevel !in 0..3) issues += ValidationIssue("style.humorLevel", "幽默程度需为 0–3")
        if (s.tone.length > 200) issues += ValidationIssue("style.tone", "语气最多 200 字")
        if (s.praiseStyle.length > 200) issues += ValidationIssue("style.praiseStyle", "鼓励方式最多 200 字")
        if (s.supportStyle.length > 200) issues += ValidationIssue("style.supportStyle", "支持方式最多 200 字")
        if (s.avoidTopics.size > 20 || s.avoidTopics.any { it.length > 50 }) issues += ValidationIssue("style.avoidTopics", "回避话题最多 20 项")
        val n = draft.notes
        if (n?.enabled == true) {
            if (n.energyNotes.length > 500) issues += ValidationIssue("notes.energyNotes", "精力观察最多 500 字")
            if (n.recentChanges.length > 500) issues += ValidationIssue("notes.recentChanges", "近期变化最多 500 字")
            if (n.stressors.size > 20 || n.stressors.any { it.length > 80 }) issues += ValidationIssue("notes.stressors", "压力情境最多 20 项")
            if (n.calmingStrategies.size > 20 || n.calmingStrategies.any { it.length > 80 }) issues += ValidationIssue("notes.calmingStrategies", "安抚方式最多 20 项")
        }
        return issues
    }
}