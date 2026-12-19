package com.palmclaw.skills

import java.io.File
import org.json.JSONObject

internal object KidSkillDirectoryInspector : SkillDirectoryInspector {
    override fun inspectDirectory(
        rootDir: File,
        source: SkillSource,
        enabled: Boolean,
        allowIncompatible: Boolean,
        manifest: InstalledSkillManifest?,
        assetPath: String?
    ): SkillCatalogEntry? = null

    override fun evaluateBuiltin(
        frontmatter: Map<String, String>,
        metadataJson: JSONObject,
        relativePaths: List<String>
    ): SkillCompatibilityResult = SkillCompatibilityResult(
        status = SkillCompatibilityStatus.Compatible,
        reasons = emptyList()
    )
}
