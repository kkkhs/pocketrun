---
sidebar_position: 4
sidebar_label: 第 17 章 · 移动端 Agent UI/UX 重构与品牌升级
title: 第 17 章：把 PocketRun 打磨成真正高级的移动端 AI Agent 产品
description: 用「去气泡全宽文档流 + 去线框柔雾分层 + 方案 A 口袋执行键原创 Logo + 三大 Agent 专属 Bottom Sheet + 仅首屏淡冰蓝空气底雾」彻底重塑 PocketRun 的视觉与单手交互体验。
---

import useBaseUrl from '@docusaurus/useBaseUrl';
import welcomeImg from './assets/chapter-17-welcome.png';
import timelineImg from './assets/chapter-17-timeline-confirm.png';
import editorialImg from './assets/chapter-17-editorial-flow.png';
import artifactImg from './assets/chapter-17-artifact-table-sheet.png';
import wizardImg from './assets/chapter-17-wireless-wizard.png';
import drawerImg from './assets/chapter-17-drawer.png';
import settingsImg from './assets/chapter-17-settings.png';
import vivoVdReadyImg from './assets/chapter-17-vivo-vd-ready.png';
import vivoVdSheetImg from './assets/chapter-17-vivo-vd-sheet.png';
import vivoChatCleanImg from './assets/chapter-17-vivo-chat-clean.png';
import vivoOneTapImg from './assets/chapter-17-vivo-onetap-reconnect.png';

走完第 16 章，PocketRun 已经是一个能聊、能改文件、能跑 PRoot Linux、还能在后台虚拟屏操控第三方 App 的硬核本机 AI 助手。但回头审视第 16 章的实机截图，马上会发现它在**产品设计质感**上有几个刺眼的“工程师原型病”：

1. **顶部三层“套娃栏”吃掉了近一半屏幕**：导航栏 + 会话标题栏 + 虚拟屏预览框三层叠在一起，留给对话阅读的窗口被挤成窄窄一条。
2. **线框与厚重色块太吵**：AI 回复套着带边框的大白卡，表格画满横竖网格，确认卡同时堆着粗蓝条、暖黄徽章、大块高饱和亮蓝按钮与纯黑停止键——整个应用透着一股“表单后台味”。
3. **缺少独立品牌识别**：欢迎页和桌面图标还停留在通用四角星或默认机器人图标，没有体现 **PocketRun（口袋里的本机执行引擎）** 的品牌基因。
4. **连接虚拟屏链路太深**：普通用户想打开虚拟屏，还得切去「实验室」翻过 13 个面板手动操作。

这一章，我们结合 **Google Gemini 手机版的空气感淡冰蓝配色** 与 **ChatGPT / Linear 手机版的无气泡全宽文档流 + 单手底部优先交互**，对整个 App 做了一次从品牌标志到每个弹窗的彻底重塑。

## 1. 确立四大视觉铁律与「方案 A · 口袋执行键」品牌标识

在动一行代码之前，我们先确立了全应用统一遵守的四条设计铁律：

- **原创品牌标识「口袋执行键」**：彻底抛弃泛滥的四角星，设计了圆润口袋轮廓内嵌白色前倾 `▶` Run 执行标的专属图形——同时落地为 Android 自适应矢量桌面图标（[`ic_launcher_foreground.xml`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/res/drawable/ic_launcher_foreground.xml) + `mipmap-anydpi-v26`）和零依赖 React Native 品牌组件（[`PocketRunBrand.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/PocketRunBrand.tsx)）。
- **画布职责彻底分明（不让蓝雾干扰阅读）**：**Gemini 风格的淡冰蓝空气渐变底雾只保留在「首屏欢迎空态」**营造静谧呼吸感；一旦进入对话、执行审批、表格/代码阅读与设置页，立刻回归纯粹无干扰的**纯白画布 `#FFFFFF`**（深色模式为深石墨灰 `#121316`，绝不用刺眼纯黑）。
- **去线框化（Borderless Tonal Layering）**：取消几乎所有可见灰框；层次只靠纯白微弥散阴影浮卡与极淡冷雾灰（`#F3F5F9`）拉开；**GFM 表格彻底去掉外框和竖线**，只留水平发丝线。
- **降饱和柔雾冰蓝药丸**：全局主操作按钮（`允许执行`、`加密保存`、发送键 `↑`、选中预设）统一为低视觉重量的柔雾冰蓝药丸（`#E4EFFD` 底 + `#1967D2` 字），告别大块高饱和砖块。

## 2. 信息架构瘦身：单层 48dp 悬浮顶栏 + 侧滑抽屉 + 悬浮药丸输入框

重构后的 [`App.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/App.tsx) 与 [`ChatScreen.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/ChatScreen.tsx) 彻底干掉了三层套娃栏：

- **主界面只保留唯一一行悬浮顶栏**：左 `=` 圆形按钮（拉出侧滑抽屉，聚合历史加密会话、后台任务状态、工作区文件与设置入口；开发者实验室优雅降级收进抽屉底部与设置页）、中 `Seed 2.1 ▾` 模型胶囊与 `● 虚拟屏` 状态胶囊、右 `✎` 新建对话按钮。
- **底部悬浮药丸输入栏**：上方 1 行极轻快捷芯片（`记忆` / `工作区 (N)`），下方悬浮白药丸（`+` 文件快捷入口 + 自适应多行输入 + 圆形发送 `↑` / 停止 `■`），并监听 `AppState` 在后台切回前台时静默拉取最新状态，避免切后台后卡在转圈。

<div style={{display: 'flex', gap: '1.5rem', flexWrap: 'wrap', margin: '1.25rem 0', alignItems: 'flex-start'}}>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={welcomeImg} alt="PocketRun 第 17 章全新欢迎空态，展示方案 A 口袋执行键 Logo、单层悬浮顶栏、3 条高频胶囊与底部丝滑淡冰蓝空气渐变" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>全新欢迎首屏：「方案 A · 口袋执行键」徽标 + 单层悬浮顶栏，仅在空态底部保留丝滑淡冰蓝空气渐变。</figcaption>
  </figure>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={drawerImg} alt="左侧滑出抽屉，顶部展示 PocketRun 标志与冰蓝新建对话按钮，下方收拢加密历史对话与文件、设置、开发者实验室入口" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>侧滑抽屉收纳历史加密会话、工作区文件、设置与开发者实验室，把 85% 以上的屏幕彻底还给对话。</figcaption>
  </figure>
</div>

## 3. Agent 专属组件：无框时间线、浮卡确认、无竖线表格与 Bottom Sheet

区别于普通问答 App，移动端 Agent 最核心的体验是**过程透明但不刷屏、风险动作高辨识但不压迫、长产物与虚拟屏单独承接**：

1. **无框执行时间线 + 纯白浮卡确认**：执行中不再套白盒子，而是用一颗低频呼吸蓝点（`PulseDot`）+ 实时秒表 + 左侧极细时间线直接“融在纯白画布里”；遇到敏感工具调用时弹出一张无边框、仅靠轻柔阴影浮起的纯白确认卡，并用 `Vibration` 触觉反馈区分审批弹出、点击与任务完成。
2. **去气泡全宽文档流 + 原生剪贴板复制**：AI 回复取消外层卡片框直接铺满全宽（`15.5px / 26px` 行高）；新增原生 `TaskHostModule.copyToClipboard()`，为每个代码块与每条完整回复提供一键 `复制 / 已复制 ✓`。
3. **三大 Bottom Sheet（[`AgentSheets.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/AgentSheets.tsx)）**：
   - **`ArtifactSheet`（文件产物 Sheet）**：AI 读写工作区文件后，回复下方自动浮出轻盈的产物预览卡（`summary.md · 私有工作区 · 查看 ›`），点击拉起 86% 高度 Bottom Sheet，支持在**无竖线 GFM 表格阅读视图**与**源码原子编辑**间一键切换；
   - **`VirtualDisplaySheet`（虚拟屏大屏 Sheet）**：点顶栏 `● 虚拟屏 #N` 或迷你缩略条即可拉起 86% 大屏竖向预览，告别旧版左右大片灰边；
   - **`WirelessSetupSheet`（一键无线 ADB 向导）**：内置原生 `openWirelessDebuggingSettings()` 直达系统无线调试设置，填好端口后点击 **「一键连接并启动虚拟屏」** 自动串联连接 ADB → 启动 UID 2000 后端 → 创建虚拟屏。

<div style={{display: 'flex', gap: '1.5rem', flexWrap: 'wrap', margin: '1.25rem 0', alignItems: 'flex-start'}}>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={timelineImg} alt="纯白画布上的无框执行时间线与无边框纯白浮卡确认，底部为柔雾灰拒绝按钮与冰蓝允许执行药丸" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>纯白画布执行态：无框时间线（含实时秒表）+ 纯白浮卡确认 + 柔雾冰蓝「允许执行」药丸。</figcaption>
  </figure>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={editorialImg} alt="完成态全宽无气泡文档流，上方折叠为已完成 4 步操作，下方呈现 summary.md 与 items.csv 浮动产物预览卡" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>完成态文档流：步骤自动折叠为单行提示，AI 回复全宽排版，并自动生成 <code>summary.md</code> 产物预览卡。</figcaption>
  </figure>
</div>

<div style={{display: 'flex', gap: '1.5rem', flexWrap: 'wrap', margin: '1.25rem 0', alignItems: 'flex-start'}}>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={artifactImg} alt="点开 summary.md 弹出的 Bottom Sheet 阅读视图，展示无竖线水平发丝线 GFM 表格与底部复制全文按钮" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>产物 Bottom Sheet 阅读视图：全新 <code>MarkdownView</code> 渲染出无竖线水平发丝线 GFM 表格，并可随时切到源码编辑。</figcaption>
  </figure>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={wizardImg} alt="点击顶栏虚拟屏胶囊弹出的连接后台虚拟屏向导 Bottom Sheet，提供直达系统无线调试与一键连接并启动虚拟屏按钮" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>一键虚拟屏连接向导 Sheet：点击顶栏「虚拟屏」随时拉起，不再需要翻进 13 面板实验室。</figcaption>
  </figure>
</div>

## 4. 全应用统一：轻盈无框分组版「设置与模型」与「工作区」

[`SettingsScreen.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/SettingsScreen.tsx) 与 [`WorkspaceFilesScreen.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/WorkspaceFilesScreen.tsx) 同步切入同一套视觉体系：柔和冷雾底 `#F7F9FC` 托起纯白无框圆角分组浮卡、无边框冷灰输入条、冰蓝主操作药丸与 iOS 18 风格水平发丝线能力列表。

<figure style={{margin: '1.25rem 0', maxWidth: 340}}>
  <img src={settingsImg} alt="轻盈无框分组版设置与模型页，包含分段协议开关、横向免费模型预设胶囊、无框输入框与分组本机能力列表" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
  <figcaption>Android 16 实拍「设置与模型」页：全应用视觉语言彻底统一，告别旧版生硬表单框。</figcaption>
</figure>

## 实机完整操作录屏

下面这段 Android 16 ARM64 实机无剪辑录屏完整展示了第 17 章的新 UI 全流程（欢迎页 → 一键向导 → 纯白画布多步审批与时间线 → 完成态产物卡与无竖线表格阅读 Sheet → 侧滑抽屉 → 设置与模型页）：

<figure style={{margin: '1.5rem 0', maxWidth: 380}}>
  <video
    controls
    playsInline
    preload="metadata"
    poster={welcomeImg}
    style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)', background: '#000'}}
  >
    <source src={useBaseUrl('/media/chapter-17-demo.mp4')} type="video/mp4" />
  </video>
  <figcaption>Android 16 ARM64 实机录屏（168.3 秒，<code>Debug APK 8fd70a69...</code> + 本机兼容网关 <code>claude-doubao-seed-2-1-turbo</code>）。</figcaption>
</figure>

## 5. 真机深度打磨（Android 13 / OriginOS 实测：品牌 B2、零闪烁、长任务与无线自愈）

模拟器跑通只是起点，把包真正装上 **vivo V2183A（Android 13 / OriginOS，1080×2400 @ 360dp）** 当日常手机连续使用后，立刻暴露出 6 类只有真机才会撞上的体验细节，我们逐一从根因修透：

1. **品牌图标升级为 Logo B2「双屏星轨」**：
   - 将初版方案 A 进一步升级为更具「手机分身 + AI」辨识度的双屏叠卡 + 四角星芒造型；浅色采用珠光冰白渐变底（`#FFFFFF → #E2EEFF`），深色模式自动切换蓝宝石灰底，告别突兀黑底；同时补齐 Android 13+ 主题单色图标（[`ic_launcher_monochrome.xml`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/res/drawable/ic_launcher_monochrome.xml)）与 24dp 状态栏单色通知图标（[`ic_stat_pocketrun.xml`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/res/drawable/ic_stat_pocketrun.xml)）。
2. **五项高频交互体感修缮**：
   - **纯文本对话不误弹虚拟屏预览**：[`ChatEngine.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ChatEngine.kt) 每轮发送重置 `latestPreviewUri`，[`ChatScreen.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/ChatScreen.tsx) 仅在当前回合真正触发 `app.*` 工具时才展示内嵌迷你实时屏。
   - **无线连上自动退出分屏**：新增原生 `TaskHostModule.exitSplitScreenIfNeeded()`，在多窗口分屏配对并创建虚拟屏成功后自动拉回全屏，不用手动拖分屏条。
   - **OriginOS 系统设置直达「无线调试」项**：`openWirelessDebuggingSettings()` 补充 `:settings:fragment_args_key = "toggle_adb_wireless"` 与 `:settings:show_fragment_args`，在 OriginOS 开发者选项页自动滚动并高亮「无线调试」。
   - **虚拟屏预览零闪烁**：[`PrivilegedBackendController.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PrivilegedBackendController.kt) 对截屏 JPEG 字节做 SHA-256 去重（画面未变化直接复用上一帧 URI），前端 [`VirtualDisplaySheet`](https://github.com/kkkhs/pocketrun/blob/main/app/AgentSheets.tsx) 改为底层不透明 + 顶层预解码 `onLoadEnd` 原子切换的双缓冲方案，彻底消除画面闪烁。
   - **60fps 丝滑打字机流式输出**：[`MarkdownView.tsx`](https://github.com/kkkhs/pocketrun/blob/main/app/MarkdownView.tsx) 增加 `useMemo` 块级缓存与基于 `requestAnimationFrame` 的 `StreamingMarkdown`（兼容 UTF-16 代理对表情符号），配合 50ms 活跃轮询与 RAF 合并滚底。
3. **长任务预算扩容与断点续跑**：
   - 将 [`ChatEngine.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ChatEngine.kt) 单轮预算提升至 **200 步 / 200 回合 / 30 分钟 / 512 KB 上下文**（超过 240 KB 自动压缩较早的工具结果，保留最近 2 轮原始观测），触及上限时自动保存 Checkpoint 并在对话底提供一键「继续执行」；同步将 [`ConversationCodec.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ConversationCodec.kt) 与 [`EncryptedSnapshotFile.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/EncryptedSnapshotFile.kt) 加密快照上限扩展至 **4 MB**（分块读取，修复长对话触发 `ENCRYPTED_SNAPSHOT_BUDGET` 的实机报错）。
4. **Android 13 无线调试「配对成功但连不上」根因与三层自愈**：
   - 真机排查 `dumpsys servicediscovery` 与 `/proc/net/tcp6` 发现：Android 13 的 `NsdService` 会在空闲 10 秒后触发 `DAEMON_CLEANUP` 停掉 `mdnsd` 并清空已注册表；若手机早已开着「无线调试」，再点「使用配对码」只会重新注册配对服务 `_adb-tls-pairing._tcp`，不会补发 `_adb-tls-connect._tcp`，且并发 `resolveService` 过多还会撞上 `FAILURE_MAX_LIMIT`。
   - 我们落地了三层修复：① [`AdbDiscoveryCoordinator.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AdbDiscoveryCoordinator.kt) 限制 Android 13 并发解析为 3 槽并优先配对服务；② 配对成功后快速重试等 `adbd` 载入密钥，若 `mdnsd` 丢广播则即时弹出绿色引导卡——将「无线调试」关开一次即自动秒连，或直接填下方 5 位端口立即连接；同时修复 [`PrivilegedBackendMain.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/PrivilegedBackendMain.kt) 退出主线程调 `quitSafely()` 抛异常的问题；③ [`AdbModule.kt`](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AdbModule.kt) 持久化上次成功连接端口并在 `getDiscoveryStatus()` 透出，重启 App 后即使 `mdnsd` 休眠也直接呈现「已配对过？直接开启分身」一键秒连。

<div style={{display: 'flex', gap: '1.5rem', flexWrap: 'wrap', margin: '1.25rem 0', alignItems: 'flex-start'}}>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoVdReadyImg} alt="vivo V2183A 实拍：Logo B2 双屏星轨冰白柔光欢迎页，顶部通义 Qwen 3.8 与已就绪的绿色手机分身胶囊" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>vivo V2183A（Android 13）实拍：Logo B2「双屏星轨」欢迎页与已激活的手机分身顶栏胶囊。</figcaption>
  </figure>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoVdSheetImg} alt="vivo V2183A 实拍：双缓冲零闪烁的手机分身实时预览窗，展示静谧深蓝灰待机画面与底部快捷操控条" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>双缓冲 + SHA-256 帧去重后的手机分身预览窗：静置刷新零闪烁，底部一键返回/主页/输入。</figcaption>
  </figure>
</div>

<div style={{display: 'flex', gap: '1.5rem', flexWrap: 'wrap', margin: '1.25rem 0', alignItems: 'flex-start'}}>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoChatCleanImg} alt="vivo V2183A 实拍：手机分身保持在线时发送普通对话，通义 Qwen 3.8 纯净回复且不误弹虚拟屏预览卡片" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>手机分身在线时发纯文本消息：不再误弹虚拟屏首条预览卡，保持纯粹全宽阅读流。</figcaption>
  </figure>
  <figure style={{margin: 0, flex: '1 1 260px', minWidth: 0, maxWidth: 340}}>
    <img src={vivoOneTapImg} alt="vivo V2183A 实拍：覆盖升级冷启动后点开手机分身，借助记忆端口直接展示已配对过？直接开启分身按钮" style={{display: 'block', width: '100%', height: 'auto', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-300)'}} />
    <figcaption>端口记忆自愈：覆盖安装冷启动后无需重复输入端口，直接点击「已配对过？直接开启分身」一键秒连。</figcaption>
  </figure>
</div>

## 本章小结

经过第 17 章的视觉重构与真机深度打磨，PocketRun 真正具备了面向普通用户的消费级移动端 AI Agent 质感——**高信噪比、过程透明可控、单手零负担、Android 13 无线分身稳定自愈**，同时完整保留了第 1—16 章的全部安全内核与教学实验室。

- **核心源码入口**：[PocketRunBrand.tsx](https://github.com/kkkhs/pocketrun/blob/main/app/PocketRunBrand.tsx) · [MarkdownView.tsx](https://github.com/kkkhs/pocketrun/blob/main/app/MarkdownView.tsx) · [AgentSheets.tsx](https://github.com/kkkhs/pocketrun/blob/main/app/AgentSheets.tsx) · [ChatScreen.tsx](https://github.com/kkkhs/pocketrun/blob/main/app/ChatScreen.tsx) · [AdbDiscoveryCoordinator.kt](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AdbDiscoveryCoordinator.kt) · [AdbModule.kt](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/AdbModule.kt) · [ChatEngine.kt](https://github.com/kkkhs/pocketrun/blob/main/app/android/app/src/main/java/io/github/kkkhs/pocketrun/taskhost/ChatEngine.kt)
- **测试与验证档案**：[实机验收与工程档案](verification-records.md)
