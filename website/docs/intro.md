---
sidebar_position: 1
sidebar_label: 课程导读
slug: /
title: 从零构建一个 Android AI 助手
description: 面向 React / TypeScript 与移动端开发者，从第一行桥接代码走到纯原生 Jetpack Compose、双控机实时看屏、Linux 环境、大模型工具循环与 v2 工程架构。
---

import TaskFlow from './assets/task-flow.svg';
import CourseRoadmap from './assets/course-roadmap.svg';
import figureStyles from '@site/src/css/tutorial-figures.module.css';

如果你平时写 React 和 TypeScript，在电脑上搭一个 AI Agent 其实并不难：写个循环调用大模型 API，挂几个 Node.js 工具，读写本地文件、跑跑 shell 命令，一个原型很快就能跑起来。

但把战场搬到 **Android 手机** 上，几乎所有习以为常的前提都会瞬间失效：

- **没有 Node.js 运行时**：无论是历史章节（第 1—17 章）用来演示跨层桥接的 React Native / Hermes，还是第 18 章起彻底转向的纯原生 Kotlin + Jetpack Compose，你都不能直接 `import fs` 或 `child_process`。
- **普通 App 摸不到别的 App**：出于沙箱安全，你的 App 既不能随便截别的页面，也不能给别的输入框发点击和打字事件。
- **就算手机用的是 Linux 内核，你也跑不了常规 Linux 程序**：Android 用的是 Bionic 运行库，高版本系统还禁止 App 从自己的可写目录直接执行二进制文件。
- **手机端的操作风险高得多**：电脑上最多改坏个测试目录，手机上一次失控的点击可能会误发消息、误删数据甚至触发支付。

**PocketRun** 要做的，就是带你**不用 Root 手机**，亲手把这些系统关卡一关一关打通——不只是把功能拼出来，更要让你真正看懂 Android AI 助手背后的进程模型、通信协议、权限边界、产品化打磨与工程架构演进。

## 贯穿教程的示例任务

整套教程的前三部分围绕一个非常具体的场景展开，你可以一直带着这个画面来读后面的每一章：

> 读取工作目录里的 `items.csv`，整理其中的数据，在手机的一块**虚拟副屏**里填进目标 App，最后把处理结果保存到 `result.txt`。

<figure style={{margin: '1.25rem 0', maxWidth: 680}}>
  <TaskFlow className={`pr-task-diagram ${figureStyles.diagram}`} role="img" aria-labelledby="pr-task-title" aria-describedby="pr-task-desc" style={{display: 'block', width: '100%', height: 'auto'}} />
  <figcaption>前十三章的北极星任务：把“处理文件”与“操作 App”两条能力汇入同一个受控的 Agent 循环。</figcaption>
</figure>

拆开看，完成这样一件事其实需要三块拼图：

1. **一双手和一双眼睛**：能看见目标 App 的画面和控件，既支持不打扰主屏的后台虚拟副屏，也支持面向大众的免无线调试无障碍直控。
2. **一个本地工作台**：能存放文件、跑受控 Linux 命令脚本，并在历史章节里深入解剖交互式 PTY 伪终端的底层原理。
3. **一个有刹车的大脑**：能把目标和观测结果交给大模型，让它决定下一步调什么工具；但凡涉及高风险动作，必须停下来等用户在手机上点“同意”。

全书目前已完整覆盖 **第 1—21 章 + v2 架构重构**：

- **第 1—13 章**（历史源码快照 `chapter-1` 至 `chapter-13` 已公开发布）：用 React Native + Kotlin 桥接从零搭通无线 ADB、UID 2000 Binder 后端、虚拟屏、PRoot/Alpine、JNI PTY、`TaskHost` 审批、任务账本、真实模型循环、加密记忆与崩溃恢复闭环；
- **第 14—17 章**：把内核装进多会话流式对话产品壳，补齐 OpenAI/Anthropic 双协议、受控 PRoot Shell、文件编辑器与第三方 App 后台虚拟屏操控，并在真机上打磨交互与无线自愈；
- **第 18—21 章**：彻底剥离 React Native 迁入**纯原生 Kotlin + Jetpack Compose**（Android App 零 Node 依赖，Release APK 由 `27 MB` 降至 `7.9 MB`），补齐联网搜索/防 SSRF 抓取、定时任务与「今日动态」、多模态识图、语音输入朗读、主动记忆，以及免无线调试的**无障碍实时语音看屏控机**；
- **[v2 架构重构实录](architecture-v2.md)**：把快速演进的 21 章功能原型收口为可持续演进的工程架构——拆解四大巨石、落地手工 `AppContainer` + ViewModel UDF + 双控机统一抽象、切除 556 KB 死 PTY 原生库、加固 Release 签名与 Website 审计、建立 **Scheme A（90 suites / 443 tests + 架构边界守卫 + KVM/HVF 分层模拟器 CI）** 测试闭环。

完整能力进展与后续路线见 [Ditto 功能对照与后续路线](ditto-parity.md)。

## 全书路线图

整套教程分成四个递进阶段，每一章只啃透一个核心问题，并配以真实源码与可核对的验收记录：

<figure style={{margin: '1.25rem 0'}}>
  <div style={{overflowX: 'auto'}} tabIndex={0} role="region" aria-label="PocketRun 课程路线图">
    <CourseRoadmap className={`pr-roadmap-diagram ${figureStyles.diagram}`} role="img" aria-labelledby="pr-roadmap-title" aria-describedby="pr-roadmap-desc" style={{display: 'block', width: '100%', minWidth: 660, height: 'auto'}} />
  </div>
  <figcaption>先打通 Android 原生与特权通道，再搭起本机 Linux 工作台、工具宿主与大模型循环，最终演进为纯原生消费级产品与 v2 工程架构。</figcaption>
</figure>

### 第一部分：打通 Android 权限与屏幕控制

| 章节 | 核心问题 | 你会解锁的能力 |
| --- | --- | --- |
| [第 1 章：让 React 调用 Kotlin](chapter-1.md) | JS 怎么跨越语言边界调原生 API？ | 用 TurboModule + Codegen 写第一个原生模块，看清普通 App 的 UID 沙箱（历史桥接起点） |
| [第 2 章：让 App 自己连接无线 ADB](chapter-2.md) | 没 Root 的手机，App 怎么获得 shell 入口？ | 把无线调试客户端嵌进 App，直连本机 `127.0.0.1` 的 `adbd`，拿到 UID 2000 |
| [第 3 章：启动独立的 shell 后端与 Binder 通信](chapter-3.md) | 总不能每次点击都敲命令行吧？ | 用 `app_process` 拉起独立 Kotlin 后端，通过 ContentProvider 换回 Binder，断开 ADB 也能调 |
| [第 4 章：给 Agent 造一块看不见的虚拟屏](chapter-4.md) | 怎么在不抢用户主屏的情况下操作 App？ | 后端创建 720×1280 的 `VirtualDisplay`，把 Demo App 定向启动到指定 `displayId` |
| [第 5 章：看见界面，再精准操作它](chapter-5.md) | Agent 怎么“看懂”画面并把字填进去？ | 共享内存传输 JPEG 截图、UiAutomation 抓取控件树、计算坐标并定向注入点击与按键 |

### 第二部分：在 App 里跑起 Linux 与交互终端

| 章节 | 核心问题 | 你会解锁的能力 |
| --- | --- | --- |
| [第 6 章：私有工作目录与命令管道](chapter-6.md) | App 怎么安全地管文件和外部子进程？ | 原子写入私有 CSV、用 `ProcessBuilder` 串起 `cat \| wc`，避开管道死锁与输出失控 |
| [第 7 章：PRoot 与最小 Alpine 环境](chapter-7.md) | Android 用着 Linux 内核，为啥跑不了 Linux 程序？ | 理解 Bionic vs musl 与 W^X 限制，打包 ELF 到 `nativeLibraryDir`，用 PRoot 做无 Root 路径映射 |
| [第 8 章：通过 JNI 打造真正的交互式 PTY](chapter-8.md) | 管道和真正的终端到底差在哪？ | 在 C++ 中打开 `/dev/ptmx`、管理会话与前景进程组，实现实时输入、resize、Ctrl-C 与严格清理（完整实现保留于 `chapter-8` Tag） |

### 第三部分：从受控工具到 AI Agent 循环

| 章节 | 核心问题 | 你会解锁的能力 |
| --- | --- | --- |
| [第 9 章：确定性工具宿主与手机端审批](chapter-9.md) | 怎样确保工具调用绝不越界？ | 设计 `TaskHost`：严格 schema 校验、nonce 一次性审批、目标绑定、单调超时与可证明清理 |
| [第 10 章：把多步调用组织成一份任务账本](chapter-10.md) | 多步操作之间怎么共享状态与证据？ | 用 `SingleTaskContext` 管住任务编号、步骤账本、预算上限与串行状态流转 |
| [第 11 章：接上大模型，让 Agent 自己选下一步](chapter-11.md) | 手机上的 LLM 循环到底怎么写？ | 在 Kotlin 中接入官方 Anthropic Java SDK，实现流式取消、完整消息回放、白名单摘要与 Keystore 加密 |
| [第 12 章：用户可查看、纠正与删除的跨任务记忆](chapter-12.md) | 偏好怎么跨重启留下来，又不变成隐私黑盒？ | 版本号 CAS 校验、独立密钥域加密、发送前目的地确认、修改即取消旧循环 |
| [第 13 章：串联完整任务，并搞定中途崩溃与恢复](chapter-13.md) | 怎么证明任务真做完了，崩溃了怎么不重复干活？ | 跨通道完整闭环、原生三端完成门、预写运行日志 `TaskJournal` 与幂等现状核对 |

### 第四部分：走向纯原生产品助手与 v2 架构演进

| 章节 | 核心问题 | 你会解锁的能力 |
| --- | --- | --- |
| [第 14 章：把内核装进真正的对话助手产品](chapter-14.md) | 怎样从开发者调试面板变成普通人天天想用的 AI 助手？ | Gemini 风格多会话对话壳、SSE 实时流式输出、加密历史存储、内联手机审批卡片与通用工作区读写工具 |
| [第 15 章：双协议模型、受控 Shell 与文件编辑器](chapter-15.md) | 怎么兼容 OpenAI/DeepSeek、在聊天里跑 Linux 命令并直接改文件？ | OpenAI + Anthropic 双协议流式适配、手机审批 `linux.run_shell`、内置「文件」编辑器与零依赖 Markdown 渲染 |
| [第 16 章：让 AI 在后台虚拟屏操控任意第三方 App](chapter-16.md) | 怎么让 AI 真正打开、看懂并点击滑动手机上的其他 App？ | 扩展 UID 2000 虚拟屏通用 App 工具（含中文输入与平滑滑动）、对话内嵌实时预览窗、断网自动重试与免费模型预设 |
| [第 17 章：把 PocketRun 打磨成真正高级的移动端 AI Agent 产品](chapter-17.md) | 怎么去掉工程师表单味，并在真机上打磨出稳定丝滑的消费级 Agent 体验？ | Logo B2「双屏星轨」与自适应/单色图标、60fps 流式 Markdown、零闪烁双缓冲手机分身、200 步长任务与断点续跑、Android 13 无线调试自愈与一键重连 |
| [第 18 章：剥离 React Native 转向纯原生 Jetpack Compose](chapter-18.md) | 内核全在 Kotlin，如何彻底去掉 RN 壳并面向高可用演进？ | 纯 Kotlin + Jetpack Compose 重写 UI、`StateFlow` 零轮询直推、内存直出虚拟屏帧、R8 裁剪（APK `27 MB → 7.9 MB`）与零 Node 依赖工程化 |
| [第 19 章：移动端 Super Agent 与今日动态中心](chapter-19.md) | 怎样从问答升级为主动联网、定时干活并集中汇报的个人 Agent？ | 零依赖 `web.search` / 防 SSRF `web.fetch`、加密定时任务 + `AlarmManager` 自主唤醒、「今日动态」收件箱、虚拟屏 `DISPLAY_IME_POLICY_HIDE` 隔离与流式防抢滑回底 |
| [第 20 章：走向大众消费级体验与深度排雷](chapter-20.md) | 怎样从极客工具打磨成普通人每天顺手用的随身 AI 助手？ | 零权限相册/拍照/分享多模态识图、AI 主动记忆 `memory.remember`、原生一键语音与分片朗读、去极客化界面，以及四轮 Android 16 实测根治的 16 项真 Bug |
| [第 21 章：免无线调试的「实时语音看屏控机」](chapter-21.md) | 普通人不会配无线调试，怎样零门槛让 AI 边看屏边操作？ | 标准 `AccessibilityService` 免配对直控、零权限 `TYPE_ACCESSIBILITY_OVERLAY` 悬浮字幕与操作指针、自动避让浮窗截屏、悬浮窗内联审批与无线 ADB 分身双引擎融合 |
| [v2 架构重构实录：从功能原型到可维护工程](architecture-v2.md) | 21 章功能全部落地后，怎样把巨石代码重构成可测、可扩展的长期工程？ | 拆解 4 大巨石与 10 处 `900_001` 魔数、手工 `AppContainer` + ViewModel UDF、`DeviceControlRouter` 统一双控机、死库瘦身与安全护栏、Scheme A（90 suites / 443 tests + 架构守卫 + KVM/HVF CI） |

:::tip 阅读建议
- **只想先懂原理**：按第 1 章到第 13 章打牢系统底层，再顺读第 18—21 章与 [v2 架构重构实录](architecture-v2.md)。全书保留面向 React / TypeScript 开发者的类比视角，**不装环境也能完全读懂**。想先鸟瞰全局，建议先花 5 分钟看看[系统全景](architecture.md)。
- **想边读边动手跑**：第 0—13 章历史快照固定在对应 GitHub `chapter-N` Release；第 18 章及之后的纯原生主干只需要 JDK 17 与 Android SDK，不再需要安装 Node.js 来编译 App。
- **想了解本教程站怎么本地启动或部署**：请看[第 0 章：运行与发布教程站](chapter-0.md)，它不是学习 Android 主线的前置条件。
:::

## 动手实践的环境要求

自第 18 章起，**Android App 与教程站的工具链已彻底解耦**：

- **编译与测试纯原生 Android App（零 Node 依赖）**：
  - 完整 **JDK 17**（含 `javac`，不能只有 JRE）；
  - Android SDK（`compileSdk 37`、Build Tools `37.0.0`、Platform Tools、`NDK 27.1.12297006`、`CMake 3.22.1`，AGP `9.2.1` + Gradle `9.4.1`）；
  - **无真机也能跑全套本地测试（Scheme A）**：直接运行 `:adb:testDebugUnitTest :app:testDebugUnitTest` 即可执行 90 套 / 443 项纯 JVM + Robolectric + Headless Compose UI + 架构边界守卫测试；
  - **演示设备**：免配对无障碍看屏与无线 ADB 需 **Android 11+**；内置 PRoot/Alpine 需 **Android 14（API 34+）64 位 ARM64**；推荐使用 **Android 16（API 36）ARM64** 专用模拟器。
- **本地运行或构建本教程站（`website/`）**：需要 Git 与 Node **`>=24.14.0 <25.0.0`**（CI 通过 `.nvmrc` 固定 `24.18.0`）。

历史第 1—17 章的准备命令仍收在[第 1 章的准备折叠区](chapter-1.md)中，需要检出旧快照学习时再展开即可。

准备好了吗？我们先去[系统全景](architecture.md)看一眼当前纯原生 v2 架构的蓝图，或直接进入[v2 架构重构实录](architecture-v2.md) / [第 1 章](chapter-1.md)。
