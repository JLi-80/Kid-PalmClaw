package com.palmclaw

import com.palmclaw.runtime.feature.DefaultMcpRuntimeFeature
import com.palmclaw.runtime.feature.RuntimeFeature
import com.palmclaw.runtime.feature.RuntimeFeatureContext

internal object FlavorComposition {
    fun createRuntimeFeatures(context: RuntimeFeatureContext): List<RuntimeFeature> =
        listOf(DefaultMcpRuntimeFeature(context))
}
