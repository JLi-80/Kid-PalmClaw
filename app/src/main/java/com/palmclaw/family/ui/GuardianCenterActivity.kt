package com.palmclaw.family.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.palmclaw.AppContainer
import com.palmclaw.family.auth.GuardianUnlockResult
import com.palmclaw.family.model.FamilyElapsedClock
import com.palmclaw.family.model.GrantScope
import com.palmclaw.family.model.GuardianGrant
import com.palmclaw.family.model.MemberRole
import com.palmclaw.family.model.TurnAuthority
import com.palmclaw.family.usage.RoomUsagePolicyStore
import com.palmclaw.family.usage.UsagePolicy
import com.palmclaw.storage.entities.FamilyMemberEntity
import com.palmclaw.ui.theme.PalmClawTheme
import kotlinx.coroutines.launch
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
                })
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
    onLock: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val child = members.firstOrNull { it.role == "CHILD" }
    var used by remember { mutableStateOf(0L) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(child?.id) { if (child != null) used = container.usageLedger.getUsedMs(child.id, LocalDate.now()) }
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
    }
    Spacer(Modifier.height(12.dp))
    Button(onClick = onLock) { Text("立即锁定家长中心") }
}