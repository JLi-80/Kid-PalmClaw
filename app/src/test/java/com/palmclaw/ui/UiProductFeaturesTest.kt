package com.palmclaw.ui

import com.palmclaw.BuildConfig
import com.palmclaw.FlavorComposition
import com.palmclaw.UiProductFeatures
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiProductFeaturesTest {
    @Test
    fun `kid exposes only the supported settings capabilities`() {
        val features = FlavorComposition.uiFeatures
        if (BuildConfig.KID_EDITION) {
            assertFalse(features.mcpSettings)
            assertFalse(features.automationSettings)
            assertFalse(features.alwaysOnSettings)
            assertFalse(features.skillMarketplace)
            assertFalse(features.skillPackages)
            assertFalse(features.nonFeishuChannels)
        } else {
            assertTrue(features.mcpSettings)
            assertTrue(features.automationSettings)
            assertTrue(features.alwaysOnSettings)
            assertTrue(features.skillMarketplace)
            assertTrue(features.skillPackages)
            assertTrue(features.nonFeishuChannels)
        }
    }

    @Test
    fun `hidden pages are unavailable while common pages remain available`() {
        val kid = UiProductFeatures(
            mcpSettings = false,
            automationSettings = false,
            alwaysOnSettings = false,
            skillMarketplace = false,
            skillPackages = false,
            nonFeishuChannels = false
        )
        assertFalse(SettingsPanelPage.AlwaysOn.isAvailable(kid))
        assertFalse(SettingsPanelPage.Cron.isAvailable(kid))
        assertFalse(SettingsPanelPage.Heartbeat.isAvailable(kid))
        assertFalse(SettingsPanelPage.Mcp.isAvailable(kid))
        assertTrue(SettingsPanelPage.Provider.isAvailable(kid))
        assertTrue(SettingsPanelPage.Channels.isAvailable(kid))
        assertTrue(SettingsPanelPage.Skills.isAvailable(kid))
        assertTrue(SettingsPanelPage.Runtime.isAvailable(kid))
        assertTrue(SettingsPanelPage.Guide.isAvailable(kid))
    }
}
