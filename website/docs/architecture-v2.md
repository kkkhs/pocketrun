---
sidebar_position: 22
sidebar_label: v2 架构重构实录
title: 从功能原型到可维护工程：PocketRun v2 架构重构实录
description: 复盘 PocketRun 在第 21 章之后如何分阶段完成 v2 整体架构重构：拆解四大巨石、消除 900_001 魔数与全局静态、切除死 PTY 原生库、加固构建与审计安全，并落地 Scheme A 三层测试闭环。
---

走完第 1 到第 21 章，PocketRun 已经具备了一台消费级 Android AI 助手几乎全部的核心功能：双协议流式对话、多模态识图、语音输入朗读、联网搜索、定时任务与今日动态、后台 UID 2000 手机分身，以及免无线调试的无障碍实时语音看屏控机。

但高速迭代留下的工程债也同时浮出了水面。这一章不新增花哨的业务功能，而是完整记录我们如何在**零功能退化、`AndroidManifest.xml` 零改动**的前提下，用 Phase 0—6 共 13 个小步原子提交，把一个能跑通的 21 章功能原型重构成可测试、可扩展、带自动化架构守卫的 **PocketRun v2** 工程。

---

## 1. 痛点取证：为什么必须停下来做 v2 重构？

动手改第一行代码前，我们先对 `c836bad`（第 21 章基线）做了一次源码级量化体检，捞出了 6 类实打实的硬问题：

1. **四大巨石文件集中了 22.4% 的主源码且强绑单点全局对象**：
   - `ui/ChatScreen.kt`（**2,304 行**）、`ui/AgentSheets.kt`（**1,912 行**）、`ui/TasksScreen.kt`（**1,458 行**）和 `PocketRunController.kt`（**1,335 行**，塞满 **20 个 `StateFlow`**）；
   - 全部 94 个 `:app` 主 Kotlin 文件平铺在 3 个包里，UI 层 **0 ViewModel**，7 个 Compose 文件里散落着 **226 处 `runtime.*` 直调**。
2. **魔数 `ACCESSIBILITY_DISPLAY_ID = 900_001` 穿透 4 个架构层**：
   - 早期为了把无障碍直控接入原本只认“正数虚拟屏 ID”的 `TaskHost`，给无障碍伪造了一个 `900_001`，结果 Service、Port、Controller 与 UI 共 6 个文件里出现了 **10 处** `900_001` 硬编码判断；同时双 Port 各自维护锁和 `ToolResult` 拼装，已出现字段漂移。
3. **6 处全局静态状态与 3 处 `runBlocking`**：
   - `TaskHostDisplayPortRegistry` 全局单例、`PocketRunAccessibilityService` companion 6 个静态变量、`MainActivity` / `QuickPromptActivity` 静态 `isInForeground`、`PocketRunRuntime` 与 Controller 双份读 `SharedPreferences`、`isLiveScreenActive` 跨控制器直接写、`MainApplication.onCreate()` 靠无语义 getter 触发隐式初始化，以及 `AgentForegroundService` 中 3 处阻塞线程的 `runBlocking`。
4. **死代码与构建债务**：
   - 第 8 章交互式 PTY 早已退出主干产品流程，但 `pocketrun_pty.cpp`（761 行）与 4 个 Kotlin 死类仍参与每次构建，白白在 APK 里多带了 **`569,184 B`（556 KB）** 的 `libpocketrun_pty.so`（未剥离 `1.5 MB`）——而且暗藏一个高危陷阱：第 9/13 章仪器测试偷偷依赖了该文件末尾的 **34 行 `#ifndef NDEBUG` `pidfd` 测试 JNI**！
   - `gradle.properties` 靠 `android.builtInKotlin=false` 与 `android.newDsl=false` 退避 AGP 9，编译日志残留 AGP 弃用警告与 **5 类 Kotlin 警告**。
5. **构建与站点安全缺口**：
   - `app/build.gradle` 中 Release 构建写着 `signingConfig signingConfigs.debug`，且 `defaultConfig` 会把本地 `local.properties` 里的测试 API Key 无条件编进 Release `BuildConfig`；
   - `website/` 虽通过了静态构建，但 `npm run audit:ci` 暴露出 **17 条阻塞漏洞（2 critical + 15 high）**、过期 `picomatch` 豁免以及锁死单点 `node: "24.18.0"`。
6. **第 18—21 章核心逻辑与 UI 覆盖空白**：
   - 原有 60 套 / 345 项 JVM 单测集中在第 1—16 章内核，第 18—21 章的 553 行 `LiveVoiceScreenController`、浮窗、选图/语音/闹钟与全部 Compose 页面均为 **0 单测**。

---

## 2. 给 React / TypeScript 开发者的 v2 概念对照表

这套重构没有引入晦涩的注解框架（零 Hilt / 零 KSP / 零反射），所有抽象都可以直接映射到前端工程里你早已熟悉的概念：

| PocketRun v2 概念 | 源码落点 | React / TypeScript 工程类比 | 为什么这样选 |
| --- | --- | --- | --- |
| **`AppContainer`（手工装配根）** | `di/AppContainer.kt`（235 行） | React 顶层 Dependency Context Provider | 0 ms 编译期注解开销，点击跳转一眼看清整棵依赖树，测试直接传 Fake |
| **`PocketRunViewModelFactory`** | `di/PocketRunViewModelFactory.kt`（129 行） | 统一的 Hook / Store 构造工厂 | 显式声明 11 个 Feature ViewModel 所需窄端口，杜绝 UI 直接触碰底层实现 |
| **`ViewModel` + `StateFlow` + `Channel`** | `ui/feature/*/*ViewModel.kt` | Custom Hook + Zustand Store + 一次性 Toast/导航事件 | 单向数据流（UDF），配置变更不丢状态，Composable 退化为纯函数渲染 |
| **`DeviceControlRouter` + `DeviceControlBackend`** | `engine/control/`（7 文件） | Adapter Pattern + Strategy Router | 把无障碍直控与 UID 2000 后台分身收口在同一套契约与编码器之下 |
| **`Robolectric` + `createComposeRule()`** | `app/src/test/.../*UiTest.kt` | JSDOM + React Testing Library | 无真机、无模拟器，在纯 JVM 里以秒级速度驱动真实 Compose 交互断言 |
| **`ArchitectureBoundaryTest`** | `app/src/test/.../ArchitectureBoundaryTest.kt` | ESLint `no-restricted-imports` / Dependency Cruiser | 把架构约定写进必跑单测，任何违规依赖、超长 UI 文件或魔数直接让构建红灯 |

> **为什么坚持 `:app` + `:adb` 双模块，不拆第 3 个 Gradle 模块？**
> 经源码盘点，`taskhost/` 31 个文件中恰好有 23 个纯 JVM 核心文件 + 8 个 Android 存储适配文件。我们解耦了 `ModelSettings` 对 `BuildConfig.DEBUG` 的直接读取，并用 `ArchitectureBoundaryTest` 在单测里强制断言这 23 个文件零 `android.*` 与零 `BuildConfig` 引用——既拿到等同于多模块的边界纪律，又不增加读者的多模块跳转和双份锁文件维护成本。

---

## 3. 双控机统一抽象与单向数据流（UDF）

### 3.1 告别 `900_001`：显式 `DisplayEngineKind` 与统一控制路由

我们在 `DisplayTarget` 上显式引入枚举 `DisplayEngineKind`（`NONE` / `VIRTUAL_DISPLAY` / `ACCESSIBILITY`），彻底删除 `ACCESSIBILITY_DISPLAY_ID = 900_001`：

```text
                       TaskHost / AndroidTaskCapabilities
                                       │
                                       ▼
                DeviceControlRouter (AUTO / ACCESSIBILITY / VIRTUAL_DISPLAY)
                ├─ snapshot() 按当前策略选择可用引擎并生成 DisplayTarget(engineKind, ...)
                ├─ portFor(expected) 严格按任务开始时锁定的 expected.engineKind 路由（绝不中途串台）
                └─ deathEvents: SharedFlow<DisplayTarget> 统一向上游广播后端断连
                           ┌───────────┴───────────┐
                           ▼                       ▼
              BaseDisplayControlPort    BaseDisplayControlPort
             (共享锁 / 关闭 / target校验 / 可注入 SettleSleeper.NO_OP)
              + DisplayToolResultEncoder (双后端 100% 一致的字段编码)
                           │                       │
                           ▼                       ▼
          VirtualDisplayControlBackend    AccessibilityControlBackend
          (UID 2000 Typed Binder,         (AccessibilityBridge 窄桥,
           严格要求 displayId > 0,         displayId == DEFAULT_DISPLAY,
           绝不向主屏 0 降级)              零 companion 静态变量)
```

- **单测提速**：原双 Port 里硬编码了 10 处 `Thread.sleep(250..450)`；抽象为可注入 `SettleSleeper` 后，生产走 `THREAD_SLEEP`，单测传 `SettleSleeper.NO_OP` 零等待执行。
- **实时看屏解耦**：`engine/live/LiveScreenPorts.kt` 拆出 4 个极简端口（`LiveScreenCapturePort`、`LiveOverlayPort`、`LiveChatTurnPort`、`LiveVoiceOutputPort`），让 564 行的 `LiveVoiceScreenController` 在纯 JVM 里跑通全链路状态机单测；同目录 `WebSocketDuplexTransportStub.kt` 为后续对接全双工 Realtime 音频流保留扩展口，未来替换传输层时 UI 与浮窗零改动。

### 3.2 拆解 4 大巨石：从 20 个 `StateFlow` 到分层 UDF

1. **清零 6 处全局静态与 `runBlocking`**：
   - `AppPreferencesRepository` 成为唯一 `SharedPreferences` 真相源；
   - `AppForegroundTracker`（`ActivityLifecycleCallbacks`）替代 `MainActivity`/`QuickPromptActivity` 静态 `isInForeground`；
   - `ForegroundNotificationCoordinator` 统一观测 `chatRuntime` 与 `liveScreen.state`，彻底删除跨控制器 `@Volatile var isLiveScreenActive`；
   - `AgentForegroundService` 改用受生命周期管理的 `serviceScope.launch`，清零 3 处 `runBlocking`；
   - `AndroidTaskCapabilities` 改为构造注入 `DeviceControlRouter`，彻底删除全局单例 `TaskHostDisplayPortRegistry`。
2. **领域拆分（`domain/` 10 文件，1,765 行）**：原 1,335 行的 `PocketRunController.kt` 拆为 `ChatSessionCoordinator`、`ModelConfigRepository`、`MemoryRepository`、`WorkspaceRepository`、`MissionRepository`、`ScheduledTaskRunner`、`HostReadinessRepository` 等聚焦组件，过渡期结束后**彻底删除 `PocketRunController.kt` 与 `PocketRunRuntime.kt`**。
3. **UI 全量迁移至 UDF（`ui/` 51 文件，11 个 ViewModel）**：
   ```text
   Composable (无状态渲染) ── Action ──▶ FeatureViewModel ── suspend ──▶ Domain Repository / Coordinator
            ▲                                   │
            └── collectAsStateWithLifecycle() ◀─┴── StateFlow<XxxUiState> + Channel<XxxUiEffect>
   ```
   - `ChatScreen.kt`（2,304 行）拆为 `ui/feature/chat/` 13 文件；
   - `AgentSheets.kt`（1,912 行）拆为 `ui/components/` + `ui/feature/sheets/` 13 文件（含 5 个独立 Sheet ViewModel）；
   - `TasksScreen.kt`（1,458 行）拆为 `ui/feature/tasks/` 8 文件；
   - 其余 5 个屏幕/入口（`Settings`、`WorkspaceFiles`、`Onboarding`、`LiveScreenSheet`、`QuickPromptOverlay`）全部接入 `PocketRunViewModelFactory`；
   - 全部 **49 个非豁免 UI 文件均 ≤ 469 行**（仅豁免矢量图标表 `PocketRunIcons.kt` 与 Markdown 渲染器 `MarkdownContent.kt`），同时四大组件保留在根包，确保 **`AndroidManifest.xml` 0 改动**，不破坏已固定小组件、桌面图标、磁贴和无障碍服务绑定。

---

## 4. 死代码瘦身、AGP 9 升级与双端安全护栏

### 4.1 精准手术：迁移 34 行 Debug `pidfd` 后切除死 PTY 栈

直接删掉 `pocketrun_pty.cpp` 会把第 9 章 `Chapter9ProductLinuxHoldTest` 与第 13 章 `Chapter13PublicationBoundaryObserver` 一起炸掉——因为它们依赖文件末尾的 34 行 `#ifndef NDEBUG` `pidfd` 测试函数。

我们的安全处置路径：
1. 把这 34 行 `#ifndef NDEBUG` `pidfd` 辅助函数迁入极简的 `pocketrun_fs.cpp`（Release 定义 `NDEBUG`，零导出、零体积增加），同步更新两处仪器测试加载 `pocketrun_fs`；
2. 删除 13 个死 PTY 与 RN 残留文件（`PtyModule/Session/Native/Codec`、`pocketrun_pty.cpp`、4 个 PTY 单测、3 个 Chapter 8 仪器测试、`rn_edit_text_material.xml`），从 `CMakeLists.txt` 与 `proguard-rules.pro` 清理死目标；
3. 不可变快照 [`chapter-8`](https://github.com/kkkhs/pocketrun/releases/tag/chapter-8) 永久完好，并在 [第 8 章](chapter-8.md) 篇首补上历史快照提示框。

结果：主 C++ 源码从 **1,027 行降至 334 行（-67.5%）**，直接从 APK 剔除 **`569,184 B`（556 KB）** 的 `libpocketrun_pty.so`（`libpocketrun_fs.so` 仅 **`4,576 B`**）。

### 4.2 原生 AGP 9 升级与零警告编译

- 删除 `gradle.properties` 中 `android.builtInKotlin=false` 与 `android.newDsl=false`，移除 `org.jetbrains.kotlin.android` 旧插件，全面启用 AGP `9.2.1` 内置 Kotlin + New DSL + 集中版本目录 `gradle/libs.versions.toml`；
- 根治 5 类 Kotlin 警告（包括提取 API 34+ 安全的 `AccessibilityNodeInfo.safeRecycle()` 清理 14 处弃用警告、修复永真条件与 `@Nullable` 接收者），达成 `--warning-mode all` 下 **0 Gradle/AGP/Kotlin warnings**。

### 4.3 Release 签名、零密钥与 Website 依赖审计防线

- **Android 构建安全（`BuildSecurityConfigTest` 6/6 守卫）**：
  - 将 4 个 `POCKETRUN_DEFAULT_MODEL_*` `BuildConfig` 字段从 `defaultConfig` 移出：`debug` 可选读 gitignored `local.properties` 或 `-P`，`release` **硬编码为空字符串 `""`**；
  - `release` 签名改为仅在提供全部 4 个环境变量（`POCKETRUN_RELEASE_*`）或 `local.properties` 配置且 keystore 可读时启用，否则 `signingConfig = null` 产出 `app-release-unsigned.apk`（**绝不回退 `debug.keystore`**），发版流水线支持 `-PpocketrunRequireReleaseSigning=true` 强校验 fail-fast。
- **Website 依赖治理**：
  - `website/docusaurus.config.ts` 早已关闭 `blog`，拆换 `@docusaurus/preset-classic` 为显式 `@docusaurus/plugin-content-docs` + `@docusaurus/theme-classic` + `@docusaurus/plugin-sitemap` + `@docusaurus/plugin-svgr`，配合作用域 `overrides` 并在 `toolchain-compat.cjs` 验证运行时 API，**直接根治 15 / 17 条阻塞漏洞（0 critical）**；
  - 移除过期 `picomatch` 豁免，仅对上游暂无修复版（`<=8.0.0`）的 2 条 `html-minifier-terser` 构建期高危公告设 60 天精确有界豁免至 `2027-02-28`；将 `engines.node` 调整为 `>=24.14.0 <25.0.0`（`.nvmrc` 仍锁 `24.18.0` 供 CI）。

---

## 5. Scheme A 三层测试闭环与架构边界守卫

为确保在无真机环境（如 Linux Devbox）也能高质量迭代，v2 落地了 **Scheme A 三层测试金字塔**：

```text
Layer 3 · GitHub Actions 云端真屏模拟器 (.github/workflows/android-emulator.yml)
          ├─ 日常 ubuntu-latest (API 36 x86_64 KVM)：7 套 ABI 无关仪器测试 + ComposeEmulatorSmokeTest + 截图归档
          └─ 按需 / chapter-* / v* Tag · macos-15 (Apple Silicon HVF ARM64)：Chapter7* + Chapter9TaskHostIntegrationTest

Layer 2 · 本地 Robolectric 4.14.1 + Headless Compose UI 测试（秒级无真机运行）
          ├─ 5 套 Android 框架单测：AdbController / ImageAttachmentStore / OverlayWindows / ScheduledTaskScheduler / VoiceHelpers
          └─ 6 大屏幕 UI 交互测试：Chat / Tasks / Settings / LiveScreenSheet / WorkspaceFiles / Onboarding

Layer 1 · 本地 Pure JVM 单元测试 + 静态守卫（~秒级）
          ├─ 全套 taskhost / engine / domain / 11 个 ViewModel 协程单测
          ├─ BuildSecurityConfigTest（6 项构建安全守卫）
          └─ ArchitectureBoundaryTest（4 项架构边界守卫）
```

同时确保 `androidx.compose.ui:ui-test-manifest` 仅通过 `debugImplementation` 引入，`releaseRuntimeClasspath` 保持**零测试依赖污染**。

---

## 6. Phase 0—6 重构前后量化指标对比

下表所有数据均取自当前 worktree（`HEAD`）与重构前第 21 章基线（`c836bad`）的实测统计：

| 指标维度 | 重构前基线（`c836bad`） | v2 重构后实测（Phase 0—6） | 变化说明 |
| --- | --- | --- | --- |
| **Android 主源码规模** | 101 `.kt` + 1 `.aidl`（31,319 行），`:app` 平铺 3 包 | 159 `.kt` + 1 `.aidl`（37,852 行），清晰分层 `di/core/engine/domain/taskhost/ui` | 职责拆细、零全局耦合、`AndroidManifest.xml` **0 改动** |
| **最大业务 UI 文件行数** | `ChatScreen` 2,304 / `AgentSheets` 1,912 / `TasksScreen` 1,458 | 49 个非豁免 UI 文件全部 **≤ 469 行**（最大 `ChatViewModel.kt` 469 行） | 彻底消除四大巨石，`PocketRunRuntime`/`PocketRunController` 删除 |
| **UI 层 ViewModel / `runtime.*` 直调** | 0 ViewModel / **226 处** `runtime.*` 直调 | **11 个** Feature ViewModel / **0 处** `runtime.*` 直调 | 全量单向数据流（UDF），由边界测试锁死 |
| **`900_001` 魔数 / 全局静态 / `runBlocking`** | 10 处魔数 / 6 处全局静态 / 3 处 `runBlocking` | **0 / 0 / 0** | 显式 `DisplayEngineKind` + `AppContainer` + `serviceScope` |
| **C++ 原生源码与 `.so` 瘦身** | 3 `.cpp`（1,027 行），含 556 KB 死 `libpocketrun_pty.so`（9 `.so`） | 2 `.cpp`（334 行，**-67.5%**），0 死库（Release 仅 8 `.so`，`libpocketrun_fs.so` `4.5 KiB`） | Release APK `app-release-unsigned.apk` 为 `8,616,361 B`（`8.22 MiB`） |
| **本地单测覆盖（Suite / Test）** | 60 suites / 345 tests（60 文件 7,644 行，第 18—21 章 0 测） | **90 suites / 443 tests**（91 文件 15,679 行，+28.4% 用例，全覆盖第 18—21 章与 6 大屏 UI） | 0 fail / 0 skip，补齐 `ArchitectureBoundaryTest`（4）与 `BuildSecurityConfigTest`（6） |
| **AGP 9 退避与编译警告** | 2 个 AGP 9 opt-out + 弃用警告 + 5 类 Kotlin 警告 | **0 opt-out / 0 warnings**（`--warning-mode all`） | 启用内置 Kotlin + New DSL + `libs.versions.toml` |
| **Release 安全护栏** | 默认回退 `debug.keystore` + `BuildConfig` 泄漏本地 Key 风险 | 无凭据产出 `app-release-unsigned.apk` + Release 默认凭据恒为空 `""` | 6 项静态单测强制拦截退化 |
| **Website 安全审计** | 17 条阻塞漏洞（2 critical）+ 过期 `picomatch` 豁免 | **15 / 17 根治（0 critical）**，仅 2 条无补丁 `html-minifier-terser <= 8.0.0` 有界豁免至 `2027-02-28` | `npm run audit:ci` / `test:toolchain` / `typecheck` / `build`（0 断链）全绿 |

---

## 延伸阅读

- [系统全景：纯原生 v2 架构如何把一个任务跑通](architecture.md)
- [实机验收记录与工程档案](verification-records.md)
- [Ditto 功能对照与后续演进路线](ditto-parity.md)
