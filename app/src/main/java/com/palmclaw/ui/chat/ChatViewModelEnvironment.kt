package com.palmclaw.ui

import com.palmclaw.AppContainer
import com.palmclaw.config.AppSession
import com.palmclaw.family.model.TurnAuthority

/**
 * Thin compatibility layer for [ChatViewModel] while dependency construction moves
 * to the process-level [AppContainer].
 */
internal class ChatViewModelEnvironment(
    private val container: AppContainer
) {
    private val dependencies = container.chatViewModelDependencies

    val storageMigration = container.storageMigration
    val chatRepository = dependencies.chatRepository
    val cronService = container.cronService
    val cronLogStore = container.cronLogStore
    val agentLogStore = container.agentLogStore
    val configStore = container.configStore
    val providerResolutionStore = container.providerResolutionStore
    val memoryStore = container.memoryStore
    val templateStore = container.templateStore
    val runtimeStatusSource = dependencies.runtimeStatusSource
    val runtimeExecutionGateway = dependencies.runtimeExecutionGateway
    val runtimeRefreshGateway = dependencies.runtimeRefreshGateway
    val runtimeControlService = container.runtimeControlService
    val channelBindingRuntimeProjector = container.channelBindingRuntimeProjector
    val channelRuntimeSnapshotSource = container.channelRuntimeSnapshotSource
    val gatewayStatusOverviewAssembler = container.gatewayStatusOverviewAssembler
    val channelDiscoveryService = container.channelDiscoveryService
    val emailAddressValidator = container.emailAddressValidator
    val heartbeatRuntimePort = container.uiHeartbeatRuntimePort
    val channelBindingService = dependencies.channelBindingService
    val attachmentTransferService = container.attachmentTransferService
    val skillRepository = dependencies.skillRepository
    val heartbeatDocFile = container.heartbeatDocFile
    val uiJson = container.uiJson
    val updateCheckClient = container.updateCheckClient
    val familyUsageGate = container.familyUsageGate

    suspend fun familyAuthorityProviderIsFamilyMode(): Boolean = container.familyRepository.isFamilyModeEnabled()
    suspend fun refreshFamilyCache() = container.familyRepository.refreshCache()
    fun familyCachedChildId(): String? = container.familyRepository.activeChildIdCached()
    fun familyDefaultSessionId(): String = familyCachedChildId()?.let { com.palmclaw.family.data.FamilySessionIds.forChild(it) } ?: AppSession.LOCAL_SESSION_ID
    fun familyModeEnabledCached(): Boolean = container.familyRepository.isFamilyModeEnabledCached()
    suspend fun isSessionAccessible(sessionId: String): Boolean {
        if (!container.familyRepository.isFamilyModeEnabledCached()) return true
        val child = container.familyRepository.activeChildIdCached() ?: return false
        return container.sessionRepository.getSession(sessionId)?.ownerMemberId == child
    }

    /** Family mode defaults to child authority; pre-family installs keep the legacy owner path. */
    val familyAuthorityProvider: suspend () -> TurnAuthority = {
        if (container.familyRepository.isFamilyModeEnabled()) {
            val child = container.familyRepository.members().firstOrNull { it.role == "CHILD" }
            if (child != null) TurnAuthority.localChild(child.id) else TurnAuthority.system()
        } else TurnAuthority.system()
    }
}
