package com.palmclaw.runtime.alwayson

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal class DisabledAlwaysOnControl : AlwaysOnControl {
    override val status: StateFlow<AlwaysOnStatus> = MutableStateFlow(AlwaysOnStatus())

    override suspend fun setEnabled(enabled: Boolean) = Unit

    override suspend fun reconcile(trigger: AlwaysOnTrigger) = Unit
}
