# PalmClaw APK 体积分析

分析日期：2026-12-19。分析对象为 `full` / `kid` 两个 `debug` 构建的清理后 APK，目标是先确认当前真实体积构成，再决定后续资源的裁剪顺序。

## 测量方法

使用清理构建，避免 Gradle 增量打包目录中历史 ZIP padding 影响结果：

```powershell
.\gradlew.bat clean :app:assembleFullDebug :app:assembleKidDebug --console=plain
```

随后用 ZIP 中央目录统计各 entry 的压缩后字节数，并结合 APK Analyzer 与原生 ELF section 解析检查类、资源和 `.so`。

## 总览

| 指标 | full debug | kid debug | 说明 |
| --- | ---: | ---: | --- |
| APK 文件 | 135,558,714 B | 111,232,104 B | 后为清理后重新生成的 APK |
| 相比 full 缩减 | — | 24,326,610 B（17.9%） | kid 为 full 的 82.1% |
| 压缩后 entry 总量 | 134,364,318 B | 110,909,844 B | 不含 ZIP/ZIP64 元数据与对齐开销 |
| ZIP/对齐开销 | 1,194,396 B | 322,260 B | clean 后已没有异常 padding |

> 先前构建目录中的 APK 曾显示 full 145,072,125 B、kid 144,611,190 B，这不是可复现的 clean 体积基线：当时 ZIP 中存在大量未索引的对齐 padding entry（清理重建后消失）。后续体积对比必须使用 clean build。

## 分区构成

| 分区 | full 压缩后 | full 占比 | kid 压缩后 | kid 占比 | 观察 |
| --- | ---: | ---: | ---: | ---: | --- |
| `lib/` 原生库 | 73,813,672 B | 54.5% | 73,813,672 B | 66.4% | 两种风味完全相同，是 kid 最大项 |
| `classes*.dex` | 48,980,125 B | 36.1% | 33,403,773 B | 30.0% | 本轮风味迁移后 kid 少 15.6 MB |
| `res/` + `resources.arsc` | 3,372,602 B | 2.5% | 3,372,602 B | 3.0% | 两风味完全相同 |
| `assets/` | 1,836,863 B | 1.4% | 16,979 B | <0.1% | full 的 PDFBox/FontBox 字体与 cmap 资源在 kid 已排除 |
| 其他 Java/资源 entry | 6,331,966 B | 4.7% | 279,075 B | 0.3% | full 的依赖资源仍较多 |
| `META-INF/` | 29,090 B | <0.1% | 23,743 B | <0.1% | debug 签名元数据 |
| ZIP/对齐开销 | 1,194,396 B | 0.9% | 322,260 B | 0.3% | 正常水平 |

### 原生库明细

截至本次基线，kid 的 12 个 `.so` 全部是 16 KB 对齐存放：

| ABI | `libonnxruntime.so` | `libonnxruntime4j_jni.so` | `libandroidx.graphics.path.so` | ABI 合计 |
| --- | ---: | ---: | ---: | ---: |
| `arm64-v8a` | 17,571,160 | 915,968 | 10,096 | 18,497,224 B |
| `armeabi-v7a` | 12,294,888 | 778,216 | 7,252 | 13,080,356 B |
| `x86` | 20,273,844 | 757,940 | 9,284 | 21,041,068 B |
| `x86_64` | 20,290,904 | 893,360 | 10,760 | 21,195,024 B |
| **合计** | **70,430,796** | **3,345,484** | **37,392** | **73,813,672 B** |

其他原生发现：

- `com.microsoft.onnxruntime:onnxruntime-android:1.20.0` 的四个 ABI `.so` 是当前 APK 体积的决定性来源。
- `libonnxruntime4j_jni.so` 仍带有 `.debug_*` 与 `.symtab`：四个 ABI 的 debug/symbol section 合计 **3,056,051 B**；`stripDebugSymbols` 当前日志显示无法 strip 这些库。
- `libonnxruntime.so` 自身已没有可用的 debug section，但各 ABI 合计仍为 **70,430,796 B**。
- `libandroidx.graphics.path.so` 总量只有 37 KB，不是优化重点。

### 资源明细

- `res/`：2,308,906 B（压缩后 1,716,618 B），两风味完全相同。
- `resources.arsc`：1,655,984 B，两风味完全相同，且作为 Android 资源表通常不能依赖普通 ZIP 压缩。
- 最大的资源文件：
  - `res/drawable/palmclaw.png`：1,017,398 B，1070×1070 RGBA PNG。
  - `res/drawable/palmclaw_mark.png`：92,144 B，500×500 RGBA PNG。
  - Plus Jakarta Sans 四个字重 TTF：合计约 516 KB（压缩后约 231 KB）。
- 资源总量只占 kid APK 约 3%，单独继续迁移资源文件不会是主要体积收益来源。

已做的只读 WebP 对比（未修改源文件，需视觉回归后决定）：

| 文件 | 当前 PNG | 同尺寸无损 WebP | 同尺寸质量 90 WebP |
| --- | ---: | ---: | ---: |
| `palmclaw.png` | 1,017,398 B | 643,226 B | 30,200 B |
| `palmclaw_mark.png` | 92,144 B | 49,712 B | 26,582 B |

## 结论与优先级

### P0：先确定 kid 的 ABI 发布策略

当前 debug APK 同时打包四个 ABI，但家庭使用场景主要是真实 Android 手机：

- 保留 `arm64-v8a` + `armeabi-v7a`、去掉 x86/x86_64：理论减少约 **42.24 MB**，kid APK 估算约 **69.0 MB**。
- 只保留 `arm64-v8a`：理论减少约 **55.32 MB**，kid APK 估算约 **55.9 MB**。
- 更推荐用 App Bundle 或按 ABI split 发布，而不是在 debug 中硬删 ABI；模拟器开发构建可以保留 `x86_64`。
- 验证时必须保留 16 KB page alignment，不能为了体积关闭 native library 对齐。

### P1：处理 ONNX Runtime 的发布形态

`onnxruntime-android` 贡献约 70.43 MB 的 `libonnxruntime.so` 和 3.35 MB 的 JNI wrapper，是 kid APK 的 66.4%。当前 WeSpeaker 模型从 `filesDir/voice/wespeaker_resnet.onnx` 读取，APK 内没有随包模型；如果 voice identity 仍是可选功能，应评估：

1. 将声纹推理放入单独按需安装的 feature/module 或动态交付；
2. 或在产品上允许 kid 不提供设备端声纹推理，只在家长中心启用时安装模型与推理运行库；
3. 如果必须随包提供，至少先做 ABI split，再验证 ONNX Runtime 精简/定制构建是否满足 WeSpeaker 算子需求。

### P1：strip 原生 JNI 调试符号

当前 `libonnxruntime4j_jni.so` 的 debug/symtab 合计约 3.06 MB。需要确保 release 构建使用可用的 NDK strip 工具或预剥离的 AAR；在 ABI split 后只保留目标 ABI，收益会相应缩小，但仍应清除调试符号。

### P2：资源优化

先对两个 PNG 做视觉回归，再选择：

- 无损 WebP 或降分辨率保留视觉质量；
- 在确认所有入口都不需要超大原图后，降低 adaptive icon/monochrome 源图尺寸；
- 评估 Plus Jakarta Sans 使用 variable font 或减少不必要字重。

资源项预计能减少约 0.5–1 MB，优先级低于 ABI 和 ONNX Runtime。

### P2：开启 release shrinking 后再测量

当前 `release` 配置仍是 `isMinifyEnabled = false`。本次数据是 debug 基线，不代表最终发布 APK；开启 R8、resource shrinking、无用代码/资源移除后，DEX 和 `res` 还应重新测量，但必须先补齐 release 规则与回归测试。

## 建议的下一轮验证顺序

1. 为 kid 增加 ABI split/App Bundle 配置，生成 `arm64-v8a`、`armeabi-v7a` 和开发用模拟器变体并比较。
2. 让 release 真正执行 native strip，确认 JNI debug section 归零。
3. 评估 ONNX Runtime 是否需要随 kid 基础 APK 常驻。
4. 对 PNG/WebP 方案进行视觉回归。
5. 所有比较固定使用 clean build，并记录 APK 大小、分区分项和 ABI 明细。
