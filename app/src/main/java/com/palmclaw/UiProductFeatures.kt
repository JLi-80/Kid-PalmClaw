package com.palmclaw

/** UI-only exposure flags. Runtime authorization still uses CapabilityPolicy. */
internal data class UiProductFeatures(
    val mcpSettings: Boolean = true,
    val automationSettings: Boolean = true,
    val alwaysOnSettings: Boolean = true,
    val skillMarketplace: Boolean = true,
    val skillPackages: Boolean = true,
    val nonFeishuChannels: Boolean = true
)
