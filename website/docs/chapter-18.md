---
sidebar_position: 5
sidebar_label: 第 18 章 · 迁移纯原生 Jetpack Compose 与高可用/SaaS 演进
title: 第 18 章：剥离 React Native 转向纯原生 Jetpack Compose（27 MB → 7.9 MB）
description: 完整剥离 React Native、Hermes 与 Fresco 运行时，用纯 Kotlin + Jetpack Compose + StateFlow + 内存直出帧与 R8 裁剪重构移动端壳，加入主流三段顶栏/双行输入卡、悬浮快捷弹窗、控制中心磁贴、桌面小组件与任务栏实时进度审批，并规划端侧高可用与 SaaS 演进路线。
---

import vivoWelcomeImg from './assets/chapter-18-vivo-welcome.png';
import vivoToolsImg from './assets/chapter-18-vivo-tools-sheet.png';
import vivoPopupImg from './assets/chapter-18-vivo-quick-popup.png';
import vivoVdRamImg from './assets/chapter-18-vivo-vd-ram.png';

走完第 17 章，PocketRun 已经是一个能在真机上日常使用的移动端 AI Agent。但回头审视一次完整构建的包体和代码分层，会发现一个非常值得思考的工程事实：

- 全仓 **55+ 个核心引擎文件**（`ChatEngine`、`TaskHost`、`AgentLoop`、OpenAI/Anthropic 协议栈、Keystore 加密存储、无线 ADB、VirtualDisplay、PRoot/Alpine Linux、PTY JNI，共约 1.56 万行 Kotlin）**零 React Native 依赖**；
- 真正引用 `com.facebook.react.*` 的只有 **9 个胶水桥接文件**；
- 无线 ADB、后台手机分身与 PRoot Linux 天生是 **Android 独占能力**，却为了这套薄薄的 UI 壳，在 APK 里背了 `libreactnative.so`（7.05 MB）+ `libhermesvm.so`（2.71 MB）+ `index.android.bundle`（1.33 MB）+ Fresco / JSI / TurboModule 桥接库（约 2 MB），且前端还要每 50ms 跨桥轮询 JSON 状态、写磁盘 JPEG 再让 Fresco 读盘预览。

这一章我们做了一次彻底的「去桥化」手术：**保留全部经过第 1—17 章验证的 Kotlin Agent 内核，全面切换为纯 Android 原生 Jetpack Compose + Material 3 + Coroutines `StateFlow` + R8 代码与资源裁剪**，并顺手把信息架构和系统级快捷体验升级到主流旗舰水准。

---

## 1. 架构重构：从 9 个 RN 桥接模块收口为 2 个纯 Kotlin 控制器

1. **移除全部 RN 运行时与 JS 工具链**：删除 6 个 RN 桥接模块（`AdbModule` / `TaskHostModule` / `DeviceInfo*` / `WorkspaceModule` / `LinuxModule`），将 `PtyModule` 收口为纯 Kotlin 策略对象（继续覆盖 `PtyModulePolicyTest`），去掉 `CMakeLists.txt` 中的 `ReactNative-application.cmake` 与 `app/` 下全部 TSX/Node/Metro/Jest 文件，Android CI（[`.github/workflows/app.yml`](https://github.com/kkkhs/pocketrun/blob/main/.github/workflows/app.yml)）回归纯 JDK 17 + Gradle。
2. **双核心控制器（`PocketRunRuntime`）**：
   - [`AdbController.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AdbController.kt)：以 Kotlin `suspend` + `StateFlow` 直接暴露无线配对、Android 13 NSD 3 槽发现队列、`last_connect_port` 记忆一键重连、UID 2000 后端与虚拟屏控制。
   - [`PocketRunController.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunController.kt)：直连 `ChatEngine`、`TaskHost`、`ConversationStore`、`ModelCredentialStore`、`MemoryStore` 与 `AgentForegroundService`。
3. **纯原生入口**：[`MainApplication.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/MainApplication.kt) 不再初始化 Hermes；[`MainActivity.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/MainActivity.kt) 继承 `ComponentActivity` 并启用 `enableEdgeToEdge()`，状态栏图标颜色随浅/深主题自动切换，键盘避让由 Compose 原生 `imePadding()` 像素级接管。

---

## 2. 两项核心引擎升级：零轮询推送流 & 零落盘实时虚拟屏

- **`StateFlow` 零拷贝流式推送**：在 [`ChatEngine.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ChatEngine.kt) 增加零依赖回调 `onStateChange: ((ChatRuntimeStatus) -> Unit)? = null`，SSE 每到达新 token 或工具状态变化立即推送到 `PocketRunController.chatRuntime`，彻底取代 50ms 跨桥轮询；Compose 侧 [`StreamingMarkdownView`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/ui/MarkdownContent.kt) 使用 `withFrameNanos` 原生 60/120fps 逐帧平滑吐字，同时对 2–3 列表格自动铺满宽度。
- **虚拟屏「零落盘」内存直出帧**：在 [`PrivilegedBackendController.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PrivilegedBackendController.kt) 新增 `captureLiveBitmap()`，从 UID 2000 共享内存直接 SHA-256 去重并在内存解码 `Bitmap` 给 Compose `Image` 原子刷新（**零磁盘写入、零重复解码、零闪烁**），配合 `pointerInput` 实现 1:1 坐标点击/滑动接管。

---

## 3. 主流旗舰布局重构与原生 Android 快捷唤醒体验

参照 **Gemini / ChatGPT / Claude / 豆包** 移动端的主流交互心智，我们在纯原生 Compose 版本上彻底收敛了界面层级，并补齐了只有纯原生才能丝滑落地的系统级便捷能力：

1. **三段式极简顶栏 + 一体化双行输入卡（[`ChatScreen.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/ui/ChatScreen.kt)）**：
   - 顶栏只留 3 个锚点：**左 `=` 抽屉 · 中 `通义 Qwen 3.8 ▾` 居中模型选择 · 右 `✎` 新建对话**，取消顶栏下方的灰色提示条，360dp 小屏也绝不挤压截断；
   - 取消飘在输入框外面的零散芯片，改为一体化双行悬浮白卡：上行纯净输入，下行左侧整合 **`+` 工具与上下文面板（2×2 卡片：我的文件 / 偏好记忆 / 手机分身 / 悬浮快捷窗 + 记忆开关与三档审批策略）** 与 **`● 手机分身`** 状态胶囊，右侧为 **`↑` 发送 / `■` 停止**。
2. **随时随地悬浮快捷弹窗（[`QuickPromptActivity.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/QuickPromptActivity.kt)）**：
   - 半透明悬浮对话窗，直接盖在当前阅读的 App 之上，弹出即自动拉起键盘；发完指令可点「切到后台继续」留在原 App；
   - 原生接入 **Android 系统分享菜单（`ACTION_SEND text/plain`）**，在微信/浏览器/备忘录选中文字点「分享 → PocketRun」即自动带入文本弹窗处理。
3. **系统控制中心快捷磁贴 + 桌面 4×1 小组件 + 图标长按快捷方式**：
   - [`PocketRunTileService.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunTileService.kt)：下拉控制中心添加「PocketRun」磁贴，实时显示 `快捷唤醒 / 分身已就绪 / 运行中 · 第 N 步 / 等待确认`，点一下立即弹出悬浮快捷窗；
   - [`PocketRunWidgetProvider.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunWidgetProvider.kt) 与 [`shortcuts.xml`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/res/xml/shortcuts.xml)：提供 4×1 桌面悬浮输入条（左点弹窗提问、右点直达手机分身）与长按 App 图标快捷入口。
4. **通知栏/任务栏实时进度条与直接审批（[`AgentForegroundService.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AgentForegroundService.kt)）**：
   - 后台运行时通知栏展示实时进度条、计时器、当前步数与 **「停止任务」** 快捷按钮；遇到敏感操作等待确认时弹出高优先级通知，直接带 **「允许执行 / 拒绝」** 按钮（严格绑定一次性 `requestNonce`），不用切回 App 也能在通知栏完成审批。

<div style={{display: 'flex', gap: '1.5rem', flexWrap: 'wrap', margin: '1.25rem 0', alignItems: 'flex-start'}}>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoWelcomeImg} alt="vivo V2183A 纯原生 Jetpack Compose 欢迎页：居中三段顶栏、Logo B2 双屏星轨与一体化双行悬浮输入卡" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>纯原生 Jetpack Compose 欢迎页：极简三段顶栏 + 一体化双行输入卡，彻底告别输入框上方零散芯片。</figcaption>
  </figure>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoToolsImg} alt="点击输入框左下角加号弹出的工具与上下文 2x2 面板，聚合我的文件、偏好记忆、手机分身、悬浮快捷窗与三档审批策略" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>点击 <code>+</code> 拉起的「工具与上下文」面板：清晰收口文件、记忆、手机分身、快捷唤醒与审批策略。</figcaption>
  </figure>
</div>

<div style={{display: 'flex', gap: '1.5rem', flexWrap: 'wrap', margin: '1.25rem 0', alignItems: 'flex-start'}}>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoPopupImg} alt="vivo V2183A 实拍：通过系统分享或快捷磁贴唤起的半透明 PocketRun 悬浮快捷弹窗，自动预填文本并弹起输入法" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>全局悬浮快捷窗（<code>QuickPromptActivity</code>）：支持系统分享/控制中心磁贴/小组件一键浮出，发完即可切回原 App。</figcaption>
  </figure>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoVdRamImg} alt="vivo V2183A 实拍：纯原生零落盘实时手机分身预览窗，从共享内存直出 Bitmap 渲染且零闪烁" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>零落盘 RAM 实时手机分身预览：直接由 <code>SharedMemory → Bitmap</code> 驱动，免磁盘写入且静置零闪烁。</figcaption>
  </figure>
</div>

---

## 4. R8 裁剪与 vivo V2183A 真机前后实测对比

在 [`app/build.gradle`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/build.gradle) 开启 `minifyEnabled = true`、`shrinkResources = true` 并通过 [`proguard-rules.pro`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/proguard-rules.pro) 精确审计保留 `PrivilegedBackendMain`、`IPrivilegedBackend` AIDL、JNI、Conscrypt 与 Anthropic/Jackson 反射类后，同一台 **vivo V2183A（Android 13 / API 33 ARM64）** 实机对比结果如下：

| 对比维度 | 第 17 章（React Native 0.88） | 第 18 章（纯原生 Jetpack Compose + R8） | 实测变化 |
| --- | --- | --- | --- |
| **ARM64 Release APK 体积** | `27 MB` | **`7.9 MB`** | **-70.7%** |
| **Native `.so` 运行时** | ~17 MB（含 `libreactnative` / `libhermesvm` / Fresco） | **4.6 MB**（仅 Conscrypt + BusyBox/musl + PRoot + 91 KB JNI） | **-73%** |
| **DEX 文件数量** | 7 个 DEX | **2 个 DEX** | **-71%** |
| **冷启动首帧（`am start -W`）** | —（需初始化 Hermes VM + JS Bundle） | **`206 ms`（0.21 秒）** | 瞬时启动 |
| **静置内存 `TOTAL PSS`** | `93.8 MB`（`93,797 KB`） | **`72.3 MB`（`72,344 KB`）** | **-21.5 MB（-22.9%）** |
| **状态同步与虚拟屏** | 50ms 轮询 + 磁盘 JPEG → Fresco | **`StateFlow` 零轮询直推 + RAM `Bitmap` 零落盘** | 零跨桥 / 零落盘 |

---

## 5. 面向高可用与 SaaS 化的下一步演进路线

完成纯原生底座迁移后，如果要把 PocketRun 推向**高可用消费级产品或商业化 SaaS**，建议按两阶段演进：

### 阶段 A：端侧高可用（把本机成功率做到极致）
1. **「UI 树 + 多模态视觉（Vision）」混合定位**：对小程序、Canvas、无文本图标弹窗，按需把虚拟屏帧直接喂给 Vision 模型，形成「UI 树优先、视觉坐标兜底」双轨定位。
2. **本地 SQLite + FTS5 长期记忆引擎**：突破教学版 `8 条 / 256B` 限额，按相关性检索历史偏好、常用 App 路径与经验，同时在每轮观测中注入真实本机时钟与时区。
3. **弱网退避与结构化任务回放**：给模型请求补齐 429/5xx/切网指数退避；落盘每步耗时、Token 成本与脱敏截屏缩略图，支持一键导出诊断包。
4. **进一步极致瘦身（冲刺 ~5 MB）**：用轻量 OkHttp SSE 客户端替代庞大的 `anthropic-java`（及其传递的 Jackson / OpenTelemetry 依赖），并裁剪未使用的 BouncyCastle 后量子算法资源表。

### 阶段 B：SaaS 化演进（打破普通用户上手门槛与商业化闭环）
1. **托管模型网关（Hosted AI Gateway）+ BYOK 双模式**：新用户账号登录即用，后端统一网关负责鉴权、订阅套餐/Token 计量、多模型动态路由与熔断降级，同时保留 BYOK 给极客用户。
2. **破解「无线调试」最大漏斗：分级能力 + 云分身（Cloud Twin）**：
   - **基础免费层**：不开无线调试即可用对话、联网检索、私有文件与悬浮快捷窗；
   - **本机分身层**：开启无线调试在本机运行，隐私数据 100% 不离设备；
   - **付费云分身层（SaaS 核心增量）**：为订阅用户按需调度云端 Android / Linux 沙箱——免开发者模式、免配对、锁屏断网也能 7×24 跑定时任务，并天然扩展到 iOS / Web 端。
3. **可复用工作流与定时触发器（Recipes & Schedules）**：将高频场景沉淀为参数化模板与定时任务，降低 Token 试错成本，形成留存与复购壁垒。
4. **可审计策略引擎与端到端云同步**：对支付、发消息、删数据、验证码建立分级策略白名单与操作审计；会话、记忆与工作流支持端到端加密云同步。

---

## 本章小结

- **纯原生入口与系统能力**：[`MainApplication.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/MainApplication.kt) · [`MainActivity.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/MainActivity.kt) · [`QuickPromptActivity.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/QuickPromptActivity.kt) · [`PocketRunTileService.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunTileService.kt) · [`PocketRunWidgetProvider.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunWidgetProvider.kt) · [`AgentForegroundService.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AgentForegroundService.kt)
- **核心控制器与 Compose UI**：[`AdbController.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AdbController.kt) · [`PocketRunController.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunController.kt) · [`ChatScreen.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/ui/ChatScreen.kt) · [`AgentSheets.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/ui/AgentSheets.kt) · [`MarkdownContent.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/ui/MarkdownContent.kt)
- **测试与验证档案**：[实机验收与工程档案](verification-records.md)
