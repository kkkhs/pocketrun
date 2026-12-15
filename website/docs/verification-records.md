---
sidebar_position: 3
sidebar_label: 实机验收与工程档案
title: 实机验收记录与工程档案
description: 集中归档第 0—15 章的实机与模型验收批次、产物 SHA-256、历史失败留痕、第三方源码来源与依赖审计策略。
---

为了保持教程正文清晰可读，我们将各章的**实机测试批次、APK 校验和、历史失败留痕、Instrumentation 命令、第三方开源许可与 npm 审计记录**统一集中归档在这里。

教程里的每一项能力都经过对应批次的源码与设备核验；同时这里严格区分**单元测试（Jest / JVM）**、**Android 设备集成测试**与**真实产品界面 / 模型运行**的证明范围，不跨批次拼凑结论，也不抹去历史失败记录。

## 网站与依赖审计记录

- **审计门禁（[`scripts/audit-ci.cjs`](https://github.com/kkkhs/pocketrun/blob/main/scripts/audit-ci.cjs)）**：阻断一切未豁免的 `high` / `critical` 安全公告，同时在非 JSON 或网络异常时失败退出。
- **唯一临时例外**：2026-11-18 npm 新增 `picomatch` 高危公告 [GHSA-fc5q-39xc-vjpf](https://github.com/advisories/GHSA-fc5q-39xc-vjpf)（截至 4.0.7 暂无修复版本，需攻击者控制的 repeated-extglob pattern 才可触发；PocketRun 仅在构建与测试中使用仓库固定 glob）。门禁仅对该精确 source / URL / range 放行至 **2026-12-18**，到期自动失效阻断。
- **其他已知条目**：`CVE-2026-93753` 已被官方 [CVE 记录](https://www.cve.org/CVERecord?id=CVE-2026-93753)标记为 `REJECTED`；App 侧来自 `minimatch`（[GHSA-g3hv-75wg-m249](https://github.com/advisories/GHSA-g3hv-75wg-m249)）的 moderate 传播条目按基线留痕。
- **发布原则**：所有章节 GitHub Release 仅公开完整源码归档、对应第三方源码与 `SHA256SUMS`，**不公开调试签名 APK**，也不提交任何配对码、API Key、连接信息或 OAuth 凭据。

## 第 1—5 章：Android 权限与虚拟屏通道

核心设备基线为任务专用的 **Android 16（API 36）ARM64** 模拟器（`pocketrun-ch1-api36`）。所有 ADB 命令均显式指定 `-s "$SERIAL"`，不触碰个人真机。

| 章节 | 源码快照与 PR | 已记录验证范围与结果 |
| --- | --- | --- |
| **第 1 章** | [chapter-1](https://github.com/kkkhs/pocketrun/releases/tag/chapter-1) · [#2](https://github.com/kkkhs/pocketrun/pull/2) / [#3](https://github.com/kkkhs/pocketrun/pull/3) / [#4](https://github.com/kkkhs/pocketrun/pull/4) | TS / ESLint / 3 项 UI 测试、ARM64 Debug APK 构建；API 36 模拟器真实点击核对 Android 版本、API、ABI、App UID 与 logcat 一致 |
| **第 2 章** | [chapter-2](https://github.com/kkkhs/pocketrun/releases/tag/chapter-2) · [#5](https://github.com/kkkhs/pocketrun/pull/5) | 2026-11-17：`AdbTransportTest` JVM 生命周期测试、`libpocketrun_adb.so` 16 KB 对齐、5 份第三方 notice 打包；`AdbPairingIntegrationTest` 真实无线配对 + TLS + 连续两次 `id -u == 2000`（`OK (1 test)`）；真实界面完成连接、复检与断开 |
| **第 3 章** | [chapter-3](https://github.com/kkkhs/pocketrun/releases/tag/chapter-3) · [#6](https://github.com/kkkhs/pocketrun/pull/6) | 2026-11-17：9 项 UI 测试、JVM 启动命令测试、Debug/Release/AndroidTest 构建；`AdbPairingIntegrationTest` 真实验证 UID 2000、拒绝 App UID 冒充 exchange、断 ADB 后 Binder ping、kill 后端触发 Binder death 与取消（`OK (2 tests)`）；真实界面完成全链路 |
| **第 4 章** | [chapter-4](https://github.com/kkkhs/pocketrun/releases/tag/chapter-4) · [#7](https://github.com/kkkhs/pocketrun/pull/7) | 2026-11-18：12 项 UI 测试与 JVM 测试；API 36 设备测试 `OK (2 tests)`，系统交叉核对 `DisplayManager` ID、`DisplayDemoActivity` task 归属、显式释放与 kill 后端后无残留显示/进程 |
| **第 5 章** | [chapter-5](https://github.com/kkkhs/pocketrun/releases/tag/chapter-5) · [#8](https://github.com/kkkhs/pocketrun/pull/8) / [#9](https://github.com/kkkhs/pocketrun/pull/9) | 2026-11-18：30 项 Jest、27 项 JVM；`Chapter5DittoIntegrationTest`（`OK (1 test)`）真实验证共享内存只读 JPEG 解码、UI 树定位输入 `PocketRun_Ditto_5` 并复查、旧 ID 拒绝、并发 `dumpUiTree` vs `releaseDisplay`、`ps -T` 线程清理与主屏无污染 |

<details>
<summary>常用设备构建与 Instrumentation 验证命令参考</summary>

```bash
# 在 app/ 运行前端检查与 Android 构建
npm run typecheck
npm run lint
npm test -- --runInBand
npm run audit:ci

cd android
./gradlew :adb:testDebugUnitTest :app:testDebugUnitTest \
  :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest \
  -PreactNativeArchitectures=arm64-v8a --max-workers=2 --no-daemon --console=plain
```

运行设备集成测试前，务必先核对设备身份与 ABI，且显式使用 `-s "$SERIAL"`：

```bash
SERIAL=emulator-5556
adb -s "$SERIAL" emu avd name
adb -s "$SERIAL" shell getprop ro.build.version.sdk
adb -s "$SERIAL" shell getprop ro.product.cpu.abilist
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# 示例：运行第 6 章工作目录生命周期测试
adb -s "$SERIAL" shell am instrument -w \
  -e class io.github.kkkhs.pocketrun.Chapter6WorkspaceIntegrationTest \
  io.github.kkkhs.pocketrun.test/androidx.test.runner.AndroidJUnitRunner
```

> 注意：`HostDeath` 系列测试（`Chapter6HostDeathTest` / `Chapter7HostDeathTest` / `Chapter8HostDeathTest`）与 `Chapter9ProductLinuxHoldTest` 依赖对应的宿主协调协议与排他设备窗口，不能直接无驱动整类执行。另见 [PR #16](https://github.com/kkkhs/pocketrun/pull/16) 对 instrumentation 观察器框架线程收尾的修复。

</details>

## 第 6—8 章：工作目录、PRoot 与交互式 PTY

| 章节 | 源码快照与 PR | 核心实机验收与产物记录 | 保留的历史失败 / 边界说明 |
| --- | --- | --- | --- |
| **第 6 章** | [chapter-6](https://github.com/kkkhs/pocketrun/releases/tag/chapter-6)（`90d9d4f`）· [#11](https://github.com/kkkhs/pocketrun/pull/11) / [#15](https://github.com/kkkhs/pocketrun/pull/15) | 2026-11-18—19 授权 API 36 ARM64 云真机：`Chapter6WorkspaceIntegrationTest` `OK (11 tests)`（含无效 UTF-8 截断至 65535 B、同进程 FD `105 → 105`、IO 线程归零）；App `SIGKILL` 恢复、发布前被杀恢复、宿主杀子进程恢复均通过；App APK SHA 前缀 `b3cad89d3347`，Test APK `ce4ed7cd3c6f` / `350106fb0f50` | 早期 Android `Files.createLink()` 返回 `AccessDeniedException` 的旧实现失败保留；界面正常流程与异常专项分别记录 |
| **第 7 章** | [chapter-7](https://github.com/kkkhs/pocketrun/releases/tag/chapter-7)（`2c49a78`）· [#12](https://github.com/kkkhs/pocketrun/pull/12) | 2026-11-20 & 2026-11-23 专用 API 36 ARM64 模拟器：`Chapter7LinuxDemoTest`（`OK (1 test)`）、`Chapter7LifecycleIntegrationTest`（`OK (12 tests)`）、6 个 App/tracer/guest 硬死亡 + 1 个安装发布前死亡恢复、独立章节包实际 UI 均通过；2026-11-23 独立包 Debug APK `a1824358b31fa257f7087427465fdb33552198be574c39a146a246585abad674`，Test APK `0e054a24e8c663c8da4c6cd77e458dc0ced795d6806c2d970610c448bc0ea7fa`；预置绑定点 `alpine-data.bin` 为 587 B、34 条目、SHA256 `8c4ac18ae5babcbd3f692e1c4bed6710eb965967da792fc6ad597def4a1eff06` | 2026-11-19 云真机早期批次中 10 项/3 失败、11 项/2 失败以及旧包 App 死亡后 rootfs 重用因不可读绑定占位失败的记录保留 |
| **第 8 章** | [chapter-8](https://github.com/kkkhs/pocketrun/releases/tag/chapter-8) · [#13](https://github.com/kkkhs/pocketrun/pull/13) | 2026-11-23 独立第 8 章包（Debug APK `bf34565809a4524c0adc41888750908fca9743d81fd86dd6cfc9bd8bb814a39b`，Test APK `ae018b6f9e5a7bbe78734dd224009a7279c04bdd347cd82b4c082db651ea50d3`）：`Chapter8PtyIntegrationTest`、`Chapter8LifecycleIntegrationTest`（`OK (6 tests)`）、2 项 App/tracer 硬死亡恢复、实际界面（`24 80` → Ctrl-C 中断 `sleep 30` → `32 100` → `exit 0`）以及 120 秒真实超时自有资源精准检查通过 | 早期批次 rootfs 库存原失败、一次产品超时 FD `150→151` 失败，以及独立包 120s 超时总 FD `143→147` 断言失败（差额全为 Android 图形 `anon_inode:sync_file` `19→23`）均如实保留；教程新增的 CSV 交互阅读练习与既有的尺寸/Ctrl-C 验收截图区分标明 |

## 第 9—11 章：工具宿主、任务账本与真实模型循环

| 章节 | 源码快照与 PR | 核心实机验收与产物记录 | 保留的历史失败 / 边界说明 |
| --- | --- | --- | --- |
| **第 9 章** | [chapter-9](https://github.com/kkkhs/pocketrun/releases/tag/chapter-9) · [#14](https://github.com/kkkhs/pocketrun/pull/14) | 2026-11-23 独立第 9 章包（Debug APK `911c97addec0e0bfaa5cadf00e7f8813df20d56b4934119efb6e95e931245b0e`，Test APK `e3bb6922c041cc8f1bfd9fdb78250b7e3d89ae9ad7efa990118bf67e344d3c3f`）：`Chapter9TaskHostIntegrationTest`（4 项）、`ProductAdbBootstrapIntegrationTest`（114.549s 真实按钮配对→虚拟屏）、`Chapter9ProductLinuxHoldTest`（内核 pidfd 暂停已启动 PRoot，验证真实执行中取消与原 5 秒超时）、虚拟屏批准输入 `PocketRun_TaskHost_9` 及 JS 桥参数拒绝矩阵全部通过 | 桥接拒绝矩阵使用临时诊断开发 bundle 运行，验收后已移除覆盖并恢复正常 APK；Debug 专用 pidfd 测试 JNI 不导出至 Release |
| **第 10 章** | [chapter-10](https://github.com/kkkhs/pocketrun/releases/tag/chapter-10)（`a2e3679`）· [#17](https://github.com/kkkhs/pocketrun/pull/17) / [#20](https://github.com/kkkhs/pocketrun/pull/20) | 2026-11-23 独立第 10 章包（Debug APK `a61950af5b3c7c2bb2dac1355a558d0b386739559520b746973aba03597f87b5`，Test APK `2fc3f213e2f2cbb02611282e0b7f906ea598f6197a0892c0bbc39375036c6a7a`）：82 项 JVM 零失败、1 项 `Chapter10ContextIntegrationTest` 通过；实际界面完成 `task-1` 设备信息 + 手机审批 CSV（3 行、202ms、清理确认）并完成核对 | 单任务上下文仅存活于当前 App 进程内存，不跨进程死亡持久化 |
| **第 11 章** | [chapter-11](https://github.com/kkkhs/pocketrun/releases/tag/chapter-11)（`8f95aa7`）· [#18](https://github.com/kkkhs/pocketrun/pull/18) / [#20](https://github.com/kkkhs/pocketrun/pull/20) | 2026-11-23 最终正常集成包（Debug APK `134329e82f2a2abda257b9fd7da78305baae8ab37a3137625e795f164377502b`，Test APK `924cd2b1e36c4bdd10b2c2124f937a361f3b3ecc5c4679cc159bd304b3`）：90 项 `taskhost` JVM 零失败、Keystore / SDK runtime / 网关回放 / context 等 5 项 Android 测试通过；经本机兼容网关调用 Seed 2.1 Turbo（`claude-doubao-seed-2-1-turbo`）真实跑通 3 回合、2 条真实工具、手机批准 CSV（3 行、143ms、5 阶段退出码 0、清理确认）、520 输出 token、3157 字节上下文；已验证编译后的 Release 类仅允许 HTTPS 并拒绝 loopback HTTP | 早期 2 次审批过期与 2 次第 3 回合 `MODEL_TRANSPORT_ERROR` 保留；本次实测使用本地兼容网关而非默认 Anthropic 官方服务 |

## 第 12—13 章：跨任务记忆、完整闭环与中断恢复

| 章节 | 源码快照与 PR | 核心实机验收与产物记录 | 保留的历史失败 / 边界说明 |
| --- | --- | --- | --- |
| **第 12 章** | [chapter-12](https://github.com/kkkhs/pocketrun/releases/tag/chapter-12)（`6f4ee43`；检查点 [`de9cf23`](https://github.com/kkkhs/pocketrun/commit/de9cf23b75676dae52ee78de2eac3ac522ae904d)）· [#27](https://github.com/kkkhs/pocketrun/pull/27) | 2026-11-25—26，同一冻结正常包（Debug APK `26b16f6e0d97d47b99afa466f1644b767884c1a803c5ec4dd8189705985db847`，Test APK `a1111bcefc964bcef430a95ddc4cffe02ac2f5644d99b070bb5e469cfde01793`）：100 项 `taskhost` JVM、90 项 UI、ARM64 三构建、11 项 Android 测试（6 项隔离记忆存储 + 凭据/SDK/网关/上下文）通过；经本机兼容网关调用 Seed 2.1 Turbo 真实完成 Report A → 改写 B 并重启 App 重新选择（两次均 121 编码字节）→ 确认空快照后删除并重启 → 旧入口无记忆任务；恶意“自动批准 CSV”测试笔记仍停在手机审批，删笔记立即触发 `cancelled / MEMORY_CHANGED` | 保留原失败：空 JSON 误计 0 字节（实为 `[]` 占 2 字节）的初版断言错误、2 次 UI 驱动错过批准过期、1 项 UI 读取超时、1 项无记忆任务首轮 `MODEL_TRANSPORT_ERROR`、以及未等待删除提交即停 App 导致重启仍保留 B 的批次 |
| **第 13 章** | [chapter-13](https://github.com/kkkhs/pocketrun/releases/tag/chapter-13)（`4310efa`；检查点 [`955f77a`](https://github.com/kkkhs/pocketrun/commit/955f77ac55a854766c1625392b04df680dd73467) / [`427c31c`](https://github.com/kkkhs/pocketrun/commit/427c31c4e1112fbfb99b79eb652ea3fd49040838) / [`5d7208e`](https://github.com/kkkhs/pocketrun/commit/5d7208e)）· [#28](https://github.com/kkkhs/pocketrun/pull/28) | 133 项选定 JVM、100 项 Jest、App check/audit 与 ARM64 三构建通过；7 项隔离 Android 检查（4 项加密 journal + 3 项真实 App UID 无覆盖发布/staging 阻断）在初版（Debug `70450378fb8e0ae5d66b303ddbab88d1f6809b28d76529440d81c207953d53d7`、Test `df270f8d01d13b3e404dd28ada166ca35dc123e42220d050b8ced3bdebd62625`、本地 Release `efc88f2a48990b1d3933ce12de2e8a2aefd7fc86241b2909ec2aee1176294f61`）与终版重建包（Debug `5d7e355fe44a1c01c46589f505012f762a85fcc7a7ab10a5dc1b8a2f8289a4bc`、Test `da0fe8956a606e218ffae73bbbd7ef89aa563024e7928890ff6ccba77d58cf5d`、本地 Release `ecc4b27902fde3edfef0d95c6ab842e69d59e51aa65453732c55aa2b7bdd9885`）均通过；专用 API 36 ARM64 模拟器 + 本机网关 Seed 2.1 Turbo 实测 6 步逐次审批完整闭环（`run_6a6f0e0b58ac4916acadaac13feeddc8`、`items=2;quantity=5`，输入 SHA `03a284b2a2b67203633c4574af106e9c9adbf6f314d8cac5547f90a834245d79`，输出 SHA `ca121741655dc1fab8d71525276a1302d27dd51357646d36487c11b90cc7c6d9`）；3 处中断（待审批、输入后未观察、经仅 AndroidTest 含有的 FileObserver/pidfd 助手命中发布窗口暂停并停 App）及新 run 核对（`run_774f2d8469d244e49c592a16fdecd466` 报告 `OUTPUT_ALREADY_PRESENT`、文件 inode/字节不变，且准确 Demo 现状仅用 3 步跳过重复输入）全部验证；源码 Release（564 文件，匿名下载 SHA `a24dcfb1a819525847f9d1dc2f59265b538db474d27d8b96a3c649cd56996b8b`）无 APK | 保留原失败：初版 JVM 夹具 wire 名/SDK 字段与常量编译错误；初版 UI 缺完成字段校验与解析失败残留审批按钮（已修）；实际预检曾遇 `DEMO_OBSERVATION_UNAVAILABLE`、第二 uiautomator 观察器驱动失败、`APPROVAL_EXPIRED`、测试助手初轮误判 `filesDir` 0771 权限、以及首次已有 Demo 任务两步后 `MODEL_TRANSPORT_ERROR` |

## 第 14—17 章：对话产品外壳、第三方 App 操控与移动端 Agent UI 重塑

| 章节 | 实现入口与检查范围 | 已记录结果 | 明确未测范围 / 边界说明 |
| --- | --- | --- | --- |
| **第 14 章** | `ChatScreen.tsx`、`SettingsScreen.tsx`、`App.tsx`、`ChatEngine.kt`、`ConversationStore.kt`、`ConversationCodec.kt`、`WorkspaceSession.kt`、通用工作区工具（`list_files / read_file / write_file`）与 SSE `TextDelta` 流式推送（[PR #31](https://github.com/kkkhs/pocketrun/pull/31) / [PR #33](https://github.com/kkkhs/pocketrun/pull/33)） | 2026-11-26：App TypeScript、ESLint（0 error / 0 warning）、14 套 104 项 Jest、146 项选定 Kotlin JVM、Ubuntu 完整 Android CI（5m50s）与 Pages CI 全部通过并合入 `main @ 869c0d5`；2026-11-27 随 `main @ 61c851d` 在专用 API 36 ARM64 模拟器（`pocketrun-ch1-api36` / `emulator-5556`）实机复验：经本机兼容网关（`http://127.0.0.1:8790`，`claude-doubao-seed-2-1-turbo`）真实跑通 `workspace.list_files`（2 文件）→ 手机批准 `workspace.read_file`（`items.csv`，31 B，UID 10150）→ 手机批准 `workspace.write_file`（`summary.md`，212 B，UID 10150）→ 流式输出总结（403 output tokens）与 2 段加密会话抽屉，留存 4 张实拍 PNG 与 74.6 秒无剪辑 MP4 录屏 | 实机截图与录屏取自包含第 15 章「文件」标签与 Markdown 渲染的 `main @ 61c851d` Debug 包，且使用本机兼容网关而非商业远端官方服务 |
| **第 15 章** | `OpenAiModelTransport.kt`、`ModelTransports`、`LinuxSession.runShell`、`linux.run_shell` 工具、`WorkspaceFilesScreen.tsx`、`MarkdownView.tsx`、协议切换与快捷预设（[PR #32](https://github.com/kkkhs/pocketrun/pull/32) / [PR #33](https://github.com/kkkhs/pocketrun/pull/33)） | 2026-11-27：App TypeScript、ESLint（0 error / 0 warning）、16 套 107 项 Jest、149 项本地 Kotlin JVM（含 `OpenAiModelTransportTest` 本地回环 SSE 双向工具回放）、GitHub Actions Ubuntu 完整 Android CI（5m42s）与 Pages CI 全部通过并合入 `main @ 61c851d`；同日实机（`pocketrun-ch1-api36`，Debug APK SHA256 `8d11378d4680b374be29ca7586f0e7203b0dd979bc31b50fee7589d412b22fde`，Release `3879233b32407ae9204378d805937dfa7d3a66fad173e7894a8eece0a3950afc`，Test `f8c749296f246a5981724b9e8a4b61facc5dd9b83177a63eb01a6d4cce245675`）真实跑通：「文件」页列出 `items.csv`/`result.txt`/`summary.md` 并打开编辑（`212 / 12288 字节`）→ 点击「在对话中处理此文件」自动预填跳回「对话」→ 新会话批准 `linux.run_shell`（`timeout_sec=10`，UID 10150）在真实 PRoot/Alpine 退出码 `0 (done)` 读出 `3.22.8` 与 `/workspace` 清单（365 output tokens）→ 「设置」页双协议切换与预设展示；留存 5 张实拍 PNG 与 74.6 秒 H.264 MP4 录屏（`3,309,392 B`） | 实机对话使用本机 Anthropic 兼容网关；OpenAI 兼容协议的流式 SSE 与工具回放目前经 `OpenAiModelTransportTest` 本地回环核验，尚未实测商业远端 OpenAI/DeepSeek HTTPS 服务；`MarkdownView` 尚未独立渲染 GFM 表格（已实机确认安全降级为可读行） |
| **第 16 章** | `IPrivilegedBackend.aidl`、`VirtualDisplaySession.kt`、`DisplayInput.kt`、`DisplayAutomation.kt`（含屏外裁剪容错与中文 `ACTION_SET_TEXT`）、`UiTreeSummaryFormatter.kt`、7 个 `app.*` 对话工具、`ChatEngine` 瞬时网络重试、`ChatScreen` 内嵌虚拟屏实时预览窗与 `KeyboardAvoidingView`、`SettingsScreen` 免费预设（[PR #34](https://github.com/kkkhs/pocketrun/pull/34)） | 2026-11-27：App TypeScript、ESLint（0 error / 0 warning）、16 套 108 项 Jest、152 项本地 Kotlin JVM、GitHub Actions Ubuntu 完整 Android CI（7m23s）与 Pages CI 全部通过并合入 `main @ ed9ad94`；同日于 `pocketrun-ch1-api36`（Android 16 / API 36 ARM64）实机跑通第三方 `com.android.settings` 打开、实时预览、观察 17 控件、点击返回、多次平滑滑动与中文 Markdown 汇总，留存 6 张实拍 PNG 与 33.6 秒无剪辑 MP4 | 保留原实机失败留痕：初版因 Android 16 `RecyclerView` 屏外节点倒置边界导致 `0 个控件`（已修），以及 11 步来回滚动触发原 `MAX_ROUNDS=12` 与软键盘遮挡（已修）；中文输入与断网重连经 JVM 验证，尚未在商业远端免费 HTTPS API 与多品牌真机实测 |
| **第 17 章** | 原创自适应矢量图标（初版「方案 A 口袋执行键」→ 真机定版「Logo B2 双屏星轨」+ Android 13 单色主题与状态栏图标）、60fps `StreamingMarkdown` 与无竖线 GFM 表格（`MarkdownView.tsx`）、三大 Bottom Sheet（`AgentSheets.tsx`：双缓冲零闪烁手机分身 / 产物阅读与编辑 / 一键无线 ADB 向导）、纯白去气泡全宽文档流与侧滑抽屉（`ChatScreen.tsx` / `App.tsx`）、长任务 200 步预算与 4 MB 加密快照（`ChatEngine.kt` / `ConversationCodec.kt` / `EncryptedSnapshotFile.kt`）、Android 13 NSD 3 槽队列与端口记忆自愈（`AdbDiscoveryCoordinator.kt` / `AdbModule.kt` / `PrivilegedBackendMain.kt`）、OriginOS 无线调试直达与分屏自动退出（`TaskHostModule.kt`） | **批次 A（2026-11-27，Android 16 模拟器）**：`pocketrun-ch1-api36` 实测 16 套 108 项 Jest、152 项 JVM、Debug APK `8fd70a69...` 与 168.3 秒无剪辑录屏。<br/>**批次 B（2026-12-03，vivo V2183A / Android 13 API 33 ARM64 物理真机）**：TypeScript、ESLint（0 warning）、18 套 **121 项 Jest**、Android 侧 ADB / ChatEngine / Codec / Display / Memory JVM 单元测试全部通过；干净无 Key ARM64 Release APK SHA256 `72b10d0fd644a634aad9f6a1e484f4b078b30ac0a03dc30a2b89389fef202825`（`BuildConfig` 默认 Key 字段全空，`git grep` 零密钥）；真机连接真实商业远端 OpenAI 兼容端点（阿里云百炼 `通义 Qwen 3.8`）实测跑通：① Logo B2 冰白欢迎页与 Android 13 弹窗图标；② OriginOS 开发者选项自动滚到「无线调试」；③ 无线 TLS 建连并启动 `PocketRun-Demo` 虚拟屏（720×1280 @ 320dpi，UID 2000）；④ 双缓冲+SHA-256 去重静置零闪烁；⑤ 虚拟屏在线发纯文本对话不误弹虚拟屏卡；⑥ 覆盖安装冷启动后凭记忆端口一键点击「已配对过？直接开启分身」秒连虚拟屏 | 保留完整真机排障留痕：① 初版欢迎页圆弧边缘、Bottom Sheet 未避让三键导航栏、向导输入框吞点击（2026-11-27 修）；② 扩容对话存储至 4 MB 后真机撞上 `EncryptedSnapshotFile` 旧 64 KB 上限报错 `ENCRYPTED_SNAPSHOT_BUDGET`（2026-12-03 升至 4 MB 分块读取修复）；③ 提升长任务预算至 200 步时触发 `SingleTaskContext.ContextBudget` 静态上限校验异常（同步放宽校验上限并保持教学默认参数不变）；④ `PrivilegedBackendMain` 退出调 `Looper.getMainLooper().quitSafely()` 抛 `IllegalStateException`（改为 `backend.close(); exitProcess(0)`）；⑤ Android 13 `mdnsd` `DAEMON_CLEANUP` 清空 `_adb-tls-connect._tcp` 导致“配对成功但连不上”（以 3 槽队列 + 配对后恢复卡 + 记忆端口透出三层根治）。macOS 宿主下 52 项依赖 Linux `/proc` 与 gitignored `alpine-data.bin` 的 JVM 用例仍按约定在 Ubuntu Android CI 中运行 |
| **第 18 章** | 纯原生 Android 迁移（彻底移除 React Native / Hermes / Fresco 与 `app/` 下全部 JS/Node 源码）：`AdbController.kt`、`PocketRunController.kt`、`ChatEngine` 零依赖 `onStateChange → StateFlow` 推送、`PrivilegedBackendController.captureLiveBitmap` 零落盘内存直出帧、`ui/*` 全套 Jetpack Compose + Material 3 旗舰三段顶栏与双行输入卡、`QuickPromptActivity` 悬浮快捷窗（含系统分享直达）、`PocketRunTileService` 控制中心磁贴、`PocketRunWidgetProvider` 4×1 桌面小组件、`AgentForegroundService` 通知栏实时进度条与直接审批/停止按钮、R8 裁剪（`proguard-rules.pro`） | **2026-12-03 vivo V2183A（Android 13 API 33 ARM64）实机全链路验收**：`:adb:testDebugUnitTest` 与 `:app:testDebugUnitTest`（含 `MarkdownContentTest`、`PtyModulePolicyTest`、`ChatEngineTest`、`AdbDiscoveryCoordinatorTest` 等）全部通过；干净无 Key ARM64 Release APK 体积由 `27 MB` 直降至 **`7.9 MB`（-70.7%）**，SHA256 `a1282de465a14c309206a1966d4a78f091be72bd6ff195c6c4936a38baa83b8e`（`BuildConfig` 默认 Key 全空，`git grep` 零密钥）；真机冷启动 **`206 ms`**、静置 `TOTAL PSS` 由 RN 版 `93.8 MB` 降至 **`72.3 MB`（-22.9%）**；实机跑通居中三段顶栏、`+` 工具与上下文 2×2 面板、系统分享唤起悬浮快捷窗（`QuickPromptActivity`）、控制中心 `QS_TILE` 与桌面小组件注册、记忆端口一键重连 + 零落盘 RAM 手机分身预览、以及真实百炼 `通义 Qwen 3.8` 多步文件读写与 GFM 表格渲染（零崩溃）；Docusaurus 网站生产构建通过 | 保留迁移排障留痕：① 首轮 Compose 真机验证发现 360dp 顶栏因双重 `Modifier.weight(1f)` 挤占导致模型胶囊显示省略号（已改为居中三段式布局根治）；② 首次启用 R8 遇到 3 条 `opentelemetry`/`victools` 桌面 Java 缺失类告警（已在 `proguard-rules.pro` 补齐 `-dontwarn`）；③ 实机跑待办任务时发现模型在沙箱无法获知实时日期（建议下一轮将本机日期时间注入观测提示）。macOS 宿主下依赖 Linux `/proc` 与 `alpine-data.bin` 的 52 项 JVM 用例仍交由 Ubuntu 纯 Gradle CI 运行 |
| **第 19 章** | 移动端 Super Agent 能力与真机体验打磨：`WebSearchClient.kt`（`web.search` Bing RSS + 防 SSRF `web.fetch`）、`ScheduledTaskStore.kt` + `ScheduledTaskScheduler.kt`（加密定时任务 + `AlarmManager` 滚动唤醒 + 开机/时区恢复广播 + `schedule.list / create / delete` 工具）、`AgentInboxStore.kt` + `TasksScreen.kt`（「今日动态 \| 定时助手」双标签收件箱）、`VirtualDisplaySession.suppressVirtualDisplayIme`（UID 2000 调 `IWindowManager.setDisplayImePolicy(displayId, 2)` 彻底阻断分身打字顶起主屏键盘）、`ChatScreen.kt` 流式防抢滑 `NestedScrollConnection` + 一键「↓ 回到底部」浮钮 + 发送/滑动收键盘、`AdbController.exitSplitScreenToFullscreen()` 与 1dp 雕刻轮廓边框 | **2026-12-03 vivo V2183A（Android 13 API 33 ARM64）实机全链路验收**：新增 `WebSearchClientTest`、`ScheduledTaskStoreTest`、`AgentInboxStoreTest` 及全套核心 JVM 单测全部通过；干净无 Key ARM64 Release APK 体积 **`8.0 MB`**，SHA256 `bba0f1c04afbc4e3c965869608ef58b218753fe48de6ba0e978e076209eb4708`（`BuildConfig` 默认 Key 全空，`git grep` 零密钥）；真机实测通过：① 分屏开启无线调试连上后自动退出分屏回全屏（`mWindowingMode=fullscreen`）；② 首页卡片触发真实 `通义 Qwen 3.8` 7 步联网简报（`web.search` + 2 次 `web.fetch` 读取 IT 之家/快科技正文 + 实时本地日期 12 月 3 日）；③ 上滑阅读旧内容零抢滑并浮现「↓」一键回到底部按钮；④ 联网调研自动沉淀进「今日动态」收件箱（`联网调研 · 6 次检索`、`阅读完整内容`、`✓ 标为已处理`）；⑤ 一键添加「每日 AI 与科技早报」后，`dumpsys alarm` 核验系统真实挂载 `RTC_WAKEUP` 闹钟（`2026-12-04 08:30:00.000`）；Docusaurus 网站生产构建通过 | 保留真机实测排障留痕：① 真机曾切到 `qwen3.8-max` 触发接口失败，切回 `qwen3.8-flash` 后 7 步联网链路全通；② 360dp 屏宽同时显示「手机分身」「动态」「全自动」3 枚胶囊时第 3 枚右侧边缘仍轻微贴边（预留后续改为自适应紧凑胶囊）；③ 后台隔夜自然到点唤醒由 `AlarmManager` 挂载实测 + 前台「立即运行」同路径覆盖，隔夜 Doze 实测留待后续长跑观察 |
| **第 20 章** | 大众消费化 1.0—2.0 与深度排雷：`ImageAttachmentStore.kt`（单次流落盘 + EXIF 纠偏 + ≤1280px / ≤180 KiB JPEG 压缩 + `FileProvider` 拍照）、`OpenAiModelTransport.kt` 多模态 `image_url` 编码与结构化错误分类（`:QUOTA` / `:NO_VISION` / `:CONTEXT_LIMIT`）、`QuickPromptActivity.kt` 系统分享 `image/*` 直达、`ToolContract.kt` / `ModelToolSurface.kt` 主动记忆工具 `memory.remember`、默认 `AUTO_SAFE` 策略与默认开启偏好记忆、`VoiceInputHelper.kt`（原生 `SpeechRecognizer` + `RecognizerIntent` 兜底）与 `VoiceReadAloudHelper.kt`（原生 `TextToSpeech` Markdown 清洗分片朗读）、`OnboardingScreen.kt` / `SettingsScreen.kt`（一键「测试连接」、多模态预设与「开发者模式」开关）、`WorkspaceFilesScreen.kt` + `PocketRunController.sanitizeWorkspaceFileName`（零权限 `OpenDocument` 中文文档导入 + 新建笔记 + 分享 + 底部浮层 Toast）与全量删除二次确认、`MarkdownContent.kt` 可点击 URL 链接与删除线、`ChatScreen.kt` 消费级时段欢迎页 / 单行卡片 / 抽屉关键词搜索 / 消息操作栏 / 剪贴板智能建议 / 无抖动浮层 Toast / 会话级运行时隔离、`PocketRunTheme.kt` 暗色系统导航栏无缝同步、`TasksScreen.kt` 定时任务编辑 / 收藏动态标签区分 / 底部零抖动 Toast 与待处理 KPI 对齐 | **2026-12-14—15 专用 `pocketrun-ch1-api36`（Android 16 / API 36 ARM64）四轮深度实测与修复闭环（消费化 1.0 三轮 + 消费化 2.0 模拟器全量实测）**：`:adb:testDebugUnitTest` 与 `:app:testDebugUnitTest` 11 组核心单测全绿（含 `VoiceSpeechFormatterTest`、`WorkspaceFileNameSanitizerTest`、`OpenAiModelTransportTest` 多模态与 `403 insufficient_quota` 分类、`memory.remember` 契约、`ConversationCodec` `imagePath`、Markdown 摘要清洗与可点链接测试）；最终干净零凭据 ARM64 Release APK 体积 **`8.06 MB`**（`8,456,869 B`），SHA256 `5495ca0297a7173b3dd78130496fd5974bdf04d1608b0708f744d35d59f6c7f6`（`BuildConfig` 默认凭据全空，零密钥泄露）；模拟器实测冷启动 **`104～201 ms`**、零崩溃，全链路通过：① 浅/深色首次引导 3 单行卡片与无白条暗色导航栏；② 真实百炼 `qwen3.8-omni-flash` 一键「测试连接」成功（`2261ms`）+ 13 秒端到端小票识图表格；③ 主动记忆跨会话生效；④ 「开发者模式」开关隐藏/显示原生内核诊断与原始模型 slug；⑤ 对话/模型/文件/定时任务四处删除二次确认弹窗与确认删除闭环（`TasksScreen` 浮层 Toast 前后按钮坐标 `0 px` 偏移）；⑥ 零权限 `OpenDocument` 导入中文文档 `读书笔记.txt`（`92 B`）+ 新建笔记 + 分享按钮；⑦ 一键 08:30 早报 + `dumpsys alarm` `RTC_WAKEUP` 闹钟挂载与「今日动态」4 控件单行排版；Docusaurus 生产构建通过 | 完整保留四轮实测挖出并修复的 16 项真 Bug/体验留痕：1.0 批次 9 项（选图 `inJustDecodeBounds` Elvis 必败、`MemorySheet` 短 ID 校验、暗色 3 键导航栏白底、Toast 顶动布局、欢迎卡单字孤行、竖图小票裁切、`403+insufficient_quota` 误报及重试丢图、摘要残留 `· - ` 与 KPI 不一致、跨会话审批块串台）；2.0 批次 7 项（引导第 3 卡末字孤行、引导第 2 步纯白测试按钮低对比度、空密钥提示文案偏差、我的文件空态未居中、手动「存动态」误标「定时简报」、`TasksScreen`/`WorkspaceFilesScreen` 内联 Toast 引起 ~115px 列表跳动导致误触、中文文件名被正则洗成下划线）。AOSP 模拟器无内置中文 TTS 语音包，已实测优雅浮层提示与零崩溃，真机外放音色留待真机重连后体验 |

## 第三方源码来源与开源许可

PocketRun 严格保留所有嵌入第三方组件的固定上游来源、修改记录与对应源码（随章节源码 Release 一并分发）：

| 组件 | 固定上游来源与校验 | 许可与仓库内位置 |
| --- | --- | --- |
| **无线 ADB 客户端子集** | [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) 提交 `b844bc491f1790c72328e1a8e5b2349f8978f0ea`（含 BoringSSL / Conscrypt / Bouncy Castle / LLVM 声明） | Apache-2.0 等；见 `app/android/adb/UPSTREAM.md`、`LICENSE` 与 `src/main/assets/third-party/` |
| **PRoot & loader** | [termux/proot v5.1.107.102](https://github.com/termux/proot/tree/v5.1.107.102)（原 ZIP SHA256 `30d12a6e2cc4147123756ff58edea262d3083bbc238c12d0ab9b39e3d1c40852`）+ `talloc` | PRoot（GPLv2+）与 `talloc`（LGPLv3+）组合按 **GPLv3** 分发；对应修改与构建脚本见 `app/third_party/linux/matching_sources/` |
| **最小 Alpine BusyBox / musl** | [Alpine 3.22.8 aarch64 minirootfs](https://dl-cdn.alpinelinux.org/alpine/v3.22/releases/aarch64/alpine-minirootfs-3.22.8-aarch64.tar.gz)（SHA256 `36091efacd083c1cf5a8c837272530bff4fc72db1fbfdef559f52de0d890bca4`）派生 | BusyBox 为 **GPLv2-only**（含 `utmps`/`skalibs` ISC 版权），musl 为 **MIT**；APK 打包 17 份许可证/版权文本，详见 `app/third_party/linux/notice/` 与 `licenses/` |
| **Anthropic Java SDK** | `com.anthropic:anthropic-java:3.11.0`（锁定于 `app/android/app/gradle.lockfile`） | 许可与声明汇总见 `app/THIRD_PARTY_NOTICES.md` |

完整的项目要求、决策时间线和跨会话交接基线，请参阅仓库根目录的 [`PROJECT_RECORD.md`](https://github.com/kkkhs/pocketrun/blob/main/PROJECT_RECORD.md) 与 [`DEVELOPMENT.md`](https://github.com/kkkhs/pocketrun/blob/main/DEVELOPMENT.md)。
