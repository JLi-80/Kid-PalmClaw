package com.palmclaw.skills

import java.io.File

/**
 * Flavor-provided boundary for reading SKILL.md packages.
 *
 * The full flavor evaluates untrusted/workspace packages. The kid flavor only
 * marks bundled assets as trusted and rejects workspace packages.
 */
interface SkillDirectoryInspector {
    fun inspectDirectory(
        rootDir: File,
        source: SkillSource,
        enabled: Boolean,
        allowIncompatible: Boolean,
        manifest: InstalledSkillManifest? = null,
        assetPath: String? = null
    ): SkillCatalogEntry?

    fun evaluateBuiltin(
        frontmatter: Map<String, String>,
        metadataJson: org.json.JSONObject,
        relativePaths: List<String>
    ): SkillCompatibilityResult
}
