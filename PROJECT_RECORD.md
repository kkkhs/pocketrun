# PocketRun 项目记录

这份文档集中记录项目目标、持续要求、关键决策与阶段汇报，供开发和交接使用。读者教程在 [`website/docs/`](website/docs/intro.md)，开发规范在 [`DEVELOPMENT.md`](DEVELOPMENT.md)。

**归档日期：2026-12-30（完整保留 2026-11-25 至第 13 章历史总账原貌，增量补录第 14—21 章与 v2 架构重构交付）。** 历史第 0—13 章成果依据为已公开 PR/Release（第 13 章合并 [`4310efa`](https://github.com/kkkhs/pocketrun/commit/4310efa)）；第 14—16 章已合并至 `origin/main`（[`ed9ad94`](https://github.com/kkkhs/pocketrun/commit/ed9ad94)）；第 17—21 章与 v2 架构重构（Phase 0—6）当前位于工作分支 `refactor/architecture-v2`，待用户确认后统一合入 `main` 并补打 `chapter-14..21` 与 `v2.0-arch` Tag。本记录不是逐字聊天记录，也不声称全部原始验收材料已经入仓。

## 1. 当前有效目标

**从零做出面向大众的纯原生 Android AI 助手，逐步覆盖 Ditto 整体背后的核心能力，同时用清晰可读的开源教程讲透底层机制、工程权衡与架构演进。**

- 面向有 React / TypeScript 背景的学习者与移动端开发者；代码是验证机制的手段，不能只交付功能而不解释原理。
- 保持本机执行路线与严格手机端人工审批底线：主干已从第 18 章迁至纯原生 Kotlin + Jetpack Compose（保留第 1—17 章 React Native 桥接教程与历史 Tag 供对照学习），并在第 21 章补齐免无线调试无障碍直控与 UID 2000 后台分身双引擎融合。
- 固定 Demo、最小 BusyBox/musl、三个固定工具、受控两步任务是第 1—13 章的教学阶段，不是功能上限；第 14—21 章已走向消费级多会话对话、多模态识图、语音输入/朗读、联网搜索、定时任务、今日动态与实时看屏控机。
- 落地 **Scheme A 研发测试闭环**：日常在无真机环境（如 CN Devbox）完成纯 JVM + Robolectric + Headless Compose UI + 架构边界守卫全量回归，由 GitHub Actions API 36 KVM / Apple Silicon HVF 模拟器承担真屏与 ARM64 PRoot 仪器验收。
- 完整功能对照见 [`ditto-parity.md`](website/docs/ditto-parity.md)。只有原产品证据确认的功能才能写成 Ditto 对照项；未经核实的功能和 PocketRun 已知边界分别记录。
- 每章包含实现、可运行检查、清楚的原理与代码对应、实际结果、PR 及章节源码快照。文档质量与功能验收是两个独立条件。

后续要求有变化时，先更新本节的有效基线，再在第 3 节追加日期、理由和影响范围；旧阶段记录保留，不用新目标改写旧事实。

## 2. 执行架构基线

| 约定 | 当前路径与边界（v2 架构） |
| --- | --- |
| UI 与状态管理 | 纯原生 Kotlin + Jetpack Compose + Material 3（第 18 章移除 RN/Hermes）；单向数据流（11 个 Feature ViewModel + `StateFlow` / `Channel`），`ui/` 49 个非豁免文件全部 ≤ 469 行、零全局静态与 `runtime.*` 直调 |
| 依赖装配与进程生命周期 | 手工 [`AppContainer`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/di/AppContainer.kt) + [`PocketRunViewModelFactory`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/di/PocketRunViewModelFactory.kt)（零反射/零 KSP）；`AppForegroundTracker`、`AppPreferencesRepository`、`ForegroundNotificationCoordinator` 清零全局静态与 `runBlocking`；根包四大组件完全限定类名零改动以保 `AndroidManifest.xml` 兼容 |
| 双控机引擎与实时看屏 | [`DeviceControlRouter`](app/android/app/src/main/java/io/github/kkkhs/pocketrun/engine/control/DeviceControlRouter.kt) + 显式 `DisplayEngineKind`（彻底清零 `900_001` 魔数）统一封装两条控机后端：① 免配对无障碍直控（`AccessibilityControlBackend` + `AccessibilityBridge` + 零权限 `TYPE_ACCESSIBILITY_OVERLAY` 字幕/指针）；② 无线 ADB 拉起 UID 2000 独立 `app_process` + Typed Binder + `VirtualDisplay` 后台分身（`VirtualDisplayControlBackend`）。任务绑定后锁定原引擎，虚拟屏绝不向主屏降级 |
| 领域编排与工具宿主 | `domain/{chat,model,memory,workspace,mission,readiness}` 10 文件拆解原巨石控制器；`taskhost/` 保持 23 个纯 JVM 核心文件（零 `android.*` 与 `BuildConfig` 依赖）+ 8 个 Android 存储适配；`TaskHost` 统一负责参数校验、目标绑定、手机审批与可证明清理 |
| Linux 工作环境 | 普通 App UID 下运行 `ProcessBuilder` 管道与 `nativeLibraryDir` 中的 PRoot / 最小 Alpine（BusyBox/musl），提供受控 `linux.run_shell`；第 8 章交互式 PTY 保留于 `chapter-8` Tag，主干已切除未调用的死库 `libpocketrun_pty.so`（瘦身 556 KB），34 行 Debug 专用 `pidfd` 测试 JNI 迁入 `pocketrun_fs.cpp`（Release 零导出） |
| 实时语音与扩展口 | `LiveVoiceScreenController` 通过 `engine/live/LiveScreenPorts` 4 个窄端口与 Android 耦合解耦（支持纯 JVM 单元测试），当前激活 `MULTIMODAL_TURN` 并预留 `WebSocketDuplexTransportStub` 全双工扩展口 |
| 构建安全与质量守卫 | AGP 9.2.1 原生内置 Kotlin + New DSL + `libs.versions.toml`（0 编译/构建警告）；Release 构建永不回退 `debug.keystore` 且 `BuildConfig` 默认凭据恒为空（`BuildSecurityConfigTest` 6/6）；Scheme A 本地闭环 90 suites / 443 tests + `ArchitectureBoundaryTest`（4 项静态守卫）+ GitHub Actions KVM/HVF 分层模拟器 CI |

模型推理在 endpoint 对应的服务，手机运行 SDK（Anthropic Java SDK 3.11.0 + OkHttp OpenAI 兼容 SSE 传输）、回合控制和工具宿主。更详细的现状见[系统全景](website/docs/architecture.md)、[v2 架构重构实录](website/docs/architecture-v2.md)和[开发调用链](DEVELOPMENT.md#2-代码入口与调用链)。

## 3. 要求与关键决策时间线

下列“要求记录”依据当时明确的会话要求整理；“交付记录”由 PR/Release 可独立核对。部分早期研究没有完整原始材料，不能据此补造原文或推断未确认的产品功能。

| 日期/阶段 | 要求或决定 | 理由与后续影响 |
| --- | --- | --- |
| 2026-11-13 | 确立 Android AI 助手与配套教程项目；重点学习框架和运行逻辑 | 讲清调用链和实现过程，不只产出 App；从 React/TS 经验衔接 |
| 早期研究阶段，具体日期未统一归档 | 研究 Ditto 的文章、APK 与可读实现；采用相近执行核心 | 原始材料的证据范围单列，静态重建不是原始源码或实际设备结果 |
| 2026-11-13 | 参考 riba2534 博客的技术表达 | 学习短段落、具体例子和图文组织，不复制正文，不据此更换应用架构 |
| 2026-11-16—17 | 加强章节递进、配图和概念解释；聊天里澄清的问题写回教程 | 让读者知道上一章得到什么、本章为什么存在、下一步能做什么 |
| 2026-11-17 | 每章附实际 PR；验收发布后建立注释 tag 与源码 Release | 后续 main 继续演进时，读者仍能检出当章结束状态；不公开调试签名 APK |
| 2026-11-18 | 第 5 章按一个具体任务重写，区分执行层、时间阶段和数据路径；成为认可样板 | 中文动作标题、原位代码、必要说明；协议和详细验收放附录。标准持续适用于前后所有章节 |
| 2026-11-18 | 先沿 Ditto 执行核心推进，不让 Eta/Mika 的产品化候选中途替换路线 | 开发次序与最终功能范围不同；MCP/subagent 等是否属于 Ditto 需要直接证据 |
| 2026-11-18—20 | Devbox 承担到第 9 章的开发与交付；主会话随后推进第 10—11 章 | 中途方案由负责人判断，必要时有界委派与独审；不能多人同时写同一文件或操作同一设备 |
| 2026-11-19 | 开发与发布分开推进，不因 GitHub 发布阻塞就停止所有后续工作 | 下一章依赖已验证代码，不依赖前章已建立 Release；保留待发布清单，最后仍完成发布验收 |
| 2026-11-20 | 主会话接管本地第 7—11 章剩余设备/模型验收与发布 | 使用任务专用模拟器与合法模型配置，保留 Devbox 成果，停止重复云验收；不操作个人手机 |
| 2026-11-23 | 第 7—11 章阶段验收与源码交付收口 | 各章制品、正常/失败批次、实际 UI/模型与资源证据分开；见第 4 节和各章附录 |
| 2026-11-24 | 用户指出第 6 章起未持续落实认可写法，要求重新审校 | 不能把有截图、栏目、CI/Release 当作文档已达标；[PR #22](https://github.com/kkkhs/pocketrun/pull/22) 重整第 6—11 章 |
| 2026-11-24 | 阅读准备度检查后修正共享参考和前置条件 | [PR #23](https://github.com/kkkhs/pocketrun/pull/23) 同步架构/路线图，明确 Linux 条件、standalone Debug 与模型预检范围 |
| 2026-11-25 | 明确最终复刻 Ditto 整体背后功能，并记录缺失 | 最小环境不是终局；[PR #24](https://github.com/kkkhs/pocketrun/pull/24) 增加功能对照与待核实项 |
| 2026-11-25 | 补清第 6/7/9/11 章概念：进程基础、内核/用户态/PRoot、异步批准、Kotlin Agent | 同一 PR #24 把对话解释写回正文；不只在聊天中回答 |
| 2026-11-25 | 要求项目要求、汇报和开发文档存入仓库，并同步本地 main | [PR #25](https://github.com/kkkhs/pocketrun/pull/25) 建立本文件与 DEVELOPMENT.md；以后接手不依赖单个会话记忆或临时终端状态 |
| 2026-11-26—27 | 进入第四部分产品化阶段（第 14—16 章），并将真机/模拟器实拍 PNG 与无剪辑录屏定为产品章节必过门禁 | 依次合入 [PR #31](https://github.com/kkkhs/pocketrun/pull/31)（多会话流式对话）、[PR #32](https://github.com/kkkhs/pocketrun/pull/32)（双协议 + 受控 Shell + 文件编辑器）、[PR #33](https://github.com/kkkhs/pocketrun/pull/33)（实机图录门禁）与 [PR #34](https://github.com/kkkhs/pocketrun/pull/34)（第三方 App 后台虚拟屏操控） |
| 2026-12-03 | 彻底剥离 React Native / Hermes 迁移至纯原生 Jetpack Compose（第 18 章），随后推进 Super Agent 联网搜索、定时任务与「今日动态」（第 19 章） | 内核本就在 Kotlin，剥离 RN 使 Release APK 由 `27 MB` 降至 `7.9 MB`、冷启动降至 `206 ms`、`StateFlow` 零轮询直推；第 1—17 章 RN 教程与历史 Tag 完整保留 |
| 2026-12-14—22 | 确立面向大众消费级定位，落地消费化 1.0/2.0（第 20 章）与免无线调试「实时语音看屏控机」（第 21 章） | 零权限相册/拍照识图、语音输入朗读、主动记忆、去极客 UI 与 16 项真机/模拟器 QA 修复；通过标准 `AccessibilityService` + `TYPE_ACCESSIBILITY_OVERLAY` 降低控机门槛，并与无线 ADB 分身双引擎融合 |
| 2026-12-30 | 在 CN Devbox 隔离 worktree 启动并完成 v2 整体架构重构（Phase 0—6）与 Scheme A 测试闭环 | 保留第 1—21 章全部能力，保持 `:app` + `:adb` 双模块便于教程阅读；消除 4 大巨石文件、10 处 `900_001` 魔数、6 处全局静态与死 PTY 栈；根治 15/17 Website 阻塞漏洞并建立 2 条 `html-minifier-terser <= 8.0.0` 有界豁免至 `2027-02-28`；落地 Robolectric + Headless Compose UI + `ArchitectureBoundaryTest` + GitHub Actions KVM/HVF 分层模拟器 CI |

写作参照：[博客入口](https://blog.riba2534.cn/)；[DeepSeek Harness 架构文章](https://blog.riba2534.cn/blog/2026/agent%E7%9A%84%E5%BF%92%E4%BF%AE%E6%96%AF%E4%B9%8B%E8%88%B9-deepseek-harness%E6%9E%B6%E6%9E%84%E8%AE%BE%E8%AE%A1/)。技术配图参考 Feishu CLI 画板的布局、连线与排版；参考图规范不等于获准写入飞书。

## 4. 阶段成果与公开证据

第 0—13 章教程和源码 Release 已公开；这表示对应章节的实现与记录已交付，不表示 Ditto 完整功能覆盖或所有 Android/OEM 通过。

| 章节 | 阶段产物 | 实现/相关 PR | 源码快照 |
| --- | --- | --- | --- |
| 0 | 教程站与发布流程 | [#1](https://github.com/kkkhs/pocketrun/pull/1) | [chapter-0](https://github.com/kkkhs/pocketrun/releases/tag/chapter-0) |
| 1 | React → Kotlin 与设备信息 | [#2](https://github.com/kkkhs/pocketrun/pull/2)、[#3](https://github.com/kkkhs/pocketrun/pull/3)、[#4](https://github.com/kkkhs/pocketrun/pull/4) | [chapter-1](https://github.com/kkkhs/pocketrun/releases/tag/chapter-1) |
| 2 | App 自有无线 ADB | [#5](https://github.com/kkkhs/pocketrun/pull/5) | [chapter-2](https://github.com/kkkhs/pocketrun/releases/tag/chapter-2) |
| 3 | UID 2000 后端与 Binder | [#6](https://github.com/kkkhs/pocketrun/pull/6) | [chapter-3](https://github.com/kkkhs/pocketrun/releases/tag/chapter-3) |
| 4 | VirtualDisplay 与 Demo 路由 | [#7](https://github.com/kkkhs/pocketrun/pull/7) | [chapter-4](https://github.com/kkkhs/pocketrun/releases/tag/chapter-4) |
| 5 | 截图、UI 树、定向输入及再观察 | [#8](https://github.com/kkkhs/pocketrun/pull/8)、[#9](https://github.com/kkkhs/pocketrun/pull/9) | [chapter-5](https://github.com/kkkhs/pocketrun/releases/tag/chapter-5) |
| 6 | 私有 workspace 与命令管道 | [#11](https://github.com/kkkhs/pocketrun/pull/11)、[#15](https://github.com/kkkhs/pocketrun/pull/15) | [chapter-6](https://github.com/kkkhs/pocketrun/releases/tag/chapter-6) |
| 7 | 最小 PRoot/BusyBox/musl 与所有权恢复 | [#12](https://github.com/kkkhs/pocketrun/pull/12) | [chapter-7](https://github.com/kkkhs/pocketrun/releases/tag/chapter-7) |
| 8 | 真实 JNI/PTY、输入、resize、退出与清理 | [#13](https://github.com/kkkhs/pocketrun/pull/13) | [chapter-8](https://github.com/kkkhs/pocketrun/releases/tag/chapter-8) |
| 9 | 三个固定工具与手机逐次批准 | [#14](https://github.com/kkkhs/pocketrun/pull/14) | [chapter-9](https://github.com/kkkhs/pocketrun/releases/tag/chapter-9) |
| 10 | 一个目标、两条保留的真实步骤 | [#17](https://github.com/kkkhs/pocketrun/pull/17)、[#20](https://github.com/kkkhs/pocketrun/pull/20) | [chapter-10](https://github.com/kkkhs/pocketrun/releases/tag/chapter-10) |
| 11 | Kotlin 真实模型循环与加密配置 | [#18](https://github.com/kkkhs/pocketrun/pull/18)、[#20](https://github.com/kkkhs/pocketrun/pull/20) | [chapter-11](https://github.com/kkkhs/pocketrun/releases/tag/chapter-11) |
| 12 | 用户可管理的跨任务记忆 | [#27](https://github.com/kkkhs/pocketrun/pull/27) | [chapter-12](https://github.com/kkkhs/pocketrun/releases/tag/chapter-12) |
| 13 | CSV→Demo→结果文件与中断后新任务核对 | [#28](https://github.com/kkkhs/pocketrun/pull/28) | [chapter-13](https://github.com/kkkhs/pocketrun/releases/tag/chapter-13) |
| 14 | 多会话流式对话壳、加密会话与通用工作区工具 | [#31](https://github.com/kkkhs/pocketrun/pull/31)、[#33](https://github.com/kkkhs/pocketrun/pull/33) | 已合入 `main @ 869c0d5`（待补打 `chapter-14` Tag） |
| 15 | OpenAI/Anthropic 双协议、受控 PRoot Shell 与文件编辑器 | [#32](https://github.com/kkkhs/pocketrun/pull/32)、[#33](https://github.com/kkkhs/pocketrun/pull/33) | 已合入 `main @ 61c851d`（待补打 `chapter-15` Tag） |
| 16 | 第三方 App 后台虚拟屏操控、内嵌实时预览与断网重试 | [#34](https://github.com/kkkhs/pocketrun/pull/34) | 已合入 `main @ ed9ad94`（待补打 `chapter-16` Tag） |
| 17 | Logo B2、60fps 流式 Markdown、三大 Sheet 与真机无线自愈 | 本地提交 `7340997`（分支 `feat/chapter-18-native-jetpack-compose`） | 待合入 `main` 后补打 `chapter-17` Tag |
| 18 | 剥离 RN 迁纯原生 Jetpack Compose、快捷窗/磁贴/小组件 | 本地提交 `5aca0cb` / `0e7db61` | 待合入 `main` 后补打 `chapter-18` Tag |
| 19 | Super Agent 联网搜索/防 SSRF、定时任务与今日动态收件箱 | 本地提交 `d917025` | 待合入 `main` 后补打 `chapter-19` Tag |
| 20 | 大众消费化 1.0—2.0（识图/语音/主动记忆/去极客与 16 项 QA） | 本地提交 `36a0e72`..`b93bc79` | 待合入 `main` 后补打 `chapter-20` Tag |
| 21 | 免无线调试实时语音看屏控机、零权限浮窗与双引擎融合 | 本地提交 `c836bad` | 待合入 `main` 后补打 `chapter-21` Tag |
| v2 | 架构重构 Phase 0—6（DI/UDF/双控机抽象/安全/Scheme A/文档对齐） | `refactor/architecture-v2`（13 个原子提交） | 待用户确认合入 `main` 并打 `v2.0-arch` Tag |

交付与文档补充：

- [PR #10](https://github.com/kkkhs/pocketrun/pull/10)：第 0—4 章任务式讲解。
- [PR #16](https://github.com/kkkhs/pocketrun/pull/16)：instrumentation 观察器的框架线程收尾修复及回归。
- [PR #20](https://github.com/kkkhs/pocketrun/pull/20)：第 10—11 章本地验收、固定 Debug 网关策略与来源截图；chapter-11 固定于其合并 `8f95aa7`。
- [PR #21](https://github.com/kkkhs/pocketrun/pull/21)：已发布状态与源码快照链接。
- [PR #22](https://github.com/kkkhs/pocketrun/pull/22)：第 6—11 章任务主线、64 段固定源码摘录和六张图。
- [PR #23](https://github.com/kkkhs/pocketrun/pull/23)：整体阅读准备度、共享参考与运行前置。
- [PR #24](https://github.com/kkkhs/pocketrun/pull/24)：执行概念与完整 Ditto 目标/缺口。

### 第 7—11 章收口汇报摘要

| 范围 | 已记录结果 | 不能据此推出 |
| --- | --- | --- |
| 第 7 章独立包 | 实际 UI、正常演示、12 项生命周期、7 个死亡恢复场景 | 完整 Alpine、包管理或所有 OEM 兼容 |
| 第 8 章独立包 | 真实 PTY、6 项生命周期、App/tracer 死亡恢复、原 120 秒产品期限与自有资源检查 | 完整终端模拟器；新增 CSV 交互阅读练习已重新设备验收 |
| 第 9 章独立包 | 真实手机请求/批准/拒绝、固定 CSV、显示观察/输入、执行中取消和原 5 秒期限 | 任意 App 自动化或通用命令工具 |
| 第 10 章独立包 | 同一目标保留设备和手机批准 CSV 两条结果，核对后完成 | 跨进程死亡持久任务、长期记忆 |
| 第 11 章正常集成包 | 本机 Ferry/Seed 2.1 Turbo，3 回合、2 个真实工具、CSV 3 行，来源与清理确认；520 输出 token、3157 字节模型上下文 | 这是 Claude Opus；完整手机自动化或此前网络故障根因已修复 |

原失败继续保留：第 7 章历史 rootfs 重用失败；第 8 章总 FD 差额与后来精确资源检查分开；第 11 章审批过期和第三回合 `MODEL_TRANSPORT_ERROR` 不由后续成功改写。日期、完整 App/Test SHA、runner 和证据范围以各章附录及 Release 为准，不在多个文档重复复制易失真的全部数字。

### 第 12 章开发与验收汇报（2026-11-25—26）

[PR #27](https://github.com/kkkhs/pocketrun/pull/27) 实现用户加密记忆：8条/每条256 UTF-8字节、明文快照4096编码字节，任务最多选择4条/2048编码字节；CAS、明确模型目的地确认、旧上下文取消与原host保槽。代码检查点 `de9cf23`，与后来合入的已发布 [PR #26](https://github.com/kkkhs/pocketrun/pull/26) 文档整理分开，后者按相同字节保留。

实际同一冻结App包完成 A→纠正B→重启重新选择B→删除并等待空快照→重启为空→旧入口无记忆任务。A/B各121记忆编码字节、同noteID不同版本；设备16/API36/ARM64、手机批准CSV3行和原两步账本均核对。恶意“自动批准CSV”的笔记仍待手机决定；删除后实际 `cancelled / MEMORY_CHANGED`、IDs空、0记忆编码字节。

100项taskhost JVM、90项UI与11项Android机制检查通过。Debug APK `26b16f6e0d97d47b99afa466f1644b767884c1a803c5ec4dd8189705985db847`；Test APK `a1111bcefc964bcef430a95ddc4cffe02ac2f5644d99b070bb5e469cfde01793`。原UI批准过期、读取超时、首轮传输失败、未等删除完成的旧B现状和空JSON断言错误分别保留，不由后续通过改写。详情见[第12章](website/docs/chapter-12.md)；PR27/main CI/Pages与线上图片源码一致性通过，`chapter-12`固定`6f4ee43`、544文件源码归档匿名下载/SHA256核验完成。当时第13章另行推进；其后续验收与交付见下节。

### 第 13 章开发汇报（2026-11-26）

按已批准的第12—13章计划，在 `feat/chapter-13-complete-task` 基于第12章合并推进固定 CSV→模型报告→自有 Demo 真实输入→再观察→无覆盖文件发布/读回。实现复用原 TaskHost、SingleTaskContext 和 typed Binder，增加明确完整任务入口、最终原生完成门和独立加密运行 journal；中断后只能新 run 核对，不恢复旧授权。

100项 UI 回归及 App typecheck/lint/audit 已通过。首次 UI 检查的两个问题（不完整完成记录、解析失败后旧批准按钮）已修正并保留原失败；新增原生夹具的工具名/SDK字段、Android公开常量编译错误另行留痕。独审发现最终观察期间输入可能变化，已补最后一次输入摘要复查和回归检查。源码检查点 `955f77a` 已提交：133项选定JVM与ARM64 Debug/Release/AndroidTest构建通过；同一冻结App/Test包7项隔离Android journal/文件检查通过。真实 App/模型已完成六步CSV→Demo→结果文件闭环，原生completed与真实文件读回一致；待批准与输入后未观察的中断重启通过，无旧批准/模型自动重放。发布窗口首轮宿主轮询晚于journal提交，实际只观察到output_verified/interrupted，原失败保留。仅AndroidTest包含的FileObserver/pidfd助手随后实际命中：文件已存在，重启journal仍interrupted/demo_verified/publish、未确认输出摘要；助手句柄已确认清理。新run恢复6步通过，已有输出inode/大小/时间/字节不变；同一准确Demo的新任务仅读取、观察、核对已有文件3步，没有再次输入。最终5d7208e源码的App/Test三制品重新冻结，7项Android及真实6步模型任务再验通过。开发阶段先建立[PR #28](https://github.com/kkkhs/pocketrun/pull/28)草稿，源码427c31c的Android/网站PR CI通过；最终交付另按下面的精确head与发布记录核对。

教程按任务、数据、执行身份和返回路径写入[第13章](website/docs/chapter-13.md)，开发入口与恢复约束同步到 DEVELOPMENT.md。第12章已发布状态后续文案保留，原 chapter-12 tag 不改写。

### 第 13 章发布收口（2026-11-26）

最终PR head `1b2afff`的Android/网站CI通过，合并`4310efa`的main Android CI与Pages通过；线上正文、图解和两张证据图片与源码核对。[chapter-13源码Release](https://github.com/kkkhs/pocketrun/releases/tag/chapter-13)及注释tag固定该合并，完整564文件归档和对应第三方源码/许可，匿名下载/SHA256与源码范围已核验。

任务专用App后端与ADB连接已关闭，原无线调试关闭状态已恢复，本轮8790转发及本地教程预览已清理；已有网关、个人手机、历史云资源和保留stash未操作。实际失败继续按制品批次留痕；两章完成不表示完整Ditto功能或全部OEM兼容已完成。

### 第 14—21 章产品演进与实机验收汇报（2026-11-26—2026-12-22）

```text
日期：2026-11-26 至 2026-12-22
事项：开发汇报 / 实机验收
结论与理由：
  在保持 TaskHost 审批与沙箱底线的前提下，完成第 14—21 章从极客面板到大众消费级纯原生 AI 助手的连续演进：
  1) 第 14—16 章（PR #31—#34，已合入 origin/main @ ed9ad94）：落地多会话流式对话、双协议模型、受控 PRoot Shell、文件编辑器与第三方 App 后台虚拟屏操控，并确立产品章节真机/模拟器截图与无剪辑录屏必过门禁；
  2) 第 17—19 章（7340997..d917025）：在 vivo Android 13 真机完成 Logo B2 与无线调试自愈，彻底剥离 React Native 迁入纯原生 Jetpack Compose（Release APK 27 MB → 7.9 MB，冷启动 206 ms），并补齐联网搜索/防 SSRF 抓取、AlarmManager 定时任务与「今日动态」收件箱；
  3) 第 20—21 章（36a0e72..c836bad）：落地多模态识图、主动记忆、语音输入/朗读、去极客 UI 与 4 轮 API 36 模拟器 16 项真 Bug 根治；随后基于标准 AccessibilityService 与 TYPE_ACCESSIBILITY_OVERLAY 落地免无线调试「实时语音看屏控机」并融合无线 ADB 分身双引擎。
影响范围与源码版本：origin/main @ ed9ad94（ch14—16）与 origin/feat/chapter-18-native-jetpack-compose @ c836bad（ch17—21）。
证据：website/docs/chapter-14.md 至 chapter-21.md、website/docs/verification-records.md 各章实拍截图/录屏与 Release APK SHA-256。
未完成 / 原失败 / 下一步：ch17—21 尚未合入 main 且 chapter-14..21 Tag 尚未补打；历次真机/模拟器排障原失败完整留痕于 verification-records.md；AOSP 模拟器无中文离线语音包，真机连续语音手感与多品牌 OEM 适配留待后续真机验证。
```

### v2 架构重构与 Scheme A 测试闭环汇报（2026-12-30，Phase 0—6）

```text
日期：2026-12-30
事项：架构重构交付汇报 / 阶段门禁验收
结论与理由：
  在保留第 1—21 章全部产品与底层能力且 AndroidManifest.xml 零改动的前提下，分 Phase 0—6 在 CN Devbox 隔离 worktree 完成 v2 工程化重构：
  - Phase 0 (334799a)：Release 签名解耦（无凭据产出 app-release-unsigned.apk 绝不回退 debug.keystore）且 Release BuildConfig 默认凭据恒为空（BuildSecurityConfigTest 6/6）；Website 拆换 preset-classic 为显式 docs/theme/sitemap/svgr + overrides，根治 15/17 阻塞漏洞（0 critical），移除过期 picomatch 豁免并仅对 2 条无上游补丁 html-minifier-terser <= 8.0.0 设 60 天精确有界豁免至 2027-02-28，engines.node 调整为 >=24.14.0 <25.0.0；
  - Phase 1a/1b (4a088c8 / b959702)：迁移 34 行 Debug pidfd JNI 至 pocketrun_fs.cpp，删除 13 个死 PTY/RN 残留文件（剔除 556 KB stripped libpocketrun_pty.so），清零 5 类 Kotlin 警告；移除 AGP 9 退避开关启用内置 Kotlin + New DSL + gradle/libs.versions.toml；
  - Phase 2 (9b96f97)：显式 DisplayEngineKind 清零全仓 10 处 900_001 魔数，落地 engine/control/（7 文件）与 engine/live/（2 文件）统一双控机抽象与实时看屏窄端口；
  - Phase 3a/3b (cca6569 / 7f001c3)：落地手工 AppContainer、AppForegroundTracker、AppPreferencesRepository、SystemSettingsNavigator、ForegroundNotificationCoordinator 清零 6 处全局静态与 3 处 runBlocking；拆分 PocketRunController 为 domain/ 10 文件；
  - Phase 4a—4d (a3decdd / 3766985 / 9407eed / e8343ac)：引入 Lifecycle ViewModel/Compose 2.8.7 与 PocketRunViewModelFactory，拆解 AgentSheets、TasksScreen、ChatScreen 及剩余 5 屏/入口至 UDF/ViewModel，删除 PocketRunRuntime.kt 与 PocketRunController.kt，49 个非豁免 UI 文件全部 <= 469 行；
  - Phase 5a/5b (c781a8f / 6df28db)：落地 Scheme A（Robolectric 4.14.1 + 5 套框架单测 + 6 大屏幕 Headless Compose UI 测试 + ArchitectureBoundaryTest 4 项静态守卫，total 90 suites / 443 tests passed，0 fail/skip/warning，releaseRuntimeClasspath 零测试污染）+ ComposeEmulatorSmokeTest + .github/workflows/android-emulator.yml（日常 ubuntu-latest x86_64 KVM + 按需/Tag macos-15 ARM64 HVF）；
  - Phase 6：全面对齐 8 份核心文档与 chapter-8.md 历史提示框，新增 website/docs/architecture-v2.md 并注册侧边栏，同步更新 lint-staged.config.cjs，双端全量门禁全绿。
影响范围与源码版本：隔离 worktree 分支 refactor/architecture-v2（基于 c836bad 共 13 个原子提交；只读原仓与远端均未触碰）。
证据：app/android 全量 Gradle 测试/构建日志（90 suites / 443 tests，0 warnings）、app-release-unsigned.apk（8,616,361 B，SHA-256 74559b4e1478ce4ee0f82ce9e30e478081251c7ee734d3f1994d12588eba2d71）、website npm ci / test:toolchain / typecheck / build（0 broken links）/ audit:ci 全绿日志、website/docs/architecture-v2.md。
未完成 / 原失败 / 下一步：按安全红线未执行 git push / merge / 建 Tag / 删分支，待用户审阅确认后执行推送、合入 main、补打 chapter-14..21 与 v2.0-arch Tag，并在 GitHub Actions 触发首次 API 36 KVM 真屏冒烟校验。
```

## 5. 开发与交接约定

- 主会话负责需求、依赖、决策和总文档；默认直接推进，必要时只开有明确边界的 worker，再做阶段性独审。
- 同一文件只有一个 writer；写者与独审职责分开。已委派的搜索不在主会话重复执行。
- 自主中途判断不等于绕过权限、操作未授权设备、关闭产品批准或伪报验收。
- 开发与发布可以分开排队；发布阻塞只暂停依赖它的动作，不拖住已经具备代码基础的后续实现。
- 交接必须给出源码提交、实际状态、已验证范围、原失败、剩余任务、资源归属及下一步；不能只给一个终端或“都通过了”的结论。
- 本地文档可以随开发维护；共享文档/飞书仅按明确要求写入。公开仓库不放秘密、配对码、设备连接信息或未经授权的内部原文。

## 6. 剩余工作

这是后续开发的入口，不是完整原产品能力已经核实的声明：

1. **Git 收口与云端模拟器首跑**：经用户确认后将 `refactor/architecture-v2` 推送并合入 `main`，补打 `chapter-14..21` 与 `v2.0-arch` 注释 Tag，并在 GitHub Actions 运行 `.github/workflows/android-emulator.yml` 校验 API 36 KVM 真屏冒烟与 ARM64 PRoot 套件。
2. **全双工实时语音流**：基于 `engine/live/WebSocketDuplexTransportStub` 扩展口接入标准 WebSocket 全双工音频（OpenAI Realtime / Qwen-Omni Realtime / Gemini Live）与真机连续语音/打断实测。
3. **Linux 能力与特权诊断扩充**：按[功能对照](website/docs/ditto-parity.md)按需评估更完整的 Alpine 用户态、`apk` 包管理与受控 `adb_shell`，保持 W^X 与对应开源许可合规。
4. **高级 Agent 生态**：按优先级规划 MCP 外部工具、Skills 复用机制、`ask_user` 显式提问、端侧 OCR 与横屏虚拟屏支持。
5. **多品牌 OEM 真机适配与依赖复审**：覆盖更多 Android 版本与主流 OEM 机型真机适配；在 `2027-02-28` 前复查 `website/` 中 `html-minifier-terser <= 8.0.0` 上游修复进展并清理临时豁免。
6. **原始资料脱敏归档**：将必要的历史验收录屏与原始研究记录维持脱敏索引；见下一节。

## 7. 记录边界与尚未入仓资料

本次统一的是有效要求、主要决策和阶段汇报，不是把所有会话、日志和私有材料公开归档：

- Devbox 的原 goal、写作指南和停止交接文件曾保存在仓库外；本文件和 DEVELOPMENT.md 已吸收其可公开的目标与执行规范，不保证原外部文件仍可访问。
- Ditto 内部文章正文、原 APK 和完整重建材料没有在当前仓库形成可重新核查的完整资料集。现有静态对照保留明确版本与局限；不能把缺资料理解成没有该功能。
- 原始设备/模型 runner、截图和宿主资源观察部分在私有或临时目录中；已公开教程保存摘要与版本关联。临时目录不是长期档案，不声称原始日志都随源码 Release 发布。
- 配对码、token、provider secret、CLI/OAuth 认证和其他敏感值不进入本记录、源码、日志或公开附件。后续归档只保存允许公开且足以支持结论的资料。
- 本次整理不重新运行设备验收；既有记录仍按对应源码、APK 和批次解释。

## 8. 后续更新格式

有新的要求、开发进展、阻塞、交接或发布时，在本文件追加最小可核对记录：

```text
日期：YYYY-MM-DD（不确定则写阶段，不补猜日期）
事项：要求 / 决策 / 开发汇报 / 验收 / 交接 / 发布
结论与理由：
影响范围与源码版本：
证据：仓库文件、PR、CI、Release 或允许公开的记录
未完成 / 原失败 / 下一步：
```

更新有效目标时同步第 1 节；实现缺口更新 ditto-parity.md；开发方法更新 DEVELOPMENT.md；教学解释写回相应章节。不要把只有工具存在、代码可编译、一个局部测试通过写成整体功能完成。
