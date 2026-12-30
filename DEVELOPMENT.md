# PocketRun 开发与交接说明

这份文档面向继续开发项目的人或 agent，记录当前 v2 架构下的代码入口、工具链要求、Scheme A 验证门禁、安全红线和发布流程。项目目标与历次决定见 [`PROJECT_RECORD.md`](PROJECT_RECORD.md)，架构演进复盘见 [v2 架构重构实录](website/docs/architecture-v2.md)，当前功能差距见 [Ditto 对照](website/docs/ditto-parity.md)，读者教程从[导读](website/docs/intro.md)开始。

**基线日期：2026-12-30（v2 架构重构 Phase 6 基线）。** 工具链和命令已按当前源码核对；未来版本以对应配置文件为准，改动时同时更新这里。

## 1. 开始前：确认版本和工作范围

先判断本次是在开发当前主干，还是复现某一章的历史快照。**分支名叫 `main`，不代表本地文件已是远端最新；`chapter-*` Tag 则用于历史复现。**

在仓库根目录检查：

```bash
git status --short --branch
git branch --show-current
git log -1 --oneline
git fetch origin
git rev-list --left-right --count HEAD...origin/main
```

工作树没有待保留修改、且当前 `main` 能快进时才更新：

```bash
git switch main
git merge --ff-only origin/main
```

有未提交修改、分叉或外部工作正在运行时，先说明实际状态并保护成果；不使用 hard reset、强推或删除 stash 来“变干净”。修改在明确的新分支或隔离 worktree 进行，例如：

```bash
git switch -c docs/example-update
```

- 同一文件只分配一个 writer；独审只读，不抢同一文件。
- 不为小任务拆出大量 agent；必要时一个范围明确的 worker，再按风险做独审。
- 先读任务和实际调用链，再复用已有能力；修改共享函数时检查所有调用者，修根因而非逐入口补丁。
- 本仓库根目录没有 `package.json`；**仅 [`website/`](website/) 是 npm 项目**，[`app/android/`](app/android/) 是纯 Android Gradle 工程（第 18 章起已零 Node / RN 依赖），不要在根目录或 `app/` 下执行 `npm install/ci`。
- 不修改无关工作副本，不混入他人未提交改动；不因纯文档修改伪造未跑过的设备/模型验收。

## 2. 代码入口与调用链

`app/android/` 保持 `:adb` + `:app` 双 Gradle 模块（159 个主 Kotlin 文件 + 1 个 AIDL = 37,852 行），核心源码全部位于 `app/android/app/src/main/java/io/github/kkkhs/pocketrun/`。

### 进程装配、四大组件入口与单向数据流（UDF）

```text
MainApplication (onCreate → container.initializeProcessComponents())
  └─ di/AppContainer (PocketRunAppContainer, 零反射手工装配根)
       ├─ core/preferences/AppPreferencesRepository   (唯一 SharedPreferences StateFlow 真相源)
       ├─ core/system/{SystemSettingsNavigator, ForegroundNotificationCoordinator}
       ├─ di/AppForegroundTracker                     (ActivityLifecycleCallbacks 替代静态 isInForeground)
       ├─ di/PocketRunViewModelFactory                (装配全部 11 个 Feature ViewModel)
       └─ ui/navigation/PocketRunApp                  (轻量路由壳 → collectAsStateWithLifecycle())
```

- **根包兼容锚点（`AndroidManifest.xml` 零改动）**：[`MainApplication.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/MainApplication.kt)、[`MainActivity.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/MainActivity.kt)、[`QuickPromptActivity.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/QuickPromptActivity.kt)、[`DisplayDemoActivity.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/DisplayDemoActivity.kt)、[`AgentForegroundService.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/AgentForegroundService.kt)、[`PocketRunAccessibilityService.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunAccessibilityService.kt)、[`AdbPairingService.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/AdbPairingService.kt)、[`BinderExchangeProvider.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/BinderExchangeProvider.kt)、[`PocketRunTileService.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunTileService.kt)、[`PocketRunWidgetProvider.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/PocketRunWidgetProvider.kt)、[`ScheduledTaskScheduler.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/ScheduledTaskScheduler.kt) 保持在根包，避免破坏桌面图标、已固定小组件、控制中心磁贴、已开启无障碍服务绑定与 `PrivilegedBackendMain` 启动契约。
- **Compose UI 分层（`ui/` 共 51 文件，14,003 行）**：
  - `ui/theme/`（`PocketRunTheme.kt`、`PocketRunIcons.kt`）、`ui/components/`（`ApprovalCard.kt`、`MarkdownContent.kt`、`SheetPrimitives.kt`）、`ui/navigation/`（`PocketRunApp.kt`）；
  - `ui/feature/chat/`（13 文件，含 `ChatViewModel`、`ChatUiState`、`ChatPorts`、`ChatRoute`、`ChatScaffold`、`ChatComposer` 等）；
  - `ui/feature/tasks/`（8 文件，含 `TasksViewModel`、`TasksRoute`、`InboxTabSection`、`SchedulesTabSection`、`CreateScheduledTaskSheet`）；
  - `ui/feature/sheets/`（13 文件，含 `WirelessSetup*`、`VirtualDisplay*`、`Artifact*`、`Memory*`、`LiveScreen*`、`ModelQuickSwitcherSheet`、`ComposerToolsSheet`、`DiagnosticsSheet`）；
  - `ui/feature/settings/`（5 文件）、`ui/feature/files/`（2 文件）、`ui/feature/onboarding/`（2 文件）、`ui/feature/quickprompt/`（2 文件）。
  - 所有 49 个非豁免 UI 文件均 ≤ 469 行（豁免纯图标表 `PocketRunIcons.kt` 与富文本渲染器 `MarkdownContent.kt`），零 `runtime.*` 直调。

### 双控机统一引擎与实时语音看屏通道

```text
TaskHost / AndroidTaskCapabilities
  └─ engine/control/DeviceControlRouter (AUTO / ACCESSIBILITY / VIRTUAL_DISPLAY)
       ├─ DisplayEngineKind.VIRTUAL_DISPLAY
       │    └─ BaseDisplayControlPort → VirtualDisplayControlBackend
       │         → AdbController → PrivilegedBackendController
       │         → Typed Binder (IPrivilegedBackend.aidl) → PrivilegedBackendMain (UID 2000)
       │         → VirtualDisplaySession / DisplayAutomation / DisplayInput
       └─ DisplayEngineKind.ACCESSIBILITY
            └─ BaseDisplayControlPort → AccessibilityControlBackend
                 → AccessibilityBridge → PocketRunAccessibilityService
                 → ScreenCoordinateMapper / CursorOverlayWindow / CaptionOverlayWindow
```

- [`engine/control/`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/engine/control/)（7 文件，1,164 行）：`DisplayControlContracts.kt`、`DisplayToolResultEncoder.kt`、`BaseDisplayControlPort.kt`、`VirtualDisplayControlBackend.kt`、`AccessibilityControlBackend.kt`、`DeviceControlRouter.kt`、`AccessibilityBridge.kt`。
  - 使用显式 `DisplayEngineKind`（`NONE` / `VIRTUAL_DISPLAY` / `ACCESSIBILITY`），全仓零 `900_001` 魔数；
  - 任务开始时绑定 `DisplayTarget(engineKind, displayId, displayEpoch, packageUid)`，任务途中切换模式不串台，且 `VIRTUAL_DISPLAY` 绝不向主屏 `displayId == 0` 降级；
  - 两个后端的断连事件汇入 `DeviceControlRouter.deathEvents: SharedFlow<DisplayTarget>`，由 `ChatSessionCoordinator` 协程监听并回收状态。
- [`engine/live/`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/engine/live/)（2 文件，373 行）：`LiveScreenPorts.kt` 定义 4 组窄端口解耦 [`LiveVoiceScreenController.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/LiveVoiceScreenController.kt)（使其可在纯 JVM 单元测试）；`WebSocketDuplexTransportStub.kt` 与 [`RealtimeTransport.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/RealtimeTransport.kt) 为未来全双工音频流预留扩展口。
- 无线 ADB 仍是后台分身的“点火钥匙”而非逐操作数据线；[`BackendLaunchCommand.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/BackendLaunchCommand.kt) 与 [`IPrivilegedBackend.aidl`](app/android/app/src/main/aidl/io/github/kkkhs/pocketrun/IPrivilegedBackend.aidl) 保证强类型跨进程边界。

### 领域协调器与业务仓库（`domain/` 10 文件，1,765 行）

- [`domain/chat/`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/domain/chat/)：`ChatSessionCoordinator.kt`（驱动 `TaskHost` / `SingleTaskContext` / `ChatEngine`）、`BuildDefaultModelSeeder.kt`（仅 Debug 生效）、`ChatErrorFormatter.kt`。
- [`domain/model/ModelConfigRepository.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/domain/model/ModelConfigRepository.kt)：多模型配置 Profile CRUD、一键连接测试与变更前取消在途回合。
- [`domain/memory/MemoryRepository.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/domain/memory/MemoryRepository.kt)：用户记忆管理与 Agent 主动 `memory.remember`。
- [`domain/workspace/`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/domain/workspace/)：`WorkspaceRepository.kt`、`WorkspaceFileNameSanitizer.kt`（支持中文文件名安全清洗与 `OpenDocument` 导入）。
- [`domain/mission/`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/domain/mission/)：`MissionRepository.kt`（定时任务 + 今日动态收件箱统一收口 + 同步 `AlarmManager`）、`ScheduledTaskRunner.kt`。
- [`domain/readiness/HostReadinessRepository.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/domain/readiness/HostReadinessRepository.kt)：统一观测 Linux / 虚拟屏 / 无障碍就绪态。

### 文件与 PRoot Linux 通道

```text
ChatSessionCoordinator / WorkspaceRepository
  → AndroidTaskCapabilities → WorkspaceSession / LinuxSession
  → CommandPipeline → ProcessBuilder (普通 App UID)
  → nativeLibraryDir 中的 PRoot + 最小 Alpine (BusyBox/musl)
```

- [`WorkspaceSession.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/WorkspaceSession.kt)：私有工作区读写与无覆盖原子发布。
- [`CommandPipeline.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/CommandPipeline.kt)：字节管道、输出截断、单调期限与进程回收。
- [`LinuxSession.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/LinuxSession.kt)、[`RootfsInstaller.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/RootfsInstaller.kt)、[`LinuxDirectoryLease.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/LinuxDirectoryLease.kt)：固定 PRoot 参数、资产校验与目录租约。
- [`pocketrun_fs.cpp`](app/android/app/src/main/cpp/pocketrun_fs.cpp)（97 行，`libpocketrun_fs.so` 约 `4.5 KiB`）：提供文件系统基础 JNI，以及仅在 `#ifndef NDEBUG` 下编入的 3 个 `pidfd` 测试辅助函数（供第 9/13 章仪器测试使用，Release 零导出）。
- **历史交互式 PTY 说明**：第 8 章交互式 PTY 源码完整保留在不可变 `chapter-8` Tag；主干产品已统一使用受控 `linux.run_shell` 并移除了未调用的死原生库 `libpocketrun_pty.so`（556 KB stripped / 1.5 MB unstripped）。

### 工具宿主、双协议模型、记忆与运行日志（`taskhost/` 31 文件，8,129 行）

`taskhost/` 严格划分为 **23 个纯 JVM 核心文件**（零 `android.*` 与 `BuildConfig` 依赖，由 `ArchitectureBoundaryTest` 静态锁死）与 **8 个 Android 存储/能力适配文件**：

- **核心编排与协议**：[`TaskHost.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/TaskHost.kt)、[`SingleTaskContext.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/SingleTaskContext.kt)、[`AgentLoop.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/AgentLoop.kt)、[`ChatEngine.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ChatEngine.kt)、[`ToolContract.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ToolContract.kt)、[`ModelToolSurface.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ModelToolSurface.kt)、[`AnthropicModelTransport.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/AnthropicModelTransport.kt)、[`OpenAiModelTransport.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/OpenAiModelTransport.kt)、[`WebSearchClient.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/WebSearchClient.kt)、[`CompleteTaskContract.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/CompleteTaskContract.kt)。
- **8 个 Android 适配文件**：[`AndroidTaskCapabilities.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/AndroidTaskCapabilities.kt)（构造注入 `DeviceControlRouter`，已删除全局注册表）、[`EncryptedSnapshotFile.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/EncryptedSnapshotFile.kt)（独立密钥域原子密文机制）、[`ModelCredentialStore.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ModelCredentialStore.kt)、[`ConversationStore.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ConversationStore.kt)、[`MemoryStore.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/MemoryStore.kt)、[`TaskJournal.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/TaskJournal.kt)、[`ScheduledTaskStore.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ScheduledTaskStore.kt)、[`AgentInboxStore.kt`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/AgentInboxStore.kt)。

## 3. 工具链与环境

| 项目 | 当前要求 | 配置来源 |
| --- | --- | --- |
| Java / Gradle | 完整 JDK 17、Gradle `9.4.1` | [`gradle-wrapper.properties`](app/android/gradle/wrapper/gradle-wrapper.properties)、[`.github/workflows/app.yml`](.github/workflows/app.yml) |
| AGP / Kotlin | AGP `9.2.1`（启用内置 Kotlin + New DSL，无退避开关）、Kotlin `2.2.0` | [`app/android/gradle/libs.versions.toml`](app/android/gradle/libs.versions.toml)、[`app/android/gradle.properties`](app/android/gradle.properties) |
| Android SDK & Native | `compileSdk 37`、`targetSdk 36`、`minSdk 24`、Build Tools `37.0.0`、NDK `27.1.12297006`、CMake `3.22.1` | [`libs.versions.toml`](app/android/gradle/libs.versions.toml)、[`app/android/app/build.gradle`](app/android/app/build.gradle) |
| UI & 生命周期 | Jetpack Compose BOM `2025.05.00`、Lifecycle ViewModel/Compose `2.8.7`、Coroutines `1.10.2` | [`libs.versions.toml`](app/android/gradle/libs.versions.toml)、[`gradle.lockfile`](app/android/app/gradle.lockfile) |
| 测试栈（Scheme A） | JUnit `4.13.2`、Robolectric `4.14.1`、AndroidX Test Core `1.6.1` / Ext JUnit `1.3.0` / Runner `1.7.0` / UI Automator `2.4.1`、Compose `ui-test-junit4` | [`libs.versions.toml`](app/android/gradle/libs.versions.toml)、[`app/android/app/build.gradle`](app/android/app/build.gradle) |
| 模型与网络 | `anthropic-java 3.11.0`、`okhttp 4.12.0` | [`libs.versions.toml`](app/android/gradle/libs.versions.toml) |
| Website Node / Docusaurus | Node `>=24.14.0 <25.0.0`（Pages CI 用 `.nvmrc` 锁 `24.18.0`）、Docusaurus `3.10.2`（显式 docs/theme/sitemap/svgr 插件） | [`.nvmrc`](.nvmrc)、[`website/package.json`](website/package.json) |
| 设备运行条件 | 无障碍看屏与无线 ADB 需 Android 11+；内置 PRoot/Alpine 需 API 34+ `arm64-v8a`（已验证基线为 API 36 ARM64） | 原生运行检查与各章附录 |

设置 `JAVA_HOME` 为完整 JDK 17、`ANDROID_HOME` 为实际 SDK 路径。

## 4. 开发与验证命令（Scheme A）

### Android（本地三层无头单测 + 构建门禁）

在 `app/android/` 运行（与 [`.github/workflows/app.yml`](.github/workflows/app.yml) 一致，推荐追加 `--warning-mode all` 核验零警告）：

```bash
cd app/android
./gradlew :adb:testDebugUnitTest :app:testDebugUnitTest \
  :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest \
  -PpocketrunAbis=arm64-v8a --warning-mode all --max-workers=2 --no-daemon --console=plain
```

- **90 suites / 443 tests**：包含 `:adb`（1 套件 / 4 测）与 `:app`（89 套件 / 439 测），覆盖纯 JVM 领域/ViewModel 测试、5 套 Robolectric Android 框架测试、6 套 Headless Compose UI 测试、`BuildSecurityConfigTest`（6 项）与 `ArchitectureBoundaryTest`（4 项）。
- 首次在代理环境下运行 Robolectric 拉取 SDK Jar 时，可在命令后追加 `-Dhttp.proxyHost=... -Dhttp.proxyPort=... -Dhttps.proxyHost=... -Dhttps.proxyPort=...`。
- 部分 Linux JVM 测试直接依赖 `/proc/self/stat`；在 macOS 上不得通过删测或忽略失败声称全量通过，完整 Linux 回归在 CN Devbox 或 Ubuntu CI 核对。
- 安装、启动与 Release 正式签名环境变量见 [App README](app/README.md#运行)。

### Android 模拟器真屏 CI（`.github/workflows/android-emulator.yml`）

- **`emulator-x86_64`（日常 `ubuntu-latest` API 36 KVM）**：在 `push` 到 `main`、PR 带 `run-emulator` 标签、`workflow_dispatch` 与每周一定时触发；以 `-PpocketrunAbis=x86_64` 运行 7 套 ABI 无关仪器测试 + `ComposeEmulatorSmokeTest`，并自动 `adb pull` 归档真屏截图与报告（14 天）。
- **`emulator-arm64-proot`（`macos-15` Apple Silicon HVF）**：在 `workflow_dispatch` 勾选 `run_arm64_proot=true` 或推送 `chapter-*` / `v*` Tag 时触发；以 `-PpocketrunAbis=arm64-v8a` 运行 `Chapter7*` 与 `Chapter9TaskHostIntegrationTest`。

### Website（教程站构建与依赖审计）

```bash
cd website
npm ci --registry=https://registry.npmjs.org
npm run test:toolchain
npm run typecheck
DOCUSAURUS_NO_PERSISTENT_CACHE=1 npm run build
npm run audit:ci
npm run serve -- --host 127.0.0.1 --port 3000 --no-open
```

`test:toolchain` 校验全部安全 overrides（`tinypool`、`serialize-javascript`、`websocket-driver`、`cross-spawn`、`http-proxy-middleware`、`css-select`/`domutils`、`parse5`）的真实运行时兼容性；断链、断锚与坏 Markdown 图片在 `build` 阶段直接按错误阻断。

### 门禁边界与审计策略

- **单测不等于真机验收**：JVM / Robolectric / Headless Compose UI 验证状态机、框架交互与 UI 渲染契约，不替代真实 UID 2000 Binder、真实 Android Keystore、真实 PRoot/Alpine 内核行为或远端 HTTPS 模型联调。
- **[`lint-staged.config.cjs`](lint-staged.config.cjs)**：已对齐纯原生 Android 与 Website 结构（移除所有旧 `app/` JS/TS/RN 规则），在 Android 侧跑 `:adb:testDebugUnitTest :app:compileDebugKotlin`，在 Website 侧跑 `test:toolchain` / `typecheck` / `build`（不含依赖网络或完整 APK 组装）。仓库未跟踪 `.husky`，CI 与显式命令仍是必需记录。
- **[`scripts/audit-ci.cjs`](scripts/audit-ci.cjs)**：Phase 0 拆换 `@docusaurus/preset-classic` 并增加 overrides 后，17 条阻塞漏洞中已根治 15 条（0 critical），并移除过期 `picomatch` 豁免；目前仅对上游暂无修复版（`<=8.0.0`）的 2 条 `html-minifier-terser` 高危公告（[GHSA-8hjf-fpv2-qp3w](https://github.com/advisories/GHSA-8hjf-fpv2-qp3w) 与 [GHSA-fqqw-8w82-9whr](https://github.com/advisories/GHSA-fqqw-8w82-9whr)）设置 60 天精确有界豁免，有效期至 **`2027-02-28T00:00:00Z`**（仅作用于仓库自有静态 Markdown/HTML 编译，零不可信外部输入）。任何新增 high/critical、范围漂移、到期或非 JSON 输出均直接阻断。

## 5. 架构守卫、安全红线与设备资源边界

### 架构与构建安全红线（自动化强制门禁）

1. **[`ArchitectureBoundaryTest.kt`](app/android/app/src/test/java/io/github/kkkhs/pocketrun/ArchitectureBoundaryTest.kt)（4 项守卫）**：
   - 23 个纯 JVM `taskhost/` 文件禁止出现 `import android.*` 或 `BuildConfig` 引用；
   - `ui/` 层禁止引用 `PocketRunRuntime`、`PocketRunController`、`TaskHostDisplayPortRegistry`、`PocketRunAccessibilityService`、`MainActivity` 或直接调用 `runtime.*`；
   - 全仓主源码禁止 `ACCESSIBILITY_DISPLAY_ID` / `900_001` / `900001` 魔数与 `runBlocking(` 调用；
   - `ui/` 下所有非豁免文件（豁免 `PocketRunIcons.kt` 与 `MarkdownContent.kt`）严格 ≤ 500 行。
2. **[`BuildSecurityConfigTest.kt`](app/android/app/src/test/java/io/github/kkkhs/pocketrun/BuildSecurityConfigTest.kt)（6 项守卫）**：
   - Release 构建禁止引用 `signingConfigs.debug`，无正式凭据时产出 `app-release-unsigned.apk`；
   - Release `BuildConfig` 的 4 个默认模型凭据字段恒为空字符串 `""`；
   - `debugImplementation("androidx.compose.ui:ui-test-manifest")` 等测试依赖仅进入 Debug classpath，`releaseRuntimeClasspath` 零测试污染；
   - `ModelSettings` 在 Release 构建强制 HTTPS-only，仅 Debug 额外允许固定 `http://127.0.0.1:8790`。
3. **死原生库与秘密红线**：主干禁止重新引入未使用的 `libpocketrun_pty.so`；严禁将配对码、API Key、Keystore 密码、Token 或内部机密写入源码、日志、提交或文档。

### 设备、模型与第三方许可边界

- 每条 ADB 均显式 `-s "$SERIAL"`，不使用默认设备；先确认所有权、系统、ABI 与 APK SHA-256 再安装或操作；不操作个人实体主力机。
- `Chapter6HostDeathTest`、`Chapter7HostDeathTest` 与 `Chapter9ProductLinuxHoldTest` 依赖宿主协同协议与排他设备窗口，不纳入默认全类 instrumentation 发现。
- 后端持有的 UiAutomation 观察器与外部 `uiautomator dump` 存在冲突风险（且 `uiautomator dump` 会临时解绑第三方无障碍服务），切勿并行抢占。
- 进程/FD 身份或 procfs 读取未知时不当作已清理，保留原 owner 直到显式验证回收。
- 公开发布仅含允许公开的源码、对应第三方源码/许可与脱敏结果，不公开调试签名 APK。第三方来源见 [`adb/UPSTREAM.md`](app/android/adb/UPSTREAM.md)、[`THIRD_PARTY_NOTICES.md`](app/THIRD_PARTY_NOTICES.md) 和 [`app/third_party/linux/notice/`](app/third_party/linux/notice/)。

## 6. 教程写作规范

**第 5 章是已认可的样板。** 以[实际正文](website/docs/chapter-5.md)检查讲解效果，而不是只检查目录栏目是否齐全。

每章沿一个具体任务推进：

```text
上一章已有能力 → 本章为什么存在 → 具体输入与可见结果
  → 依次做什么 → 每步谁执行/数据怎样变化/真实代码
  → 怎样核对与停止 → 下一章需要什么
```

必须做到：

1. 保持面向 React / TypeScript 开发者的友好类比视角；先说明任务和新概念，避免用长符号链代替原理。
2. 区分执行层（谁）、时间阶段（先后）、数据路径（结果怎样产生）；方法或语言层不等于新进程。
3. 中文动作标题、短段落、一个段落一个主要问题。必要代码放在对应解释旁，尽量小而完整。
4. 实际代码摘录链接固定章节 tag/明确提交，并与该快照匹配；概念示例和真实源码标明，不把当前主干新能力倒算进旧章。
5. 实际截图与操作录屏证明观察到的结果，不能替代原理；**每新增面向用户的产品章节（第 14 章起）合入前，必须显式使用 `-s "$SERIAL"` 在专用 Android 16 ARM64 设备/模拟器安装当版 Debug APK、走通核心产品交互、截取清晰 PNG 与 `screenrecord` 无剪辑 MP4 录屏并逐帧/逐图目视核对排版与脱敏，然后一并嵌入对应章节和验收档案。** 新练习若没重新设备验证明确标明，不借原截图宣称通过。
6. 协议头、隐藏 API、深层预算/生命周期、APK SHA/历史批次放折叠附录；必要权限、失败和停止规则留在相关动作旁。
7. 手机/桌面、实际深浅主题都看；检查图片解码、图中文字、连线方向、溢出和展开附录。SVG 用标题/描述、唯一 ID 和现有主题变量。
8. 文档质量、代码质量、设备行为、公开交付分别验收；“有标题/截图/CI/Release”不代表教程写法达标。
9. 对话里问到的概念与相邻误区写回正文；执行要求/决定写到项目总账，不只留在会话记忆。

## 7. 提交与发布

开发可以先于发布推进，但公开完成需要单独核验：

1. 明确修改分支和范围，保护已有改动；校验代码、文档与必要实际行为。
2. Commit/PR 说明真实变化和证明范围；AI 生成内容注明来源，署名使用实际 agent 的规范身份，不伪造模型版本。
3. PR CI 对准最后的 head；head 更新后旧 CI 不自动算新版本通过。
4. 合并后核对 merge tree 与已验证源、main CI（`app.yml` + `android-emulator.yml` + `pages.yml`），以及线上实际内容。
5. 章节验收完成后建立注释 `chapter-N` 与同名源码 Release；全文档修订保留原 tag，不改写历史源码快照。
6. Release 是完整对应源码归档和 SHA256，不公开 debug APK；匿名下载校验字节、文件范围和第三方对应源码，不只检查 URL 存在。
7. 更新总账、相关章末 PR/Release 链接和状态。把本地 `main` 快进到远端最新，最终记录实际 branch/HEAD/工作树状态。

[Pages CI](.github/workflows/pages.yml) 在 PR 做验证，在 `main` 部署。

## 8. 交接和汇报模板

接手前读 [`PROJECT_RECORD.md`](PROJECT_RECORD.md) 的有效目标、时间线和剩余工作，再读本文件、功能对照与相关章节；不要依赖旧终端 handle、旧资源身份或单次记忆。

每次交接至少给出：

```text
源码：branch / commit / 工作树与已存在改动
任务：本次范围、原目标、下一步依赖
实现：已完成入口与变更
验证：命令/环境/制品版本、通过范围、未测范围
问题：原失败、仍未知项、阻塞以及可以并行的工作
资源：只描述当前已核对的自有资源与清理状态，不含秘密
公开交付：PR / 精确 head CI / merge / Pages / 源码快照
接续：最小下一动作及完成判据
```

## 9. 文档维护责任

- **[`PROJECT_RECORD.md`](PROJECT_RECORD.md)**：有效要求、决策变化、阶段汇报、交接与未归档边界。
- **[`DEVELOPMENT.md`](DEVELOPMENT.md)**：v2 代码入口、工具链、写作、Scheme A 验证、安全红线、发布与交接方法。
- **[`website/docs/architecture.md`](website/docs/architecture.md) & [`architecture-v2.md`](website/docs/architecture-v2.md)**：系统全景与 v2 架构演进实录。
- **[`website/docs/ditto-parity.md`](website/docs/ditto-parity.md)**：功能覆盖、真实原产品证据、缺失/未核实项。
- **[`website/docs/verification-records.md`](website/docs/verification-records.md)**：各章及 v2 重构的权威验收批次、SHA-256、历史失败与审计策略。
- **教程各章**：面向学习者的解释、原位代码、实践与对应历史验收。

新要求或实际状态改变时更新正确位置并交叉链接；同一份验收数字保留一个权威来源，其他文档摘要和链接，不维护多份容易漂移的复制表。
