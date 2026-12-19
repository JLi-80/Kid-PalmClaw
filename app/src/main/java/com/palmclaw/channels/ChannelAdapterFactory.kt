package com.palmclaw.channels

import com.palmclaw.config.SessionChannelBinding

internal fun interface ChannelAdapterFactory {
    fun create(bindings: List<SessionChannelBinding>): List<ChannelAdapter>
}
