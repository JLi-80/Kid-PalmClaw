package com.palmclaw.family.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.palmclaw.AppContainer
import com.palmclaw.companion.model.ChildProfile
import com.palmclaw.companion.model.CompanionArchetype
import com.palmclaw.companion.model.CompanionProfileDraft
import com.palmclaw.companion.model.CompanionResponseLength
import com.palmclaw.companion.model.CompanionStyle
import com.palmclaw.companion.model.ParentObservationNotes
import com.palmclaw.companion.prompt.CompanionPromptDiffer
import com.palmclaw.companion.prompt.CompanionPromptRenderer
import com.palmclaw.family.auth.GuardianUnlockResult
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.GrantScope
import com.palmclaw.family.model.GuardianGrant
import com.palmclaw.family.model.MemberRole
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.family.usage.RoomUsagePolicyStore
import com.palmclaw.family.usage.UsagePolicy
import com.palmclaw.family.safety.SafetySignalView
import com.palmclaw.family.voice.VoiceCaptureController
import com.palmclaw.family.voice.VoiceClip
import com.palmclaw.family.voice.VoiceTranscriptionConfig
import com.palmclaw.storage.entities.CompanionProfileVersionEntity
import com.palmclaw.storage.entities.FamilyMemberEntity
import com.palmclaw.storage.entities.GuardianAlertDestinationEntity
import com.palmclaw.ui.theme.PalmClawTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class GuardianCenterActivity : ComponentActivity() {
    private val container: AppContainer by lazy { AppContainer.from(application) }
    private val unlocked = mutableStateOf<GuardianGrant?>(null)

    override fun onStop() {
        super.onStop()
        container.guardianAuthManager.invalidateAll()
        unlocked.value = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PalmClawTheme(darkTheme = false) { GuardianCenterRoot(container, unlocked) }
        }
    }
}

@Composable
private fun GuardianCenterRoot(container: AppContainer, unlocked: androidx.compose.runtime.MutableState<GuardianGrant?>) {
    var loading by remember { mutableStateOf(true) }
    var enabled by remember { mutableStateOf(false) }
    var members by remember { mutableStateOf<List<FamilyMemberEntity>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun reload() {
        enabled = container.familyRepository.isFamilyModeEnabled()
        members = container.familyRepository.members()
        loading = false
    }
    LaunchedEffect(Unit) { reload() }

    Surface(modifier = Modifier.fillMaxSize().padding(20.dp)) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("PalmClaw 家长中心", style = MaterialTheme.typography.headlineSmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (loading) { Text("加载中…"); return@Column }
            if (!enabled) {
                SetupFamilyForm(container) { ok, message ->
                    if (ok) { error = null; scope.launch { reload() } } else error = message
                }
            } else if (unlocked.value == null) {
                UnlockGuardianForm(container, members) { result ->
                    when (result) {
                        is GuardianUnlockResult.Success -> unlocked.value = result.grant
                        GuardianUnlockResult.InvalidCredentials -> error = "PIN 不正确"
                        is GuardianUnlockResult.Locked -> error = "尝试过多，请稍后再试"
                        is GuardianUnlockResult.InvalidPinFormat -> error = result.message
                    }
                }
            } else {
                UnlockedCenter(container, unlocked.value!!, members, onLock = {
                    container.guardianAuthManager.invalidateAll(); unlocked.value = null
                }, onMembersChanged = { scope.launch { reload() } })
            }
        }
    }
}

@Composable
private fun SetupFamilyForm(container: AppContainer, onFinished: (Boolean, String) -> Unit) {
    var guardianName by remember { mutableStateOf("") }
    var childName by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Text("首次设置：创建主家长和孩子账号")
    OutlinedTextField(guardianName, { guardianName = it }, label = { Text("主家长姓名") })
    OutlinedTextField(childName, { childName = it }, label = { Text("孩子姓名") })
    OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(12) }, label = { Text("6–12 位家长 PIN") })
    Button(onClick = {
        scope.launch {
            runCatching { container.familyControlService.setupFamily(guardianName, childName, pin) }
                .onSuccess { onFinished(true, "") }
                .onFailure { onFinished(false, it.message ?: "设置失败") }
        }
    }) { Text("启用家庭模式") }
}

@Composable
private fun UnlockGuardianForm(container: AppContainer, members: List<FamilyMemberEntity>, onResult: (GuardianUnlockResult) -> Unit) {
    var selected by remember(members) { mutableStateOf(members.firstOrNull { it.role != "CHILD" }) }
    var pin by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Text("家长验证（孩子不能进入这里）")
    members.filter { it.role != "CHILD" }.forEach { member ->
        Button(onClick = { selected = member }) { Text(if (selected?.id == member.id) "✓ ${member.displayName}" else member.displayName) }
    }
    OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(12) }, label = { Text("家长 PIN") })
    Button(enabled = selected != null && pin.isNotEmpty(), onClick = {
        val guardian = selected ?: return@Button
        scope.launch { onResult(container.guardianAuthManager.unlock(guardian.id, pin)) }
    }) { Text("解锁家长中心") }
}

@Composable
private fun UnlockedCenter(
    container: AppContainer,
    grant: GuardianGrant,
    members: List<FamilyMemberEntity>,
    onLock: () -> Unit,
    onMembersChanged: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val child = members.firstOrNull { it.role == "CHILD" }
    var used by remember { mutableStateOf(0L) }
    var note by remember { mutableStateOf<String?>(null) }
    var builderOpen by remember { mutableStateOf(false) }
    var versions by remember(child?.id) { mutableStateOf<List<CompanionProfileVersionEntity>>(emptyList()) }
    var versionRefresh by remember { mutableStateOf(0) }
    var safetyRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(child?.id, versionRefresh) {
        if (child != null) {
            used = container.usageLedger.getUsedMs(child.id, LocalDate.now())
            versions = container.companionProfileRepository.listVersions(child.id)
        }
    }
    Text("已解锁：${members.firstOrNull { it.id == grant.memberId }?.displayName ?: "家长"}")
    Text("成员：${members.joinToString("、") { it.displayName + "(" + it.role.lowercase() + ")" }}")
    if (child != null) {
        Text("今日孩子对话用量：${used / 60000} 分钟")
        Button(onClick = {
            scope.launch {
                val guardian = members.first { it.id == grant.memberId }
                val role = runCatching { MemberRole.valueOf(guardian.role) }.getOrDefault(MemberRole.GUARDIAN)
                val authority = TurnAuthority.localGuardian(grant.memberId, grant, role)
                try {
                    container.familySettingsCommandHandler.run(authority) {
                        RoomUsagePolicyStore(container.database.familyDao()).put(UsagePolicy(child.id, true, 30))
                        note = "已设置每日 30 分钟"
                    }
                } catch (t: Throwable) { note = "无权限：${t.message}" }
            }
        }) { Text("设置每日 30 分钟额度") }
        note?.let { Text(it) }
        Button(onClick = { builderOpen = !builderOpen }) {
            Text(if (builderOpen) "收起伙伴设定" else "伙伴设定：和孩子一起选一个小伙伴")
        }
        if (builderOpen) CompanionBuilderPanel(container, grant, child, members) { versionRefresh++ }
        if (versions.isNotEmpty()) {
            Text("伙伴设定版本：")
            val active = versions.firstOrNull { it.status == "APPROVED" }?.id
            versions.take(5).forEach { version ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("v${version.versionNumber} · ${version.promptHash.take(8)}")
                    if (version.id != active) {
                        Button(onClick = {
                            scope.launch {
                                val guardian = members.first { it.id == grant.memberId }
                                val role = runCatching { MemberRole.valueOf(guardian.role) }.getOrDefault(MemberRole.GUARDIAN)
                                val authority = TurnAuthority.localGuardian(grant.memberId, grant, role)
                                try {
                                    container.companionProfileService.rollback(authority, child.id, version.id)
                                    note = "已恢复到 v${version.versionNumber}"
                                    versionRefresh++
                                } catch (t: Throwable) { note = "恢复失败：${t.message}" }
                            }
                        }) { Text("恢复") }
                    } else { Text("当前") }
                }
            }
        }
    }
    if (child != null) {
        SafetyAlertsPanel(container, grant, child, members, safetyRefresh) { safetyRefresh++ }
        AlertDestinationPanel(container, grant, members)
        MemberAdminPanel(container, grant, members, onMembersChanged)
        VoiceTranscriptionPanel(container)
        VoiceProfilePanel(container, grant, child)
    }
    Spacer(Modifier.height(12.dp))
    Button(onClick = onLock) { Text("立即锁定家长中心") }
}

@Composable
private fun CompanionBuilderPanel(
    container: AppContainer,
    grant: GuardianGrant,
    child: FamilyMemberEntity,
    members: List<FamilyMemberEntity>,
    onPublished: () -> Unit = {}
) {
    var name by remember { mutableStateOf(child.displayName) }
    var age by remember { mutableStateOf("") }
    var interests by remember { mutableStateOf("") }
    var companionName by remember { mutableStateOf("小爪") }
    var tone by remember { mutableStateOf("温暖、自然、不夸张") }
    var humor by remember { mutableStateOf("1") }
    var archetype by remember { mutableStateOf(CompanionArchetype.WARM_FRIEND) }
    var notes by remember { mutableStateOf("") }
    var stressors by remember { mutableStateOf("") }
    var calming by remember { mutableStateOf("") }
    var recentChanges by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var activePrompt by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(child.id) {
        activePrompt = container.companionProfileRepository.getActiveVersion(child.id)?.let { it.soulMd + "\n" + it.userMd }
        val draft = container.companionProfileRepository.getDraft(child.id) ?: return@LaunchedEffect
        name = draft.child.preferredName
        age = draft.child.ageYears?.toString().orEmpty()
        interests = draft.child.interests.joinToString("、")
        companionName = draft.style.companionName
        tone = draft.style.tone
        humor = draft.style.humorLevel.toString()
        archetype = draft.style.archetype
        draft.notes?.takeIf { it.enabled }?.let { n ->
            notes = n.energyNotes
            stressors = n.stressors.joinToString("、")
            calming = n.calmingStrategies.joinToString("、")
            recentChanges = n.recentChanges
        }
    }
    fun buildDraft(): CompanionProfileDraft = CompanionProfileDraft(
        child = ChildProfile(
            memberId = child.id,
            preferredName = name,
            ageYears = age.toIntOrNull(),
            interests = interests.split(',', '，').map { it.trim() }.filter { it.isNotBlank() }
        ),
        style = CompanionStyle(
            memberId = child.id, companionName = companionName, archetype = archetype,
            tone = tone, responseLength = CompanionResponseLength.SHORT, humorLevel = humor.toIntOrNull() ?: 1
        ),
        notes = if (notes.isBlank() && stressors.isBlank() && calming.isBlank() && recentChanges.isBlank()) null else ParentObservationNotes(
            memberId = child.id, enabled = true, energyNotes = notes,
            stressors = stressors.split(',', '，', '、').map { it.trim() }.filter { it.isNotBlank() },
            calmingStrategies = calming.split(',', '，', '、').map { it.trim() }.filter { it.isNotBlank() },
            recentChanges = recentChanges
        )
    )
    Text("伙伴设定（家长填写）", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(name, { name = it.take(20) }, label = { Text("孩子的称呼") })
    OutlinedTextField(age, { age = it.filter(Char::isDigit).take(2) }, label = { Text("年龄（选填）") })
    OutlinedTextField(interests, { interests = it.take(200) }, label = { Text("喜欢的事物（逗号分隔）") })
    OutlinedTextField(companionName, { companionName = it.take(20) }, label = { Text("伙伴名字") })
    OutlinedTextField(tone, { tone = it.take(200) }, label = { Text("希望的语气") })
    OutlinedTextField(humor, { humor = it.filter(Char::isDigit).take(1) }, label = { Text("幽默 0–3") })
    Text("角色类型：")
    CompanionArchetype.entries.forEach { item ->
        Button(onClick = { archetype = item }) { Text(if (archetype == item) "✓ ${item.label}" else item.label) }
    }
    OutlinedTextField(notes, { notes = it.take(500) }, label = { Text("家长观察·精力作息（可选，不是诊断）") })
    OutlinedTextField(stressors, { stressors = it.take(200) }, label = { Text("容易紧张的情境（逗号分隔）") })
    OutlinedTextField(calming, { calming = it.take(200) }, label = { Text("有效的安抚办法（逗号分隔）") })
    OutlinedTextField(recentChanges, { recentChanges = it.take(500) }, label = { Text("近期变化") })
    Button(onClick = {
        scope.launch {
            try {
                val guardian = members.first { it.id == grant.memberId }
                val role = runCatching { MemberRole.valueOf(guardian.role) }.getOrDefault(MemberRole.GUARDIAN)
                val authority = TurnAuthority.localGuardian(grant.memberId, grant, role)
                container.companionProfileService.saveDraft(authority, buildDraft())
                message = "草稿已保存"
            } catch (t: Throwable) { message = "草稿保存失败：${t.message}" }
        }
    }) { Text("保存草稿") }
    Button(onClick = {
        runCatching { CompanionPromptRenderer().render(buildDraft()) }
            .onSuccess {
                val next = it.soulMd + "\n" + it.userMd
                val diffText = activePrompt?.let { old -> CompanionPromptDiffer.summary(old, next) }
                preview = next + if (diffText != null) "\n\n—— 相对当前版本 ——\n" + diffText else ""
                message = null
            }
            .onFailure { message = it.message ?: "校验失败" }
    }) { Text("预览 USER.md / SOUL.md") }
    preview?.let { Text(it) }
    Button(onClick = {
        scope.launch {
            try {
                val guardian = members.first { it.id == grant.memberId }
                val role = runCatching { MemberRole.valueOf(guardian.role) }.getOrDefault(MemberRole.GUARDIAN)
                val authority = TurnAuthority.localGuardian(grant.memberId, grant, role)
                val saved = container.companionProfileService.publish(authority, buildDraft())
                message = "已发布 ${saved.versionNumber} 版"
                onPublished()
            } catch (t: Throwable) { message = "发布失败：${t.message}" }
        }
    }) { Text("确认并发布") }
    message?.let { Text(it) }
}

private fun guardianAuthority(grant: GuardianGrant, members: List<FamilyMemberEntity>): TurnAuthority {
    val role = members.firstOrNull { it.id == grant.memberId }
        ?.let { runCatching { MemberRole.valueOf(it.role) }.getOrNull() }
        ?: MemberRole.GUARDIAN
    return TurnAuthority.localGuardian(grant.memberId, grant, role)
}

private fun formatAlertTime(ms: Long): String =
    java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().toString()

@Composable
private fun SafetyAlertsPanel(
    container: AppContainer,
    grant: GuardianGrant,
    child: FamilyMemberEntity,
    members: List<FamilyMemberEntity>,
    refreshKey: Int,
    onChanged: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var signals by remember { mutableStateOf<List<SafetySignalView>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(child.id, refreshKey, reload) {
        signals = runCatching {
            container.guardianSafetyCenter.listSignals(guardianAuthority(grant, members), child.id)
        }.getOrElse {
            message = "读取失败：${it.message}"
            emptyList()
        }
    }
    Text("安全提醒（仅解锁后可见）", style = MaterialTheme.typography.titleMedium)
    if (signals.isEmpty()) Text("暂无安全提醒")
    signals.take(20).forEach { view ->
        val signal = view.signal
        Text("${signal.severity} · ${signal.category} · ${signal.status} · ${formatAlertTime(signal.createdAtMs)}")
        Text("证据：${signal.evidenceQuote}")
        val delivered = view.alerts.count { it.status == "DELIVERED" || it.status == "ACKNOWLEDGED" }
        Text("告警送达 $delivered / ${view.alerts.size}")
        if (signal.status == "OPEN") {
            Button(onClick = {
                scope.launch {
                    try {
                        container.guardianSafetyCenter.acknowledge(guardianAuthority(grant, members), signal.id)
                        message = "已确认该安全提醒"
                        reload++
                        onChanged()
                    } catch (t: Throwable) {
                        message = "确认失败：${t.message}"
                    }
                }
            }) { Text("确认已查看") }
        }
    }
    message?.let { Text(it) }
}

@Composable
private fun AlertDestinationPanel(
    container: AppContainer,
    grant: GuardianGrant,
    members: List<FamilyMemberEntity>
) {
    val scope = rememberCoroutineScope()
    var destinations by remember { mutableStateOf<List<GuardianAlertDestinationEntity>>(emptyList()) }
    var kind by remember { mutableStateOf("WEBHOOK") }
    var endpoint by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(grant.grantId, reload) {
        destinations = runCatching {
            container.guardianAlertDestinationService.list(guardianAuthority(grant, members))
        }.getOrElse { emptyList() }
    }
    Text("外部告警通道（可选）", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { kind = "WEBHOOK" }) { Text(if (kind == "WEBHOOK") "✓ Webhook" else "Webhook") }
        Button(onClick = { kind = "TELEGRAM" }) { Text(if (kind == "TELEGRAM") "✓ Telegram" else "Telegram") }
    }
    OutlinedTextField(
        endpoint,
        { endpoint = it.take(300) },
        label = { Text(if (kind == "WEBHOOK") "HTTPS Webhook 地址" else "Telegram chat id") }
    )
    if (kind == "TELEGRAM") {
        OutlinedTextField(token, { token = it.take(200) }, label = { Text("Telegram Bot Token（仅存安全存储）") })
    }
    Button(onClick = {
        scope.launch {
            try {
                val authority = guardianAuthority(grant, members)
                val created = if (kind == "WEBHOOK") {
                    container.guardianAlertDestinationService.addWebhook(authority, endpoint)
                } else {
                    container.guardianAlertDestinationService.addTelegram(authority, endpoint, token)
                }
                val verified = container.guardianAlertDestinationService.verify(authority, created.id)
                endpoint = ""
                token = ""
                message = if (verified) "已添加并验证告警通道" else "已添加告警通道，但验证未通过"
                reload++
            } catch (t: Throwable) {
                message = "添加失败：${t.message}"
            }
        }
    }) { Text("添加告警通道") }
    destinations.forEach { destination ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${destination.kind} · ${destination.endpoint} · ${if (destination.enabled) "启用" else "停用"} · ${if (destination.verifiedAtMs != null) "已验证" else "未验证"}")
            Button(onClick = {
                scope.launch {
                    try {
                        val verified = container.guardianAlertDestinationService.verify(
                            guardianAuthority(grant, members), destination.id
                        )
                        message = if (verified) "验证成功" else "验证失败：请检查地址或凭据"
                        reload++
                    } catch (t: Throwable) { message = "验证失败：${t.message}" }
                }
            }) { Text("验证") }
            Button(onClick = {
                scope.launch {
                    try {
                        container.guardianAlertDestinationService.setEnabled(
                            guardianAuthority(grant, members), destination.id, !destination.enabled
                        )
                        reload++
                    } catch (t: Throwable) { message = "操作失败：${t.message}" }
                }
            }) { Text(if (destination.enabled) "停用" else "启用") }
            Button(onClick = {
                scope.launch {
                    try {
                        container.guardianAlertDestinationService.remove(guardianAuthority(grant, members), destination.id)
                        message = "已删除告警通道"
                        reload++
                    } catch (t: Throwable) { message = "删除失败：${t.message}" }
                }
            }) { Text("删除") }
        }
    }
    message?.let { Text(it) }
}

@Composable
private fun MemberAdminPanel(
    container: AppContainer,
    grant: GuardianGrant,
    members: List<FamilyMemberEntity>,
    onMembersChanged: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var adminGrant by remember { mutableStateOf<GuardianGrant?>(null) }
    var pin by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    Text("成员管理（需再次验证）", style = MaterialTheme.typography.titleMedium)
    if (adminGrant == null) {
        OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(12) }, label = { Text("当前家长 PIN") })
        Button(onClick = {
            scope.launch {
                when (val result = container.guardianAuthManager.unlockAdmin(grant.memberId, pin)) {
                    is GuardianUnlockResult.Success -> { adminGrant = result.grant; message = "管理权限已开启" }
                    GuardianUnlockResult.InvalidCredentials -> message = "PIN 不正确"
                    is GuardianUnlockResult.Locked -> message = "尝试过多，请稍后再试"
                    is GuardianUnlockResult.InvalidPinFormat -> message = result.message
                }
            }
        }) { Text("再次验证") }
    } else {
        val activeAdmin = adminGrant!!
        Text("管理权限已开启（10 分钟）")
        val child = members.firstOrNull { it.role == "CHILD" }
        OutlinedTextField(name, { name = it.take(20) }, label = { Text("新家长称呼") })
        OutlinedTextField(relationship, { relationship = it.take(20) }, label = { Text("关系称谓（如 爸爸 / 妈妈，选填）") })
        OutlinedTextField(newPin, { newPin = it.filter(Char::isDigit).take(12) }, label = { Text("新家长 PIN（6–12 位数字）") })
        Button(onClick = {
            scope.launch {
                if (child == null) { message = "没有孩子成员"; return@launch }
                try {
                    val added = container.familyMemberAdminService.addGuardian(
                        guardianAuthority(activeAdmin, members), name, newPin, child.id, relationship
                    )
                    message = "已添加家长：${added.displayName}"
                    name = ""
                    newPin = ""
                    relationship = ""
                    onMembersChanged()
                } catch (t: Throwable) {
                    message = "添加失败：${t.message}"
                }
            }
        }) { Text("添加另一位家长") }
    }
    message?.let { Text(it) }
}

@Composable
private fun VoiceTranscriptionPanel(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var endpoint by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("whisper-1") }
    var apiKey by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        container.voiceTranscriptionSettings.load()?.let { config ->
            endpoint = config.endpoint
            model = config.model
            apiKey = config.apiKey.orEmpty()
            configured = true
        }
    }
    Text("语音转写配置（OpenAI-compatible）", style = MaterialTheme.typography.titleMedium)
    Text(if (configured) "当前：已配置，语音按钮可用" else "当前：未配置，语音按钮禁用（文本入口正常）")
    OutlinedTextField(endpoint, { endpoint = it.take(300) }, label = { Text("转写端点（例如 https://api.openai.com/v1）") })
    OutlinedTextField(model, { model = it.take(100) }, label = { Text("转写模型") })
    OutlinedTextField(apiKey, { apiKey = it.take(200) }, label = { Text("API Key（仅存安全存储）") })
    Button(onClick = {
        scope.launch {
            try {
                container.voiceTranscriptionSettings.save(
                    VoiceTranscriptionConfig(endpoint.trim(), apiKey.takeIf { it.isNotBlank() }, model.trim())
                )
                configured = container.voiceTranscriptionSettings.isConfigured()
                message = if (configured) "已保存转写配置" else "请填写转写端点"
            } catch (t: Throwable) { message = "保存失败：${t.message}" }
        }
    }) { Text("保存转写配置") }
    Button(onClick = {
        container.voiceTranscriptionSettings.clear()
        endpoint = ""
        model = "whisper-1"
        apiKey = ""
        configured = false
        message = "已清除转写配置"
    }) { Text("清除") }
    message?.let { Text(it) }
}

@Composable
private fun VoiceProfilePanel(container: AppContainer, grant: GuardianGrant, child: FamilyMemberEntity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { VoiceCaptureController(context) }
    var clips by remember { mutableStateOf<List<VoiceClip>>(emptyList()) }
    var recording by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var enrolledCount by remember { mutableStateOf(0) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(child.id, reload) {
        enrolledCount = runCatching { container.voiceTemplateStore.list().count { it.memberId == child.id } }.getOrDefault(0)
    }
    DisposableEffect(controller) { onDispose { controller.cancel() } }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch {
                val started = withContext(Dispatchers.IO) { controller.start() }
                recording = started
                if (!started) message = "无法开始录音"
            }
        } else {
            message = "需要麦克风权限"
        }
    }

    Text("声纹（可选，只做身份建议）", style = MaterialTheme.typography.titleMedium)
    Text(if (enrolledCount > 0) "已为该孩子保存声纹模板（$enrolledCount）" else "尚未保存声纹模板")
    Text("样本：${clips.size} / 5（需要 3–5 段，每段约 1–3 秒）")
    Button(onClick = {
        if (!recording) {
            permissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
        } else {
            scope.launch {
                val clip = withContext(Dispatchers.IO) { controller.stop() }
                recording = false
                if (clip == null) message = "没有录到有效声音"
                else if (clips.size >= 5) message = "样本已满 5 段"
                else clips = clips + clip
            }
        }
    }) { Text(if (recording) "停止录音" else "添加录音样本") }
    Button(
        onClick = {
            scope.launch {
                try {
                    val result = container.voiceIdentityService.enroll(child.id, grant, clips)
                    if (result.accepted) {
                        message = "声纹已保存（${result.sampleCount} 段）"
                        clips = emptyList()
                        reload++
                    } else {
                        message = "录入失败：${result.reason ?: "未知原因"}"
                    }
                } catch (t: Throwable) {
                    message = "录入失败：${t.message}"
                }
            }
        },
        enabled = clips.size in 3..5
    ) { Text("保存声纹") }
    if (clips.isNotEmpty()) Button(onClick = { clips = emptyList(); message = null }) { Text("清空样本") }
    message?.let { Text(it) }
}
