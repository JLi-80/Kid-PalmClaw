package com.palmclaw.ui.domain

import android.net.Uri
import com.palmclaw.skills.ClawHubClient
import com.palmclaw.skills.ClawHubSkillCard
import com.palmclaw.skills.ClawHubSkillDetail
import com.palmclaw.skills.SkillCatalogEntry
import com.palmclaw.skills.SkillInstallService
import com.palmclaw.skills.SkillsLoader
import com.palmclaw.skills.StagedSkillReview

class DefaultSkillRepository(
    private val skillsLoader: SkillsLoader,
    private val clawHubClient: ClawHubClient,
    private val skillInstallService: SkillInstallService
) : SkillRepository {
    override suspend fun fetchBrowseSections(): Pair<List<ClawHubSkillCard>, List<ClawHubSkillCard>> =
        clawHubClient.fetchBrowseSections()

    override suspend fun searchSkills(query: String): List<ClawHubSkillCard> =
        clawHubClient.searchSkills(query)

    override suspend fun fetchSkillDetail(detailUrl: String): ClawHubSkillDetail =
        clawHubClient.fetchSkillDetail(detailUrl)

    override suspend fun stageClawHubSkill(detail: ClawHubSkillDetail): StagedSkillReview =
        skillInstallService.stageClawHubSkill(detail)

    override suspend fun stageLocalSkillPackage(uri: Uri): StagedSkillReview =
        skillInstallService.stageLocalSkillPackage(uri)

    override fun installStagedSkill(
        review: StagedSkillReview,
        enable: Boolean,
        allowIncompatible: Boolean
    ) {
        skillInstallService.installStagedSkill(review, enable, allowIncompatible)
    }

    override fun deleteInstalledSkill(skillName: String) {
        skillInstallService.deleteInstalledSkill(skillName)
    }

    override fun cleanupStaging(stagingId: String) {
        skillInstallService.cleanupStaging(stagingId)
    }

    override fun listSkills(): List<SkillCatalogEntry> = skillsLoader.listSkills()

    override fun getSkill(name: String): SkillCatalogEntry? = skillsLoader.getSkill(name)
}
