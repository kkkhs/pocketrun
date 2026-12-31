---
sidebar_position: 2
sidebar_label: Ditto 功能对照与路线
title: Ditto 功能对照与后续演进路线
description: 截至第 21 章与 v2 架构重构，如实对照 PocketRun 已落地的纯原生消费级能力与同类 Android AI 助手之间的剩余差距。
---

PocketRun 从第 1—13 章的底层骨架出发，已在 **第 14—21 章与 v2 架构重构**中演进为面向大众的纯原生 Android AI 助手。**我们的目标始终如一：在守住本机执行、严格手机审批与零秘密泄漏底线的前提下，逐步覆盖 Ditto 整体背后的核心能力，同时用清晰可读的开源教程把每一层原理讲透。**

这一页如实记录截至 **第 21 章 + v2 架构重构** 的真实达成状态，以及客观存在的剩余差距。

## 当前进度：已经落地的完整底座（第 1—21 章 + v2 架构）

- **纯原生 UI 与 v2 工程架构（第 18 章 + v2）**：彻底剥离 React Native / Hermes 迁入纯 Kotlin + Jetpack Compose + Material 3（Release APK `~8.2 MiB`、冷启动 `~188–206 ms`）；通过手工 `AppContainer` + 11 个 Feature ViewModel（UDF）+ `ArchitectureBoundaryTest` 与 Scheme A 三层测试闭环（**90 suites / 443 tests**）守住可维护性。
- **双控机统一引擎（第 2—5、16、21 章 + v2）**：经 `DeviceControlRouter` 与显式 `DisplayEngineKind` 统一路由两条控机通道——① **免无线调试无障碍直控** + 零权限 `TYPE_ACCESSIBILITY_OVERLAY` 悬浮字幕/可视化操作指针 + 自动避让浮窗截屏 + 悬浮窗内联审批；② **无线 ADB → UID 2000 独立 `app_process` → Typed Binder → `VirtualDisplay`** 不打扰主屏的后台手机分身。
- **消费级多模态、语音与主动助理（第 14—15、19—20 章）**：OpenAI + Anthropic 双协议流式对话、相册/拍照/系统分享多模态识图、原生一键语音输入与 Markdown 清洗分片朗读、主动记忆 `memory.remember` 与加密记忆库、零依赖 `web.search` + 防 SSRF `web.fetch`、`AlarmManager` 加密定时任务（含开机/时区恢复）与「今日动态」收件箱、前台服务保活与通知栏内联审批、系统快捷浮窗/控制中心磁贴/桌面小组件。
- **私有工作区与受控 Linux 通道（第 6—7、15、20 章）**：普通 App UID 私有工作区、零权限 `OpenDocument` 中文文档导入与内置编辑器、`nativeLibraryDir` 中的 PRoot + 最小 Alpine（BusyBox/musl）受控 `linux.run_shell`（历史第 8 章交互式 PTY 保留于 `chapter-8` Tag，主干已切除未调用的死库 `libpocketrun_pty.so` 瘦身 556 KB）。

## 已知的 Ditto 0.1.14 → 0.1.23 静态对照依据

我们在对齐同类产品时坚持**只认直接静态事实、绝不搬运闭源源码**的原则。针对 **Ditto 0.1.14** 及 **0.1.23** 安装包的高层静态结构分析（Manifest、数据库表结构、资源与组件清单）确认了以下产品架构演进特征：

- **产品形态**：以多会话 AI 对话为主入口，配合数据库持久化 `conversations`、`chat_messages`、`global_memories`、`routines`（定时/快捷例程）与 `token_usage`（按小时统计 Token）。
- **核心页面**：主对话流与虚拟屏实时预览、文件管理器与代码编辑器、交互终端与扩展快捷键栏、记忆管理、MCP 服务配置、Skills 管理、定时例程、引导式无线 ADB 配对以及多通道接入。
- **底层通道**：使用 `nativeLibraryDir` 下的 `libproot.so` / `libproot-loader.so` 与 `libtermux.so` 承载 Alpine Linux 环境，通过 `BinderExchangeProvider` + 高权限后端提供系统能力，并通过前台服务保持任务运行。
- **工具面**：涵盖工作区文件读写编辑、受控 Shell、通用 Android 界面操作与端侧 ML Kit OCR、用户提问（`ask_user`）、记忆写入、例程保存、MCP 工具以及在手机 Linux 内运行外部 CLI Agent。
- **v0.1.23 新增产品方向**：可选主屏幕操控（显式授权主屏采集与视觉边框）、横屏虚拟屏全屏、断网等待恢复与功耗打磨、终端特权桥接 `adb_shell`。

> 上述静态结构分析仅用于明确产品演进方向与能力对照；PocketRun 所有实现均在第 1—17 章 RN + Kotlin 与第 18 章起纯原生 Kotlin + Jetpack Compose 架构下独立从零编写，并始终坚持更严格的手机端人工审批与沙箱边界。

## 能力对照与剩余差距（截至第 21 章 + v2 架构）

### 已实现的核心能力

| 能力维度 | PocketRun 当前状态（第 21 章 + v2） | 对应章节与证据 |
| --- | --- | --- |
| **纯原生对话与消费级体验** | 纯原生 Jetpack Compose + Material 3、去气泡文档流、60fps 流式 Markdown（GFM 表格/可点链接/删除线）、侧滑抽屉搜索、快捷悬浮窗/控制中心磁贴/桌面小组件、全量删除二次确认、前台服务保活与通知栏内联审批、去极客化与开发者模式开关 | [第 17—18 章](chapter-18.md)、[第 20 章](chapter-20.md) |
| **多模态识图与语音交互** | 零权限相册/拍照/系统分享识图（单次流 EXIF 纠偏与 ≤1280px 压缩）、`OpenAiModelTransport` 多模态 `image_url` 与结构化错误分类、原生 `SpeechRecognizer` 语音输入、`TextToSpeech` Markdown 清洗分片朗读 | [第 20 章](chapter-20.md) |
| **联网搜索、定时任务与主动汇报** | 零依赖 Bing RSS `web.search` + 四层防 SSRF `web.fetch`、加密定时任务 + `AlarmManager` 滚动唤醒与开机/时区自恢复、`schedule.list / create / delete` 工具、「今日动态」双标签收件箱 | [第 19 章](chapter-19.md) |
| **免无线调试主屏直控 + 实时看屏** | 标准 `PocketRunAccessibilityService` 免配对直控当前屏、零权限 `TYPE_ACCESSIBILITY_OVERLAY` 悬浮字幕窗与操作指针、自动避让自身浮窗截屏、悬浮窗内联审批、非视觉模型自动降级纯控件树，与 UID 2000 后台分身通过 `DeviceControlRouter` 三档融合 | [第 21 章](chapter-21.md)、[v2 重构实录](architecture-v2.md) |
| **后台虚拟屏第三方 App 操控** | UID 2000 独立 `app_process` + Typed Binder + `VirtualDisplay`（`DISPLAY_IME_POLICY_HIDE` 隔离软键盘）、7 个通用 `app.*` 工具、零落盘 RAM 帧实时预览、前台启动确认、Android 13 无线调试记忆端口自愈与分屏自动退出 | [第 16—19 章](chapter-16.md)、[第 21 章](chapter-21.md) |
| **加密持久化、主动记忆与工作区** | 独立密钥域加密的 `ConversationStore`、`MemoryStore`、`ModelCredentialStore`、`TaskJournal`、`ScheduledTaskStore`、`AgentInboxStore`；支持 AI 主动记忆 `memory.remember`、零权限中文文档导入与内置文件编辑器 | [第 12—15 章](chapter-12.md)、[第 20 章](chapter-20.md) |
| **工程可维护性与测试闭环** | 手工 `AppContainer` + 11 ViewModel（UDF）、49 个非豁免 UI 文件 ≤ 469 行、AGP 9 原生零警告、Release 签名与零凭据防线、Scheme A 本地 90 suites / 443 tests + `ArchitectureBoundaryTest` + GitHub Actions KVM/HVF 分层模拟器 CI | [v2 重构实录](architecture-v2.md) |

### 客观剩余差距与后续演进方向

| 能力维度 | 当前真实状态 | 后续演进方向 |
| --- | --- | --- |
| **全双工实时语音流** | 当前实时看屏采用通用视觉模型的回合制语音/截屏闭环（`MULTIMODAL_TURN`），已在 `engine/live/WebSocketDuplexTransportStub.kt` 预留接口 | 对接 OpenAI Realtime / Qwen-Omni Realtime / Gemini Live 全双工 PCM 音频流与硬件回声消除（AEC），并在实体真机验证连续说话打断（Barge-in）手感 |
| **Linux 用户态与包管理** | Alpine 3.22.8 派生的最小 BusyBox/musl（4 个 ELF），支持受控 `linux.run_shell`；暂不含 `apk` 包管理与外部编码 CLI | 按需在遵守 W^X、体积预算与 GPL/MIT 对应源码义务的前提下扩展工具集与包管理 |
| **特权 `adb_shell` 与交互终端** | 第 8 章交互式 PTY 保留在不可变 `chapter-8` Tag，主干已移除未调用的 `libpocketrun_pty.so`；暂不含 ANSI/TUI 完整终端渲染或面向诊断的 `adb_shell` 命令入口 | 如面向极客开发者重开交互终端模式，需按严格手机审批与独立模块重新评估，并同步维护完整终端渲染器 |
| **高级手势、横屏与端侧 OCR** | 虚拟屏与无障碍已支持点按、滑动、输入与按键；暂不支持横屏虚拟屏自适应、长按/拖拽复合手势，未内置端侧 ML Kit OCR | 面向自绘 UI / 游戏等无障碍树为空的场景，评估轻量端侧 OCR 与横屏/长按手势补充 |
| **MCP、Skills 与 `ask_user`** | 工具集合固定在 `ToolContract` 白名单内；暂未开放动态 MCP Server 接入、可复用 Skills 包或独立的 `ask_user` 结构化追问工具 | 在确保不破坏确定性 Schema 与手机审批边界的前提下，分阶段设计插件化工具与 MCP 沙箱 |
| **Token 统计、自动检索与多 OEM 真机** | 暂未提供按小时聚合的 Token 用量报表或语义向量记忆检索；真机实测目前覆盖 Android 16 ARM64 模拟器与 vivo Android 13 物理机 | 补充跨品牌 OEM（小米/华为/OPPO/三星等）后台保活与无障碍/无线调试适配实测，以及隔夜 Doze 定时唤醒长跑观察 |

## 验收原则（持续生效）

第 0—13 章已发布源码 Release，第 14—21 章与 v2 架构重构已完成主干实现、双端全量门禁与文档对齐（待合入 `main` 并补打 `chapter-14..21` / `v2.0-arch` Tag）。无论后续能力如何扩展，全书始终守住三条不变底线：

1. **逐项对齐**：每个新能力明确记录“预期协议 → PocketRun 实现入口 → 真实场景验证 → 剩余边界”。
2. **不放宽底线**：绝不放松 UID 边界、虚拟屏禁向主屏降级、手机端审批、Release 零内置密钥和可证明清理约束。
3. **写给人看**：每一项新增能力与架构演进，都同步沉淀为清晰、可复现的教程文档与自动化守卫测试。
