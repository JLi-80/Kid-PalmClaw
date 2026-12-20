# PalmClaw 家庭模式（kid edition）实现说明

当前状态（2026-12-19）：家庭模式主链路与 kid 物理瘦身主阶段已完成；完整回归与已验证边界见文末“kid 瘦身第六步”，较早章节中的“未完成”项按时间顺序保留，最新状态以文末为准。

## 第一阶段已落地（历史记录）

- `com.palmclaw.family.model`：`ActorContext`、`TurnAuthority`、`GuardianGrant`、`Capability` 与 `AuthorizationDecision`。权限只来自宿主对象，不从提示词或模型输出读取。
- `family.policy.DefaultCapabilityPolicy`：孩子固定白名单 + 家长须持短时、同成员、未过期、具 scope 的 grant；`UNCLASSIFIED` 永远拒绝。`ToolCapabilityResolver` 对工具动作分类（含 `device/open_url` 与其它 device 动作的区分）。
- `family.auth.GuardianAuthManager`：PBKDF2-HMAC-SHA256 PIN verifier、失败退避、内存 grant、10 分钟过期；`FamilyControlService` 首次家庭建立与审计。
- Room v7（`app/schemas/.../7.json`）：家庭状态、成员、关系、凭据、usage 三表、safety、destination、alert、voice profile、audit；`sessions.ownerMemberId`、`messages.actorMemberId/turnId` 为可空，旧数据留未归属。`MIGRATION_6_7` 只建新表/加列。
- `ToolRegistry.toToolSpecList(authority)` 过滤可见工具；`execute(call, authority)` 在 `tool.run` 前返回结构 `permission_denied`。`AgentLoop.run` 把显式 `authority` 传到两处；`GatewayRuntime.runUserMessageWithAuthority` 逐级透传；`ChatViewModel` 家庭模式传本地孩子，未启用家庭模式仍走 legacy owner。
- `UsageEvaluator`/`UsageGate`/`UsageLease`：每日分钟、可选时段、跨午夜拆分、extension、单调时钟 checkpoint。`ChatViewModel.sendMessageInternal` 在家庭模式孩子输入前 check，使用 lease 的 finally 结算。
- `LexiconSafetyDetector`、`SafetySignalRecorder`、`SafetyPipeline`：四类信号的本地高精度规则、10 分钟桶去重、固定安全确认文案。Gateway 在本地孩子输入时先检测，`CRITICAL` 直接写安全回复并跳过工具 Agent loop。
- `VoiceSuggestionPolicy`/`VoiceIdentityVerifier` 接口：声纹只返回建议、不能产生 grant；目前是接口和假实现，未接模型推理。
- `GuardianCenterActivity` 基础页面：首次家庭设置、家长 PIN 解锁、解锁后显示成员/当日用量并可设 30 分钟额度；`MainActivity` 的抽屉有入口；`onStop` 清 grant。
- 构建变体 `edition=full|kid`，`BuildConfig.KID_EDITION` 时关闭 MCP/automation runtime 并过滤部分跨会话工具。

## 第一阶段未完成项（历史记录，后续章节已覆盖其中多项）

- `kid` 的 MCP、ClawHub、Cron/Heartbeat、Always-on、完整 channel、Office/PDF 解析仍未物理移到 `src/full`，依赖也仍在 common classpath；APK 大小未测量。此轮只落了 flavor 与运行时开关。若直接发布 kid，瘦身收益尚未兑现。
- 家庭模式现有 guardian 是第一位主家长；多家长 UI/成员管理/添加第二家长未做。完整 `voice` 模型、音频采集、ASR、ONNX 依赖未做。
- Safety 的 LLM 结构化分类器、输出前检测、通知 sender、告警重试/确认 UI 未接；目前是 rule baseline + DB pipeline + in-memory sender。
- 数据隔离只有 DAO 过滤方法和 schema；`ChatRepository` 仍读全量 session，memory/workspace per-member 尚未改到物理路径。二阶段需把 `SessionDao.observeByOwner` 与 `MemoryScope` 接到 UI。
- `SettingsCommandHandler` 已建立但没有逐个替换 `ChatViewModel` 的所有 `ConfigStore` 保存方法；不可把本版本当成完整权限门禁上线。
- Android instrumentation 未在新环境执行；仅编译了 androidTest（含新增 `AppDatabaseFamilyMigrationTest`）。需真机/模拟器跑 Room migration 和 UI。
## 2026-12-19 第二批施工进展

已落：
- `ChatViewModel` 的设置保存入口在家庭模式被 `blockIfFamilySettingsLocked` 拒绝；`ChatScreen` 的设置入口转家长中心。
- 家庭 setup 创建孩子的 `child:<id>:main` 会话并写 `ownerMemberId`；`ChatViewModel` 的 session list 走 `observeSessionsFor(childId)`，`ChatSessionCoordinator` 的家庭 fallback 不再指向 `local`。
- UsageGate 从 ChatViewModel 下移到 `GatewayRuntime.executeAgentTurnLocked`：admission + lease，`AgentLoop.run(beforeRound=...)` 每轮检查；`finally` settle。
- Room v8 + `com.palmclaw.companion`：结构化 profile/style/optional parent notes、版本/状态表、renderer、repository、`CompanionProfileService`。
- `AgentLoop.buildBootstrapPolicyTemplate(authority)` 对 LOCAL_CHILD 读取 active companion version；无版本走原 kid template。
- `GuardianCenterActivity` 加最小“伙伴设定”表单：填写称呼/年龄/兴趣/伙伴名/语气/幽默 → 预览 rendered USER.md/SOUL.md → 发布。
- 新增 `FamilyScopeGuard`、`FamilyScopeGuardTest`、`SettingsCommandHandlerTest`、`CompanionPromptRendererTest`、v8 migration 链。

仍未完成（不能对外称全量交付）：
- `GatewayRuntime.runUserMessage` / 一些入口仍保留 `TurnAuthority.system()` 默认值；需去掉才能完成 1.2 的强制闭合。
- 设置写入仅拦 ChatViewModel 入口；ConfigStore 的其他直写路径、RuntimeControlService/工具入口还需要统一改造。
- 只过滤 session list；MessageRepository/附件/MemoryStore/workspace 的 `FamilyScopeGuard` 尚未全接；`MemoryStore` 路径未按 member 分。
- Companion v8 的仓库层未加入 Room instrumented 实际运行；wizard 只覆盖 core 字段，缺家长观察子步骤、草稿/版本列表/回滚 UI、LLM suggest。
- 其余上一期未完成仍存在：slimming 未物理移出，voice/alert/多家长 UI 未做。
## 0820 后续施工

- Gateway runUserMessage 的 authority 改为 nullable：家庭模式下 null 直接抛 FAMILY_AUTHORITY_REQUIRED，未启用家庭模式才 fallback system。
- MemoryStore 加可选 scopeId -> memory/members/<id>/MEMORY.md；AgentLoop/Consolidator 对孩子传 memberId；memory tools context 通过 session owner 取 scope。
- 仍需补：附件/workspace 全链路、其他 ConfigStore 直写点、正式的 scope 单元测试；这些未提交。


## ConfigStore write audit (2026-12-19)

| Path | Classification | Decision |
|---|---|---|
| RuntimeControlPersistence.saveAppConfig/saveHeartbeatConfig/saveChannelsConfig/saveSessionChannelBinding | user setting | guarded by legacyWriteBlocked |
| ConfigStoreChannelBindingService write methods | user setting | guarded by legacyWriteBlocked |
| ConfigStoreRuntimeModeConfigGateway.saveAlwaysOnConfig | user setting | guarded by legacyWriteBlocked |
| ChatViewModel save*Settings / setActiveProviderConfig / deleteProviderConfig | user setting | guarded by blockIfFamilySettingsLocked |
| GatewayRuntime.persistCronSettings / setCronEnabledFromTool | user setting via capability-gated tool | ToolCapabilityResolver maps cron to SETTINGS_WRITE; child denied before run; no extra legacy gate |
| GatewayRuntime.applyGatewayRuntimeConfig enabled reconciliation | derived runtime state | not a user intent; may save only recomputed value |
| Heartbeat timestamps, token usage, auto-update check timestamps | operational metadata | not settings; exempt |


## 2026-12-19 安全告警投递（Guardian alerts）

已落：
- `GuardianAlertDispatcher`（`GuardianAlertStore` / `RoomGuardianAlertStore`）：信号先写 `guardian_alerts` 行再投递；每个 active guardian 一条本地 alert，`destinationId` 非空时走 `GuardianDestinationSender`。状态 PENDING → DELIVERED / RETRY / FAILED，记录 attemptCount、lastAttemptAtMs、deliveredAtMs；退避 30s / 2min / 10min / 1h，最多 5 次。`retryDue()` 在启动时及进程内 15s 泵里扫描 PENDING/RETRY。
- `LocalGuardianNotifier`：独立 `palmclaw_guardian_safety` 高优先级 channel，锁屏 `VISIBILITY_PRIVATE` + publicVersion 只有“重要提醒，请打开 PalmClaw”，点击进 `GuardianCenterActivity`（已在 AndroidManifest 注册，之前漏注册）；无通知权限/渠道被关时返回 false 进入重试。
- `SafetyPipeline.inspect`：HIGH/CRITICAL 信号自动 dispatch，REVIEW 只入库。`SafetySignalRecorder` 去重 key 去掉 severity，严重度升级（更严重）新建信号，同/低严重度合并。
- 新单测：`GuardianAlertDispatcherTest`（每 guardian 一条、幂等、REVIEW 不派发、退避 5 次、destination）、`SafetySignalRecorderTest`（合并/升级/桶边界、pipeline 仅 high+critical 派发）。

未做/仍需：`GuardianDestinationSender` 的 HTTPS Webhook 与 Telegram 单向发送实现；`guardian_alert_destinations` 配置与验证 UI；家长中心安全事件列表/确认；文字指向某位监护人时的排除逻辑。

## 2026-12-19 外部告警通道与家长中心安全事件

- `HttpGuardianDestinationSender`（`GuardianAlertHttpTransport` / `OkHttpGuardianAlertHttpTransport`）：WEBHOOK 走 HTTPS JSON（category/severity/childName/time/evidenceQuote ≤120/signalId），TELEGRAM 走 Bot API `sendMessage`（token 由 secretRef 解析）；只出站，拒绝非 HTTPS，默认不跟随重定向。
- `GuardianAlertSecretStore` / `SecureGuardianAlertSecretStore`：Telegram token 存 SecureStringStore（Android Keystore 加密），不写 Room。
- `GuardianSafetyCenter`：`listSignals`（CENTER_READ）与 `acknowledge`（POLICY_EDIT：safety_signals→ACKNOWLEDGED、guardian_alerts.acknowledgedAtMs、audit）。`GuardianAlertDestinationService`：家长中心增删启停 WEBHOOK/TELEGRAM destination。
- `GuardianCenterActivity` 解锁后新增安全提醒列表（证据、送达计数、确认）与外部告警通道配置表单。
- GatewayRuntime 的输入/输出安全检测补上 `recentContext`（最近 8 条消息）。
- 新单测 `HttpGuardianDestinationSenderTest`、`GuardianSafetyCenterTest`。
- 未做：destination 发送验证（verifiedAtMs）、多 guardian UI、点名某位 guardian 的排除、Voice。

## 2026-12-19 告警通道验证

- `GuardianDestinationSender.sendVerification` 默认 false，`HttpGuardianDestinationSender` 实现 WEBHOOK 小探针（`palmclaw.guardian_alert.test`）与 TELEGRAM 固定测试文案。
- `GuardianAlertDestinationService.verify(authority, id)`：走 grant 门禁，探针成功才把 `guardian_alert_destinations.verifiedAtMs` 写成当前时间。
- 家长中心告警通道显示「已验证 / 未验证」，有「验证」按钮；新增通道后自动验证一次。
- 新单测：`HttpGuardianDestinationSenderTest` 增加 verification 用例，`GuardianSafetyCenterTest` 增加 verify 用例。

## 2026-12-19 多家长成员管理

- `GuardianAuthManager.unlock(..., scopes)` + `unlockAdmin`：再次验证后签发含 `MEMBER_ADMIN` / `CREDENTIALS` 的高权限 grant；默认 unlock 仍只有 `CENTER_READ` / `POLICY_EDIT`。
- `FamilyMemberAdminService`（`FamilyMemberAdminPort` / `RoomFamilyMemberAdminPort`）：`addGuardian`（需 FAMILY_ADMIN + CREDENTIALS，创建 GUARDIAN 成员、连接孩子、设 PIN、写 audit）、`setMemberActive`（不能停用 OWNER_GUARDIAN）。
- `FamilyRepository.setMemberActive` 落地成员启停。
- `GuardianCenterActivity` 新增「成员管理（需再次验证）」面板：再次输入当前家长 PIN 后才显示「添加另一位家长」表单（称呼 + PIN）。
- 新单测 `FamilyMemberAdminServiceTest`：管理员 grant 可添加第二位家长并设置 PIN / 连接孩子；默认 grant 与孩子身份被拒；OWNER_GUARDIAN 受保护。

## 2026-12-19 监护人名排除与公共求助提示

- `GuardianAlertDispatcher.dispatch(signal, sourceText)`：若文本包含某位 guardian 的 displayName（忽略大小写与空格），该 guardian 不创建 local/destination alert，其他 guardian 照常；`SafetyPipeline.inspect` 把 `request.text` 传进去。
- `SafetyPipeline.confirmationText` 追加公共求助提示：「如果不想联系家人，也可以找其他可信任的大人（老师、邻居等）或拨打当地紧急服务。」
- 新单测：`GuardianAlertDispatcherTest` 覆盖点名排除、唯一 guardian 被点名时无收件人、大小写/空格匹配。
- 局限：目前按 displayName 字面匹配——若家长的 displayName 不是孩子口中的称谓（如填「张伟」而文本说「爸爸」），仍需后续称谓字段支持。

## 2026-12-19 成员关系称谓（relationshipLabel）

- `family_members` 增加可空 `relationshipLabel`（孩子口中的称谓，如「爸爸」「妈妈」）；Room 版本升至 9，`MIGRATION_8_9` 只做 `ALTER TABLE family_members ADD COLUMN relationshipLabel TEXT`，新增 `9.json` schema。
- `FamilyRepository.addMember`、`FamilyMemberAdminService.addGuardian` 支持 relationshipLabel；家长中心添加第二位家长时增加「关系称谓」输入框。
- `GuardianAlertStore.getGuardianAlertNames(memberId)` 返回 displayName + relationshipLabel；`GuardianAlertDispatcher` 任一匹配即排除该 guardian。
- 新单测：relationshipLabel 也能触发点名排除。
- androidTest 迁移链追加 `MIGRATION_8_9`，并在迁移测试中检查新列存在。

## 2026-12-19 声纹模板加密与注册/校验核心

- `VoiceTemplateCipher` / `AndroidKeystoreVoiceTemplateCipher`：模板用 Android Keystore AES-GCM 加密后存 `voice_profiles.embeddingCiphertext`；`RoomVoiceTemplateStore` 负责加密读写（含 `getAllVoiceProfiles` DAO）。
- `VoiceIdentityService`（实现 `VoiceIdentityVerifier`）：`enroll` 需有效 guardian grant，3–5 段质量门 + 片段间 cosine 一致性门（0.70）+ 归一化均值模板；`verify` 只返回 `IdentitySuggestion`，按 `VoiceSuggestionPolicy` 的分数+margin 阈值判定，低质量直接不匹配。
- `VoiceEmbeddingExtractor` 接口留给 WeSpeaker ONNX 实现（本轮仍是接口，无模型）。
- 新单测 `VoiceIdentityServiceTest`：无效 grant、质量/一致性拒绝、模板归一化、接受/歧义/低质量、无模板不匹配。
- 仍未做：ONNX 推理实现、AudioRecord 采集与 VAD、OpenAI-compatible ASR、家长中心注册 UI。

## 2026-12-19 语音采集与转写适配

- `VoicePcmCodec`：Android 16-bit little-endian PCM ↔ [-1,1] float 样本互转；`VoiceSilenceTrimmer`：20ms 帧 RMS 阈值 + 100ms padding 的静音裁剪。
- `VoiceCaptureController`：AudioRecord 16 kHz / 16-bit / mono 内存采集，最长 60 秒，无需写入文件；无 RECORD_AUDIO 权限时 start() 返回 false。
- `VoiceWavEncoder`：RIFF/WAVE 44 字节头 + PCM 编码。
- `SpeechTranscriber` / `UnavailableSpeechTranscriber`；`OpenAiCompatibleSpeechTranscriber` + `VoiceTranscriptionHttpTransport`：multipart 上传 `voice.wav` 到 `/audio/transcriptions`，Bearer apiKey 可选，未配置或失败返回 null（调用方据此禁用语音按钮）。
- 新单测 `VoiceCaptureAudioTest`：PCM 往返、静音裁剪、WAV 头、multipart 请求与解析、未配置/错误返回 null。
- 仍未做：WeSpeaker ONNX 嵌入实现、家长中心声纹注册 UI、语音入口接线、转写配置项。

## 2026-12-19 ONNX 声纹嵌入与模型完整性

- 新增 `VoiceModelSpec`（modelId / modelVersion / expectedSha256 / inputName / outputName）与 `VoiceModelIntegrity`（SHA-256 校验）。
- 新增 `OnnxVoiceEmbeddingExtractor`（Android ONNX Runtime 1.20.0，`onnxruntime-android` 依赖）：模型字节先过 SHA-256，校验失败/缺失返回 null；`OrtSession` 懒加载；把 16 kHz 波形作为 [1,N] 输入张量，取 outputName 输出为 embedding。
- 新单测 `VoiceModelIntegrityTest`：已知 SHA-256 向量、校验失败 fail-closed。
- 仍未做：家长中心声纹注册 UI、语音入口接线、转写配置 UI、WeSpeaker 权重资产与 fbank 特征契约。

## 2026-12-19 转写配置与语音服务接线

- `VoiceTranscriptionSettingsCodec`（纯 JSON 编解码）+ `VoiceTranscriptionSettingsStore`：endpoint/model/apiKey 用 `SecureStringStore` 保存，`isConfigured()` 决定语音按钮是否可用。
- `AppContainer` 组装 `voiceTemplateStore`、`voiceTranscriptionSettings`、`speechTranscriber`（`OpenAiCompatibleSpeechTranscriber`）与 `voiceIdentityService`（未配置模型时用 `UnconfiguredVoiceEmbeddingExtractor` fail-closed）。
- `GuardianCenterActivity` 新增「语音转写配置」面板：端点 / 模型 / API Key，保存、清除并显示当前是否已配置。
- 新单测 `VoiceTranscriptionSettingsCodecTest`：往返一致、空/坏 JSON 为 null。
- 仍未做：语音入口接到 ChatViewModel、家长中心声纹注册 UI、ONNX 模型资产。

## 2026-12-19 语音入口接到 ChatViewModel

- 新增 `VoiceInputState`（available / recording / transcribing / error）与 `mergeVoiceTranscript` 纯函数。
- `ChatViewModel` 新增 `voiceInputState` StateFlow 及 `refreshVoiceInputState` / `startVoiceInput` / `stopVoiceInput`：录音、`speechTranscriber.transcribe`、把转写文本合并回 composer input；未配置转写时给错误提示不录音。
- `ChatScreen` 收集 `voiceInputState`、`VoiceTranscriptionSettings` 可用性刷新（LifecycleResumeEffect）、`RECORD_AUDIO` 权限 launcher；`ChatConversationPane` → `ChatComposerBar` 传 voice 状态，配置后显示麦克风按钮（录音中显示停止）。
- `UiPreferences` 增加 3 条中文文案；新单测 `VoiceInputTranscriptTest`。
- 仍未做：家长中心声纹注册 UI、WeSpeaker 模型资产、fbank 特征、kid 物理瘦身。

## 2026-12-19 家长中心声纹注册 UI

- `GuardianCenterActivity` 解锁后新增「声纹（可选，只做身份建议）」面板：`VoiceCaptureController` 录音样本（3–5 段，最长 60s）、样本计数、清空、保存声纹；`RECORD_AUDIO` 权限 launcher；显示是否已保存模板。
- 保存走 `voiceIdentityService.enroll(child.id, grant, clips)`，成功清空样本并刷新已保存模板数；失败显示 `VoiceEnrollmentResult.reason`。
- 当前 `voiceIdentityService` 使用 `UnconfiguredVoiceEmbeddingExtractor`，在 WeSpeaker ONNX 模型资产接入前会显示 `embedding_failed`，不会伪造成功。
- 未新增单测（UI 面）；仍待：WeSpeaker 模型资产 / fbank 特征、kid 物理瘦身。

## 2026-12-19 声纹特征与模型资产装载

- 新增 `VoiceFeatureMatrix` / `VoiceFeatureExtractor`: `RawWaveformFeatureExtractor`（默认 [1,N]）与 `VoiceFbankExtractor`（25ms 窗 / 10ms 步 / 512 FFT / 80 mel，log-mel，纯 Kotlin）。
- `OnnxVoiceEmbeddingExtractor` 接受 `featureExtractor`，张量形状改为 [1, frames, features]。
- 新增 `VoiceModelAssetLoader`：从 `filesDir/voice/wespeaker_resnet.onnx` + `wespeaker_resnet.sha256` 读取模型，校验 64 hex sha；缺失时返回 null，AppContainer 回退 `UnconfiguredVoiceEmbeddingExtractor`（fail-closed）。
- 新单测 `VoiceFeatureExtractorTest`：1s 440Hz 正弦帧矩阵、静音/短输入、Raw 契约。
- 仍未做：把实际 WeSpeaker 权重放进 filesDir（需要用户/发布提供）、kid 物理瘦身。

## 2026-12-19 kid 瘦身第一步：移除 icu4j

- `WorkspaceTextCodec`：用 `LightweightCharsetDetector` 替代 `IcuLegacyCharsetDetector`（UTF-8 严格解码 + 轻量 Big5/GB18030/Shift_JIS/windows-1252 严解码/可打印率打分），并删除 `com.ibm.icu:icu4j:78.3` 依赖。
- `kidDebugRuntimeClasspath` 已无 icu4j；`assembleFullDebug` / `assembleKidDebug` 当前 APK 均 145,072,497 字节——其它 common classpath 依赖（MCP/Ktor、PDF/Office、飞书、JavaMail、WorkManager、ONNX）尚未迁移，kid 物理瘦身收益还未兑现。
- 其它 TODO：MCP、ClawHub、cron、heartbeat、always-on、channels 的 `src/full` 迁移与 `RuntimeFeature` 边界仍待做。

## 2026-12-19 kid 瘦身第二步：移除 WorkManager

- `CronDispatchWorker` / `HeartbeatDispatchWorker` 从 `CoroutineWorker` 改为 alarm 驱动的轻量协程调度对象（保留 cancellation 捕获与 rethrow 语义）。
- `AlwaysOnHealthCheckWorker` 改为 AlarmManager + 新 `AlwaysOnHealthCheckReceiver`（已在 AndroidManifest 注册）；保留 watchdog/recovery 共享状态 flag。
- 删除 `androidx.work:work-runtime-ktx:2.11.1`；`kidDebugRuntimeClasspath` 无 work-runtime。
- 更新 `BackgroundWorkerCancellationGuardTest` 为 source-level cancellation guard（覆盖三个 worker）。
- APK 目前 full / kid 均为 145,072,125 字节（WorkManager 移除收益很小，其余 common 依赖尚未迁走）。
- 按要求保留飞书通道，本轮未动 channels；其余 channel / MCP / ClawHub / cron / heartbeat / always-on 的 src/full 迁移仍待做。

## 2026-12-19 kid 瘦身第三步：重依赖按风味拆分

- `app/build.gradle.kts` 把以下依赖从 `implementation` 改为 `compileOnly` + `add("fullImplementation", ...)`：`io.modelcontextprotocol:kotlin-sdk-client`、`io.ktor:ktor-client-okhttp`、`pdfbox-android`、`odfdom-java`、`poi`/`poi-ooxml`/`poi-scratchpad`/`xmlbeans`、`android-mail`/`android-activation`；`testImplementation` 保留这些依赖以编译两风味的单元测试。
- `LocalFileReadSupport` 新增 `BuildConfig.KID_EDITION` 守卫：kid 下 Office/PDF 格式直接返回 `kid_unsupported_document_format` Unsupported（不再进入 heavy parser）；10 个 Office 单测在 kid 用 `Assume.assumeFalse(KID_EDITION)` 跳过。
- `kidDebugRuntimeClasspath` 现在对 io.ktor / modelcontextprotocol / pdfbox / odfdom / poi / xmlbeans / android-mail / androidx.work / icu4j 全部 0 命中；full 仍有。
- APK: full 145,072,125 → kid 144,611,190（首次出现 kid-only 缩减 -460,935 B）。
- 仍未做：`RuntimeFeature`/`FlavorComposition` 正式边界、`src/full` 迁移、MCP/ClawHub/cron/heartbeat/always-on/非飞书 channel 代码物理迁移。

## 2026-12-19 kid 瘦身第四步：RuntimeFeature 边界与 MCP 物理迁移

- 新增 common 层 `runtime.feature.RuntimeFeature` / `RuntimeFeatureContext` 与 `McpRuntimeFeature` 契约；`FlavorComposition` 分别在 `src/full` 与 `src/kid` 提供实现。`GatewayRuntime` 不再直接构造或引用 `DefaultMcpRuntimeLifecycle`，只管理特性列表、启动/重载/关闭与采集状态。
- MCP 的 SDK 传输、生命周期、Agent 工具、连接重试和响应大小限制源码已迁至 `app/src/full/java/com/palmclaw/mcp`；common 仅保留不依赖官方 SDK 的配置策略、协议中立契约与快照模型。kid 的 `FlavorComposition` 返回空特性列表，不加载 MCP 生命周期。
- `GatewayRuntimeDependencies` / `AppContainer` 不再携带 `McpTransportClientFactory` 或 `McpNetworkAvailability`；`GatewayRuntimeSupervisor` 不再用 `enableMcp` 布尔开关模拟风味。kid 的 Gradle 运行时依赖检查仍为 0 命中的 `io.modelcontextprotocol` 与 `io.ktor`。
- MCP 专属生命周期、连接重试和 SDK 兼容测试迁移到 `app/src/testFull`；本轮回归结果：full 820 tests / 0 failures / 3 skipped，kid 772 tests / 0 failures / 13 skipped，`compileFullDebugAndroidTestKotlin`、`assembleFullDebug`、`assembleKidDebug` 均通过。
- APK 本轮不因源码搬移显著变化（full 145,072,125 B，kid 144,611,190 B）；下一步继续迁移 Cron/Heartbeat、Always-on、ClawHub 与非飞书渠道，并保留飞书通道。

## 2026-12-19 kid 瘦身第五步：ClawHub 与非飞书渠道迁移

- ClawHub 客户端、技能包安装、校验、兼容性评估及市场下载实现迁至 `src/full`；common 保留 `SkillDirectoryInspector` 窄接口、技能展示模型和 `SkillRepository` 契约。kid 的 `KidSkillDirectoryInspector` 只信任内置 asset 技能，`KidSkillRepository` 市场能力 fail-closed。
- 飞书适配器、身份/诊断/生命周期与渠道网关框架继续留在 common；Discord、Slack、Telegram、Email、WeCom 适配器及其诊断/恢复/发现实现迁至 `src/full`。kid 的渠道工厂只构造 `FeishuChannelAdapter`，其它渠道发现入口返回不可用错误。
- 渠道运行时快照、配置模型、投影器和飞书网关能力仍在 common，因此 kid 保留飞书通道但不存在其它渠道实现。JavaMail/activation 相关源码引用只出现在 `src/full`。
- 组合根不再直接构造 Telegram/Email/ClawHub 具体类型，改为调用 `FlavorComposition`；渠道与市场专属测试迁至 `src/testFull`。常规全量回归：full 820 tests / 0 failures / 3 skipped；kid 743 tests / 0 failures / 13 skipped。
- 下一步：Cron/Heartbeat 自动化与 Always-on 移至 full，并将对应 Manifest 组件迁入 full 清单。

## 2026-12-19 kid 瘦身第六步：Cron/Heartbeat 与 Always-on 迁移

- `CronService`、`CronRepository`、`CronLogStore`、Cron/Heartbeat 接收器与调度 Worker、`AutomationRuntimeLifecycle`、Cron 工具实现迁至 `src/full`；common 只保留 `CronTypes`、`CronConfigUpdate`、`CronJobUpdate` 模型以及 `CronRuntimeService` / `CronLogAccess` / `HeartbeatRuntimeScheduler` 端口。
- `GatewayRuntime` 通过 `AutomationRuntimeFeature` 与 `AutomationTurnRunner` 委托 Cron/Heartbeat 生命周期和 Agent 轮次；kid 的 `FlavorComposition` 注入 no-op scheduler，禁用 Cron 工具与 heartbeat 工具，不创建外部调度器。
- `AlwaysOnCoordinator`、恢复策略、Shell 注册表、Android 平台适配、网关可用性适配、服务壳与接收器迁至 `src/full`；common 保留 `AlwaysOnControl` 契约和 UI 读取模型。`AppContainer` 通过 `FlavorComposition.createAlwaysOnControl(...)` 取得控制端，`PalmClawApplication` 通过 `FlavorComposition.onApplicationCreated(...)` 触发初始化；kid 注入 `DisabledAlwaysOnControl`。
- 主 `AndroidManifest.xml` 不再声明 Cron/Heartbeat/Always-on 组件及专用权限；这些声明迁入 `src/full/AndroidManifest.xml`。APK Analyzer 检查：kid APK 中 `CronService`、`DiscordChannelAdapter`、`ClawHubClient`、`AlwaysOnCoordinator`、`DefaultMcpRuntimeLifecycle` 等类的命中数为 0，full APK 仍包含；kid 合并清单不含 Always-on 服务、Cron/Heartbeat 接收器和专用权限。
- 回归结果：full 820 tests / 0 failures / 3 skipped；kid 697 tests / 0 failures / 13 skipped；`compileFullDebugAndroidTestKotlin`、`assembleFullDebug`、`assembleKidDebug` 均通过。kid 运行时依赖仍无 MCP/Ktor、PDF/Office、JavaMail/activation、WorkManager、icu4j。
- 说明：此前增量构建目录中曾记录 full 145,072,125 B / kid 144,611,190 B；该测量包含异常增量 ZIP padding。`clean` 重建后的有效基线为 full 135,558,714 B / kid 111,232,104 B，详见 [APK 体积分析](apk-size-analysis.md)。

## 2026-12-19 kid 瘦身第七步：kid UI 能力收口

- 新增 `UiProductFeatures`，由 `FlavorComposition.uiFeatures` 按风味提供；它只控制 UI 可见性，不替代 `CapabilityPolicy` 授权。
- kid 不再在设置首页暴露 Always-on、MCP、Cron、Heartbeat 页面；`SettingsContent` 对菜单和页面统一做可用性过滤，`ChatScreen` 对旧保存页面做 Home 回退。
- kid 设置页隐藏 ClawHub 市场、技能包导入和本地技能包入口；工具列表过滤 kid 不可用工具；渠道页和会话渠道菜单只保留飞书及空白本地路由，打开旧的非飞书绑定时会清空本地草稿中的渠道选择。
- kid 关闭 Always-on keep-screen-awake 行为；全文仍保留 common 的 UI 读取模型，运行时实现和 Manifest 组件继续只在 full。
- 新增 `UiProductFeaturesTest`，覆盖风味能力值、隐藏页面和保留页面。回归结果：full 822 tests / 0 failures / 3 skipped；kid 699 tests / 0 failures / 13 skipped。

## 2026-12-19 APK 基线修正：clean build 与资源/原生库分析

- 重新执行 `clean :app:assembleFullDebug :app:assembleKidDebug` 后，移除增量 ZIP padding，得到有效基线：full 135,558,714 B，kid 111,232,104 B，kid 相对 full 缩减 24,326,610 B（17.9%）。
- kid 的 111.2 MB 中，原生库 73.8 MB（66.4%）、DEX 33.4 MB（30.0%）、资源与 `resources.arsc` 约 3.37 MB（3.0%）；当前最大优化对象是四 ABI 的 ONNX Runtime，而不是资源文件。
- 完整 ABI 拆分、JNI debug symbols、ONNX Runtime 动态交付、PNG/WebP 和 release shrinking 的分析见 [APK 体积分析](apk-size-analysis.md)。
