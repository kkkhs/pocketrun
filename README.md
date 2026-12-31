# PocketRun：从零构建纯原生 Android AI 助手

面向 **React / TypeScript** 与移动端开发者的端到端实战教程与示例工程：在**无需 Root** 的 Android 手机上，用 **Kotlin + Jetpack Compose + C++/JNI + AIDL** 从零搭起一个能看屏控机（免配对无障碍直控 + UID 2000 后台分身双引擎）、能运行受控 Linux 工具、支持多模态识图/语音/联网/定时任务的消费级 AI Agent。

在线阅读：[https://kkkhs.github.io/pocketrun/](https://kkkhs.github.io/pocketrun/)

## 你会学到什么、做出什么

在电脑上写一个 AI Agent 很容易——调个大模型接口，再起个子进程跑几条命令就行了。但在 Android 手机上，普通 App 关在严格的沙箱里，既不能随便看别的 App 的屏幕，也无法直接像 Linux 桌面那样跑现成的命令行工具。

PocketRun 用渐进式实战章节，保留面向 React / TypeScript 开发者的友好类比视角，带你从底层系统机制一路演进到纯原生消费级产品与可维护的 v2 工程架构（已更新至**第 21 章 + v2 架构重构**）：

| 部分 | 章节 | 你会亲手搭通的核心机制 |
| --- | --- | --- |
| **一、打通 Android 权限与屏幕控制** | 第 1—5 章 | 原生桥接入门（历史第 1—17 章以 React Native 演示，第 18 章迁为纯原生 Compose）→ App 自连本机无线 ADB → 拉起 UID 2000 独立 `app_process` 并交换 Typed Binder → 创建隔离的 `VirtualDisplay` → 共享内存截图、UiAutomation 控件树与定向输入注入 |
| **二、在 App 里跑起 Linux 与终端** | 第 6—8 章 | 私有工作目录与 `ProcessBuilder` 管道 → 绕开 Android W^X 限制跑起 PRoot + 最小 Alpine（BusyBox/musl）→ 通过 JNI 与 `/dev/ptmx` 实现交互式 PTY 终端（历史完整实现保留于 `chapter-8` Tag） |
| **三、从受控工具到 AI Agent 完整闭环** | 第 9—13 章 | 确定性审批网关 `TaskHost` → 多步任务账本 `SingleTaskContext` → 真实模型循环 `AgentLoop` → 可管理的加密跨任务记忆 `MemoryStore` → 跨通道完整任务完成门与预写日志中断恢复 `TaskJournal` |
| **四、走向纯原生产品助手与 v2 工程化** | 第 14—21 章 + [v2 重构实录](website/docs/architecture-v2.md) | 多会话流式对话与 OpenAI/Anthropic 双协议 → 受控 PRoot Shell 与文件编辑器 → 第三方 App 后台虚拟屏操控 → 彻底剥离 RN 迁移纯原生 Jetpack Compose（Release APK `27 MB → 7.9 MB`）→ 联网搜索/防 SSRF 抓取、定时任务与「今日动态」→ 多模态识图、语音输入朗读与主动记忆 → 免无线调试无障碍「实时语音看屏控机」→ **v2 架构重构**（手工 `AppContainer` + ViewModel UDF + 双控机统一抽象 + Scheme A 三层测试闭环） |

第 0—21 章与 v2 架构重构全部对应仓库中的真实源码实现；已发布的第 0—13 章源码快照见 [GitHub Releases](https://github.com/kkkhs/pocketrun/releases)，完整产品演进与差距对照见 [Ditto 功能对照](website/docs/ditto-parity.md)。

## 目录结构

本仓库包含两个**各自独立管理依赖**的子项目（根目录没有 `package.json`）：

- [`website/`](website/)：Docusaurus 3.10.2 教程站（正文位于 [`website/docs/`](website/docs/)，仅教程站需要 Node 24）。
- [`app/`](app/README.md)：纯原生 Android Gradle 工程（Kotlin 2.2.0 + Jetpack Compose + C++/JNI + AIDL，AGP 9.2.1 + Gradle 9.4.1，**零 Node / React Native 依赖**），包含 [`:adb`](app/android/adb/) 与 [`:app`](app/android/app/) 两个模块。

## 本地验证与运行

### 1. 运行 Android 纯原生工程（Scheme A 本地全套测试与构建）

需要完整 **JDK 17**、**Android SDK 37**（Build Tools `37.0.0`、NDK `27.1.12297006`、CMake `3.22.1`）：

```bash
cd app/android
./gradlew :adb:testDebugUnitTest :app:testDebugUnitTest \
  :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest \
  -PpocketrunAbis=arm64-v8a --warning-mode all --max-workers=2 --no-daemon --console=plain
```

本地单测闭环涵盖纯 JVM 领域/ViewModel 测试、Robolectric 4.14.1 Android 框架测试、Headless Compose UI 测试、`BuildSecurityConfigTest` 与 `ArchitectureBoundaryTest` 架构边界守卫（共 **90 suites / 443 tests**，0 warnings）；真屏模拟器仪器测试由 [`.github/workflows/android-emulator.yml`](.github/workflows/android-emulator.yml) 在 API 36 KVM / Apple Silicon HVF 上分层承接。安装与 Release 签名说明见 [`app/README.md`](app/README.md)。

### 2. 本地运行教程站

仅教程站需要 Node（支持 `>=24.14.0 <25.0.0`，CI 通过 [`.nvmrc`](.nvmrc) 固定 `24.18.0`）与 npm：

```bash
git clone https://github.com/kkkhs/pocketrun.git
cd pocketrun
cd website
npm ci --registry=https://registry.npmjs.org
npm start -- --host 127.0.0.1 --port 3000 --no-open
```

访问 <http://127.0.0.1:3000/pocketrun/> 即可实时预览。完整构建与审计门禁：

```bash
npm run test:toolchain
npm run typecheck
DOCUSAURUS_NO_PERSISTENT_CACHE=1 npm run build
npm run audit:ci
```

## 项目维护与开发交接文档

如果你是参与后续开发的贡献者或协作者，可以先看以下工程记录（普通读者直接从[在线导读](https://kkkhs.github.io/pocketrun/)按顺序阅读即可）：

- [系统全景（architecture.md）](website/docs/architecture.md)：纯原生 v2 进程边界、双控机引擎与单向数据流总览。
- [v2 架构重构实录（architecture-v2.md）](website/docs/architecture-v2.md)：四大巨石拆解、`AppContainer` + UDF、死代码瘦身、Release 安全护栏与 Scheme A 测试闭环复盘。
- [项目总账（PROJECT_RECORD.md）](PROJECT_RECORD.md)：项目演进目标、关键决策时间线与阶段交付摘要。
- [开发与交接说明（DEVELOPMENT.md）](DEVELOPMENT.md)：v2 代码入口、工具链要求、Scheme A 验证门禁、安全红线与发布流程。
- [Ditto 功能对照（ditto-parity.md）](website/docs/ditto-parity.md)：完整产品能力目标、截至第 21 章 + v2 架构的进展与剩余差距。
- [实机验收与工程档案（verification-records.md）](website/docs/verification-records.md)：各章实机与 v2 架构验收记录、产物校验和与第三方开源许可汇总。
