package com.palmclaw.ui.domain

import android.net.Uri
import com.palmclaw.skills.ClawHubSkillCard
import com.palmclaw.skills.ClawHubSkillDetail
import com.palmclaw.skills.SkillCatalogEntry
import com.palmclaw.skills.SkillsLoader
import com.palmclaw.skills.StagedSkillReview

/**
 * Kid flavor keeps bundled skills only. Marketplace and package-install paths
 * fail closed instead of shipping download/extraction code in the APK.
 */
class KidSkillRepository(
    private val skillsLoader: SkillsLoader
) : SkillRepository {
    override suspend fun fetchBrowseSections(): Pair<List<ClawHubSkillCard>, List<ClawHubSkillCard>> =
        emptyList<ClawHubSkillCard>() to emptyList()

    override suspend fun searchSkills(query: String): List<ClawHubSkillCard> = emptyList()

    override suspend fun fetchSkillDetail(detailUrl: String): ClawHubSkillDetail =
        marketplaceUnavailable<ClawHubSkillDetail>()

    override suspend fun stageClawHubSkill(detail: ClawHubSkillDetail): StagedSkillReview =
        marketplaceUnavailable<StagedSkillReview>()

    override suspend fun stageLocalSkillPackage(uri: Uri): StagedSkillReview =
        marketplaceUnavailable<StagedSkillReview>()

    override fun installStagedSkill(
        review: StagedSkillReview,
        enable: Boolean,
        allowIncompatible: Boolean
    ) {
        marketplaceUnavailable<Unit>()
    }

    override fun deleteInstalledSkill(skillName: String) {
        marketplaceUnavailable<Unit>()
    }

    override fun cleanupStaging(stagingId: String) = Unit

    override fun listSkills(): List<SkillCatalogEntry> = skillsLoader.listSkills()

    override fun getSkill(name: String): SkillCatalogEntry? = skillsLoader.getSkill(name)

    private fun <T> marketplaceUnavailable(): T =
        throw UnsupportedOperationException("Skill marketplace is not available in kid edition")
}
