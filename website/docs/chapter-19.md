---
sidebar_position: 19
sidebar_label: 第 19 章：移动端 Super Agent 与动态中心
title: 第 19 章：进化为移动端 Super Agent——原生联网检索、定时任务、今日动态与真机手感打磨
description: 零新增依赖接入原生联网搜索与防 SSRF 网页阅读，落地加密定时任务与 Android AlarmManager 自主唤醒，构建「今日动态 · 任务中心」收件箱，并彻底根治虚拟屏弹主屏键盘、流式抢滑与分屏恢复等真机体验问题。
---

在第 18 章剥离 React Native、将 PocketRun 收敛为 **7.9 MB** 纯原生 Jetpack Compose 应用之后，我们有了一副足够轻盈的移动端骨架。但要让它真正成为像 **Grok Tasks / OpenClaw** 一样全天候替你干活的 **移动端 Super Agent**，光靠「问一句、答一句」远远不够——它必须具备三个关键跃迁：

1. **原生实时联网感知**：不用开手机分身、不用跑浏览器，直接以毫秒级速度检索公网最新动态并安全抓取正文。
2. **后台定时自主运转**：支持自然语言一句话创建定时任务，借助 Android 原生 `AlarmManager` 按时唤醒，在后台自动搜集资讯、整理简报并推送通知。
3. **集中式的「今日动态 · 收件箱」**：把定时简报、联网调研和文件产出从杂乱的历史对话里提炼出来，让你打开手机一眼看清「今天有哪些信息等我阅读、审批和处理」。

同时，本章也如实记录并根治了一批只有在**真机高频使用**中才会暴露的隐蔽手感问题（例如后台虚拟屏打字意外顶起正面主屏键盘、流式打字机抢夺用户上滑手势、发送后键盘不自动收回、无线调试分屏连完未自动回全屏）。

---

## 1. 零依赖原生联网能力：`web.search` 与防 SSRF `web.fetch`

在移动端为 Agent 增加联网能力时，最容易踩的坑是直接放开任意 HTTP 请求，导致模型在被恶意网页 Prompt Injection 诱导后，去探测局域网设备（`192.168.x.x`）、本机回环服务（`127.0.0.1`）或云元数据地址（`169.254.169.254`）。

PocketRun 复用已有依赖 `OkHttp 4.12.0` 实现了纯 Kotlin 的 `WebSearchClient.kt`，**零新增第三方依赖**，并通过 `TaskHost` 注册两项仅对 `ModelMode.CHAT` 开放的新工具（第 9—13 章教学模式与全部安全测试保持 100% 不变）：

- **`web.search`（免批只读）**：请求公网 Bing RSS 通道（`cn.bing.com/search?format=rss` 优先，失败自动回退 `www.bing.com`），纯 XML 零 JS 解析 `<title>` / `<link>` / `<description>` / `<pubDate>`，国内与海外网络均能稳定在数百毫秒内返回结构化结果。
- **`web.fetch`（防 SSRF 只读）**：读取公开网页正文时实施四层纵深防护：
  1. **协议与端口白名单**：仅允许标准 `https://` 与默认 443 端口，拒绝 `http://`、`file://` 及带凭据 URL。
  2. **自定义 `Dns` 层拦截内网 IP**：在真正建立 Socket 连接前校验全部解析出的 `InetAddress`，拦截回环、私有网段（`10/8`、`172.16/12`、`192.168/16`）、CGNAT（`100.64/10`）、Link-Local（`169.254/16`）、IPv6 ULA（`fc00::/7`）与 IPv4-mapped IPv6。
  3. **手动逐跳重定向复检**：关闭自动重定向，最多跟随 3 跳且每一跳 `Location` 都重新经过 `validatePublicHttpsUrl`。
  4. **有界读取与正文提纯**：原始响应硬顶 **256 KiB**、拒绝二进制 MIME 类型、剥离 `<script>/<style>/<svg>` 后按 UTF-8 字符边界安全截断至 7.5 KB，并在 `OwnedExecution.close()` 时立即 `Call.cancel()`，满足 `TaskHost` 的 15 秒超时与可证明清理契约。

---

## 2. 定时自主任务引擎：`ScheduledTaskStore` + `AlarmManager` + 自然语言调度

为了让定时助手既能通过界面一键启用，也能在对话里直接吩咐（例如「帮我建一个每天早 8:30 的定时任务，自动搜集 AI 早报」），PocketRun 搭通了完整的原生调度闭环：

- **加密持久化（`ScheduledTaskStore.kt`）**：复用 Keystore 加密的 `EncryptedSnapshotFile`，最多保存 32 条 `ScheduledTask`（支持 `daily` 每日固定时刻、`interval_hours` 每隔 1—24 小时、`once` 单次触发），并由纯 Kotlin `ScheduledTaskClock` 计算下一次触发时间戳。
- **单滚动系统闹钟（`ScheduledTaskScheduler.kt`）**：每次任务增删改启停后，统一计算最近一条待触发任务并向 Android `AlarmManager` 挂载单枚 `RTC_WAKEUP` 闹钟（Android 12+ 有精确闹钟权限时走 `setExactAndAllowWhileIdle`，否则安全降级为 `setAndAllowWhileIdle`，杜绝 `SecurityException`）。
- **开机与时区自恢复（`ScheduledTaskBootReceiver`）**：监听 `BOOT_COMPLETED`、`TIME_SET`、`TIMEZONE_CHANGED` 与 `MY_PACKAGE_REPLACED`，手机重启或跨时区后自动重新挂载下一枚闹钟。
- **后台自主执行与通知直达**：闹钟触发 `ScheduledTaskReceiver` 后立刻拉起 `AgentForegroundService`，创建专属会话「`「定时」任务名`」，执行期间临时采用 `AUTO_SAFE` 策略确保 `web.search` / `web.fetch` / 只读文件免人工值守自动跑完；结束后恢复用户原有审批策略、推进下次触发时间，并发送带 `conversationId` 深链的完成通知——点通知直达该份简报。
- **对话工具扩展**：在 `ToolContract` 与 `ModelToolSurface` 注册 `schedule.list`（免批）、`schedule.create`（需手机确认）、`schedule.delete`（需手机确认）；同时在每次发送观测上下文中注入本机实时时钟 `localDateTime=yyyy-MM-dd HH:mm (EEEE) [tz]`，让模型始终精准对齐「今天 / 明天」。

---

## 3. 「今日动态 · 任务中心」收件箱（`AgentInboxStore` + `TasksScreen`）

随着联网调研与定时早报不断产生，把所有输出混在扁平的历史对话列表里会让用户失去掌控感。为此我们将任务中心升级为 **「今日动态 | 定时助手」双标签枢纽**：

- **自动信号沉淀（`AgentInboxStore.kt`）**：加密记录四类高价值动态——定时简报（`BRIEFING`）、联网调研（`RESEARCH`，标注检索次数）、文件产出（`ARTIFACT`）与异常提醒（`ALERT`）；支持 `UNREAD` / `READ` / `DONE` 三态流转、自动剥离 Markdown 符号生成清爽 3 行摘要，并按会话去重。
- **今日动态视图**：顶部展示「待阅读 / 今日产出 / 定时助手」三项概览，支持「待处理 / 今天 / 全部」筛选与「全部已读」，实时置顶待审批操作与进行中任务，并在列表上方预告下一场即将触发的定时助手（支持一键「立即运行」）。
- **主屏轻提示入口**：有未读动态时，欢迎页展示一条轻盈的「今日动态」摘要条、顶部抽屉角标与底部「动态」胶囊自动点亮计数，保持聊天主界面零干扰。

---

## 4. 四项真机高频痛点根治

在 `vivo V2183A` 真实上手连续使用后，我们定位并从根因修掉了四类极其影响手感的体验问题：

1. **后台虚拟屏打字顶起正面主屏键盘（根因修复）**
   - **现象**：手机分身在后台应用里点中搜索框并注入文字时，正面主屏会突然自己弹出系统软键盘。
   - **根因**：Android 10+ 虚拟屏默认 `DisplayImePolicy = FALLBACK_DISPLAY (1)`，系统会把虚拟屏的输入法焦点回退渲染到 Display 0（用户主屏）。
   - **修复**：UID 2000 后端进程拥有 `INTERNAL_SYSTEM_WINDOW` 权限，在 `VirtualDisplaySession.createDemoDisplay()` 创建虚拟屏后立即通过 `WindowManagerGlobal.getWindowManagerService().setDisplayImePolicy(displayId, 2)` 设为 **`DISPLAY_IME_POLICY_HIDE`**（API 31 以下降级 `setShouldShowIme(displayId, true)`）。主屏再也不会被后台分身顶出键盘，且虚拟屏画面也不会被软键盘遮挡！
2. **发消息后键盘不收回 & 切屏偶发自弹键盘**
   - `MainActivity` 清单显式声明 `android:windowSoftInputMode="stateAlwaysHidden|adjustResize"`；
   - `ChatScreen` 与 `QuickPromptActivity` 在点击发送、滑动聊天内容或打开抽屉/弹窗时统一调用 `focusManager.clearFocus(force = true)` + `keyboardController?.hide()`。
3. **流式打字机抢夺上滑手势 + 一键回到底部**
   - 给消息流 `LazyColumn` 绑定 `NestedScrollConnection`：一旦检测到用户手指下拉上滑（`available.y > 4f`），立即置 `autoFollowBottom = false` 停止自动追底；流式追底改用无动画跳动的 `scrollBy(overflow)`，兼容超过整屏的长回复。
   - 离开底部时，在输入框正上方淡入悬浮 **「↓」一键回到底部** 快捷按钮（若仍在流式生成，自动展开为带蓝点的 **「↓ 回到底部 · 生成中」**），点击一键平滑落底并恢复自动跟随。
4. **无线调试分屏连完自动恢复全屏 + 输入框 1dp 雕刻轮廓**
   - 无线调试在分屏下建连成功后，由 UID 2000 `AdbClient` 直接执行免后台启动限制（BAL-exempt）的 `am start --display 0 --windowingMode 1` 切回全屏；
   - 输入框卡、欢迎卡片、审批卡与悬浮快捷窗统一补齐 `1.dp` 精致细边框，并为分屏态「开启手机分身」底部弹窗加上 `statusBarsPadding()` 避免贴近系统状态栏。

---

## 5. `vivo V2183A` 真机实测记录

在 `vivo V2183A`（Android 13 / API 33 ARM64）连接真实百炼 `通义 Qwen 3.8` 模型完成全链路实测，R8 压缩后最终 ARM64 Release APK 体积仅从 `7.9 MB` 增至 **`8.0 MB`**（+0.1 MB）：

- **单元测试**：新增 `WebSearchClientTest`（SSRF 拦截、RSS 解析、HTML 提纯、UTF-8 边界截断）、`ScheduledTaskStoreTest`（跨日/间隔调度计算、编解码与审批策略）、`AgentInboxStoreTest`（Markdown 摘要清洗、编解码、相对时间），与全部核心 `taskhost`/`adb` JVM 测试一起零失败通过。
- **真实联网与回底**：实机触发首页第一张卡片，自动完成 7 步操作（含 `web.search`、两次 `web.fetch` 读取 IT 之家与快科技正文及工作区文件核对），准确注入本机日期（12 月 3 日）生成带引用来源的 Markdown 简报；上滑阅读旧内容零抢滑并精准浮现圆形 **「↓」** 快捷回底按钮。
- **今日动态与系统闹钟**：联网调研完成后自动汇入「今日动态」收件箱（支持「阅读完整内容」「✓ 标为已处理」）；在「定时助手」一键添加「每日 AI 与科技早报」后，经 `adb shell dumpsys alarm` 实测确认系统已真实挂载 `RTC_WAKEUP` 闹钟（`origWhen=2026-12-04 08:30:00.000`，`tag=*walarm*:io.github.kkkhs.pocketrun.action.TRIGGER_SCHEDULED_TASK`）。

<div style={{display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: '1rem', margin: '1.25rem 0'}}>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-19-vivo-welcome.png').default} alt="vivo 真机 Super Agent 欢迎页与 1dp 雕刻边框输入框" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>欢迎页 3 张 Super Agent 快捷卡与 1dp 清晰轮廓输入框</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-19-vivo-web-jump.png').default} alt="vivo 真机真实联网简报、上滑防抢滑与一键回到底部按钮" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>真实联网简报上滑阅读与悬浮「↓」一键回到底部按钮</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-19-vivo-inbox.png').default} alt="vivo 真机今日动态收件箱视图" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>「今日动态」收件箱：集中阅读、标记已处理与回溯</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-19-vivo-schedules.png').default} alt="vivo 真机定时助手一键启用与 AlarmManager 挂载" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>「定时助手」一键启用每日早报并挂载原生系统闹钟</figcaption>
  </figure>
</div>

完整构建 SHA-256 与验收明细归档于[实机验收与工程档案](verification-records.md)。
