---
sidebar_position: 2
sidebar_label: 系统全景
title: 系统全景：纯原生 v2 架构如何把一个任务跑通
description: 用清晰的分层视图看懂 PocketRun 当前纯原生 v2 架构的进程边界、Compose + ViewModel 单向数据流、双控机统一抽象、PRoot 通道与自动化边界守卫。
---

import ExecutionDomains from './assets/execution-domains.svg';
import figureStyles from '@site/src/css/tutorial-figures.module.css';

在动手读源码之前，最容易把人绕晕的往往不是某个 API 怎么调，而是**“这段代码到底跑在哪个进程里、用的是谁的权限、状态和数据是怎么穿过去的”**。

这一页是 PocketRun 当前 **纯原生 v2 架构**（第 18—21 章 + [v2 架构重构](architecture-v2.md)）的全景地图。你不需要先记住所有类名，只要先建立起**两类独立执行进程、单向数据流 UI、双控机统一抽象、四道工程守卫**的心智模型，读任何章节或源码目录时都能一眼定位每块拼图的位置。

## 一张图看懂纯原生 v2 全景

```text
┌──────────────────────────────────────────────────────────────────────────────────────┐
│  普通 Android App 进程（App UID，纯原生 Kotlin + Jetpack Compose，零 Node/RN 依赖）    │
│                                                                                      │
│   UI 层 (ui/, 51 文件, 49 非豁免文件 <= 469 行)                                        │
│     PocketRunApp ──▶ Chat / Tasks / Settings / Files / Onboarding / Sheets / Popup   │
│                           │ UI Action                          ▲ StateFlow / Effect  │
│                           ▼                                    │                     │
│   ViewModel 层 (di/PocketRunViewModelFactory 装配 11 个 Feature ViewModel)            │
│                           │                                                          │
│                           ▼                                                          │
│   手工装配根 di/AppContainer（零反射/零 KSP；替代全部全局静态与 runBlocking）            │
│     ├─ core/    AppPreferencesRepository · SystemSettingsNavigator · 通知协调器        │
│     ├─ domain/  ChatSessionCoordinator · Model · Memory · Workspace · Mission · 就绪态 │
│     └─ taskhost/  TaskHost 审批网关 · SingleTaskContext · ChatEngine · 双协议传输       │
│                  （23 个纯 JVM 核心零 android.* 依赖 + 8 个加密存储/能力适配器）          │
│                                       │                                              │
│                  ┌────────────────────┴────────────────────┐                         │
│                  ▼                                         ▼                         │
│    engine/control/DeviceControlRouter          WorkspaceSession / LinuxSession       │
│    （显式 DisplayEngineKind，零 900_001）        （普通 App UID ProcessBuilder）       │
└──────────────────┬───────────────────────────┬─────────────┬─────────────────────────┘
                   │                           │             │
      ┌────────────▼────────────┐ ┌────────────▼──────────┐ ┌▼────────────────────────┐
      │ 控机引擎 A：免配对无障碍  │ │ 控机引擎 B：后台分身    │ │ Linux 工作台通道          │
      │ PocketRunAccessibility  │ │ 无线 ADB 点火 →         │ │ PRoot + 最小 Alpine     │
      │ Service + 零权限浮窗     │ │ app_process (UID 2000)│ │ (BusyBox/musl, App UID) │
      │ (字幕 / 操作指针 / 截屏) │ │ Typed Binder (AIDL)   │ │ + pocketrun_fs.so       │
      └─────────────────────────┘ │ VirtualDisplay 720×1280│ └─────────────────────────┘
                                  └───────────────────────┘
```

很多从 Web 转过来的开发者容易把 UI、ViewModel、Domain 和 `TaskHost` 误以为是多个独立微服务。在 PocketRun 里：

- **Jetpack Compose UI**、**11 个 ViewModel**、**`AppContainer` / Domain 协调器**、**`TaskHost` / `ChatEngine`** 以及 **无障碍服务**，全部运行在**同一个普通 Android App 进程**内，共享同一个普通 App UID。
- 真正独立出去的操作系统进程只有两类：
  1. **shell 后端（`app_process`）**：按需由 App 通过本机无线 ADB 拉起，运行在 **shell UID 2000** 下，专门承载不打扰主屏的 `VirtualDisplay` 手机分身。
  2. **Linux 命令子进程（PRoot + BusyBox/musl）**：由普通 App 直接 `ProcessBuilder` 派生，**依然是普通 App UID**，专门处理私有工作区里的文件与受控 Shell 命令。
- **大模型推理本身**运行在用户配置的远端 HTTPS 接口（或仅 Debug 允许的本地 `http://127.0.0.1:8790` 调试网关）；手机端运行的是官方 Anthropic Java SDK / OkHttp OpenAI 兼容 SSE 传输、消息循环与审批宿主。

## 四层协作与前端概念对照

| PocketRun v2 层次 | 所在位置与关键入口 | 职责 | React / TS 类比 |
| --- | --- | --- | --- |
| **Compose UI + ViewModel** | `ui/feature/*`（51 文件，11 ViewModel） | 渲染无状态界面、派发 `Action`、消费 `StateFlow` 与一次性 `UiEffect`，零直接全局状态读取 | React 无状态组件 + Custom Hook / Zustand Store |
| **手工装配根 `AppContainer`** | `di/AppContainer.kt`、`PocketRunViewModelFactory.kt` | 进程级单点显式装配依赖图、注册 `AppForegroundTracker` 与前台通知协调器，零反射/零 KSP | 应用顶层 Dependency Context Provider |
| **领域与编排层** | `domain/*`（10 文件）+ `taskhost/*`（31 文件） | 拆解对话、模型、记忆、文件、定时任务/今日动态、就绪态与 `TaskHost` 确定性审批循环 | 领域 Service + 状态机 / 权限网关 |
| **双控机与 Linux 执行通道** | `engine/control/`、`engine/live/`、`LinuxSession` | 通过统一抽象路由无障碍直控或 UID 2000 后台分身，并在普通 App UID 下跑受控 PRoot 命令 | Adapter Pattern + 沙箱子进程执行器 |

## 双控机统一抽象（`engine/control/`）与实时看屏（`engine/live/`）

第 21 章引入免无线调试无障碍直控后，PocketRun 同时拥有两条控机引擎；v2 架构用 `DeviceControlRouter` 和显式枚举 `DisplayEngineKind`（`NONE` / `VIRTUAL_DISPLAY` / `ACCESSIBILITY`）将它们收口为统一契约，彻底消除了早期贯穿 4 个架构层的 `900_001` 魔数：

### 引擎 A：免无线调试无障碍直控（大众零门槛）
- 基于标准 `PocketRunAccessibilityService`（`canPerformGestures` / `canTakeScreenshot` / `canRetrieveWindowContent`），通过进程级窄桥 `AccessibilityBridge` 暴露给 `AccessibilityControlBackend`（彻底清零 companion 静态变量）。
- `ScreenCoordinateMapper` 将任意物理屏幕分辨率与统一 `720×1280` 工具坐标系双向映射；`TYPE_ACCESSIBILITY_OVERLAY` 零额外权限绘制悬浮字幕控制窗（`CaptionOverlayWindow`）与可视化操作指针（`CursorOverlayWindow`），截屏前自动隐藏自身浮窗避免遮挡。
- `LiveVoiceScreenController` 通过 `engine/live/LiveScreenPorts` 4 组窄端口与 Android 框架解耦，既支持纯 JVM 单元测试，也通过 `WebSocketDuplexTransportStub` 预留了未来全双工音频流扩展口。

### 引擎 B：UID 2000 后台手机分身（不打扰主屏）
```text
启动阶段：App Kotlin ──(本机无线 ADB)──▶ 系统 adbd ──▶ 拉起 app_process（UID 2000）
                                                            │
                                          通过 ContentProvider 把 Binder 递回 App
                                                            ▼
运行阶段：VirtualDisplayControlBackend ◀── Typed Binder (AIDL) ──▶ shell 后端（UID 2000）
                                                                       │
                                                          VirtualDisplay / 截图 / UI 树 / 输入
```
- **ADB 只是“点火钥匙”**：Binder 建立后即可断开 ADB；`IPrivilegedBackend.aidl` 严格限定强类型方法并校验调用者 UID，绝不暴露任意命令执行后门。
- **双后端共用一套编码与锁模板**：`BaseDisplayControlPort` + `DisplayToolResultEncoder` 统一负责目标校验、可注入 `SettleSleeper`（单测零等待）与完全一致的 `ToolResult` 字段；`DeviceControlRouter` 按 `AUTO` / `ACCESSIBILITY` / `VIRTUAL_DISPLAY` 策略选路，并在任务启动时将 `DisplayEngineKind` 锁死在 `DisplayTarget` 上——即使中途用户切换设置，当前任务也绝不串台，且两后端断连事件统一经 `deathEvents: SharedFlow<DisplayTarget>` 向上游传播。

## 本地文件与 PRoot Linux 通道

文件读写、文档导入与受控 Shell 执行完全不需要 UID 2000：

- **私有工作区与受控命令**：普通 App UID 下通过 `WorkspaceSession`（原子写入与无覆盖发布）、`CommandPipeline`（防死锁字节管道、单调超时与进程回收）和 `LinuxSession` 运行打包在 `nativeLibraryDir` 中的 **PRoot + 最小 Alpine（BusyBox/musl）**，面向对话层暴露经手机审批的 `linux.run_shell`。
- **最小原生 JNI**：主干仅保留 97 行 `pocketrun_fs.cpp`（编译为约 `4.5 KiB` 的 `libpocketrun_fs.so`），Release 构建定义 `NDEBUG` 零测试符号导出。
- **PRoot 不是虚拟机也不提权**：它只在用户态翻译路径，让标准 musl Linux 程序能在 Android 沙箱内运行，内核与权限始终是手机自己的 Android 内核与普通 App UID。

## 贯穿全书的工程底线与自动化守卫

PocketRun 的安全与架构约束不只是写在文档里的约定，而是由代码和单测强制兜底：

1. **模型只提议，不授权**：大模型只能提出工具调用意图，所有高风险工具（修改文件、执行 Shell、点击/输入第三方 App 等）都在 `TaskHost` 停在 `PENDING_APPROVAL`，生成一次性 `requestNonce`，必须经手机界面或悬浮窗内联审批条由用户亲手点同意。
2. **目标显示绝不静默降级**：虚拟屏必须绑定正数 `displayId` 与 `DisplayEngineKind.VIRTUAL_DISPLAY`，释放或失配时立即失败终止，绝不回落到主屏 `0`；无障碍模式则显式标记为 `DisplayEngineKind.ACCESSIBILITY` 并经用户主动授权。
3. **原生层持有资源所有权**：Binder 代理、`VirtualDisplay`、PRoot 子进程与悬浮窗生命周期全部由原生层协调器管理，清理未确认时标记 `UNPROVEN` 并锁槽迫使显式重试。
4. **静态架构与安全守卫（随每次本地测试与 CI 运行）**：
   - **`ArchitectureBoundaryTest`（4 项守卫）**：锁死 `taskhost/` 中 23 个纯 JVM 文件零 `android.*` 与 `BuildConfig` 依赖、锁死 `ui/` 零全局静态/`runtime.*` 直调、锁死全仓零 `900_001` 与 `runBlocking`、锁死全部 49 个非豁免 UI 文件 ≤ 500 行；
   - **`BuildSecurityConfigTest`（6 项守卫）**：锁死 Release 构建永不回退 `debug.keystore`、Release `BuildConfig` 默认凭据恒为空、`releaseRuntimeClasspath` 零测试依赖污染、Release 强制 HTTPS-only。

<details>
<summary>历史架构演进注记：第 1—17 章 React Native 桥接与第 8 章交互式 PTY</summary>

<figure style={{margin: '1rem 0'}}>
  <div style={{overflowX: 'auto'}} tabIndex={0} role="region" aria-label="PocketRun 第 1—13 章早期模块与权限架构图">
    <ExecutionDomains className={`pr-domains-diagram ${figureStyles.diagram}`} role="img" aria-labelledby="pr-domains-title" aria-describedby="pr-domains-desc" style={{display: 'block', width: '100%', minWidth: 640, height: 'auto'}} />
  </div>
  <figcaption>第 1—17 章历史架构快照：UI 层曾由 React Native（TypeScript）经 TurboModule 桥接同进程 Kotlin，并在第 8 章内置了 JNI 交互式 PTY 演示。</figcaption>
</figure>

- **为何早期用 React Native、第 18 章迁纯原生 Compose**：前 17 章从 React/TS 开发者最熟悉的语法切入，手把手拆解跨语言桥接与系统底层；随着底层内核（无线 ADB、Binder、PRoot、`TaskHost`、模型循环）全部落在 Kotlin 中，第 18 章剥离 React Native / Hermes 使 Release APK 由 `27 MB` 降至 `7.9 MB`、冷启动降至 `206 ms`，并让状态以 `StateFlow` 零轮询直推 UI。第 1—17 章教程与历史快照（`chapter-1` 至 `chapter-13` 等）完整保留供学习对照。
- **为何主干切除 `libpocketrun_pty.so`**：第 8 章通过 C++/JNI 打开 `/dev/ptmx` 讲透了伪终端原理（完整可编译实现永久保留在 `chapter-8` Tag）；进入消费级对话产品后，主干统一通过受控 `linux.run_shell` 执行非交互命令，因此在 v2 重构中切除了未调用的 `libpocketrun_pty.so`（剥离后瘦身 556 KB），仅保留 34 行 Debug 专用 `pidfd` 测试 JNI 于 `pocketrun_fs.cpp`。

</details>

---

想看这套 v2 架构是如何一步步从 21 章巨石原型重构出来的，欢迎直接阅读 **[PocketRun v2 架构重构实录](architecture-v2.md)**；如果你是第一次动手跟学底层机制，可以从 **[第 1 章：让界面调用 Kotlin](chapter-1.md)** 循序渐进开始。
