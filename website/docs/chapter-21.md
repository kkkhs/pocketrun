---
sidebar_position: 21
sidebar_label: 第 21 章：免配对实时语音看屏控机与双引擎融合
title: 第 21 章：免无线调试的「实时语音看屏控机」——标准无障碍引擎、零权限悬浮字幕与可视化操作指针
description: 完全基于 Android 标准公开 API 从零实现「实时语音看屏控机」：无障碍免配对直控与无线 ADB 后台分身双引擎融合、零额外权限 TYPE_ACCESSIBILITY_OVERLAY 悬浮字幕窗与操作指针、自动避让自身浮窗截屏、悬浮窗内联审批与前台启动确认。
---

在第 16—20 章中，PocketRun 依靠无线 ADB + 后台虚拟屏实现了「不打扰主屏」的手机分身能力。但对于不熟悉「开发者选项」和「无线调试配对」的普通用户来说，第一次让 AI 帮忙操作 App 仍有一道配置门槛；同时在逛第三方 App 时，也缺少一种**「一边看当前屏幕、一边说话或打字，让 AI 实时看屏并在你眼皮底下帮你点按滑动」**的直观体验。

本章完全基于 **Android 标准公开 API** 与 **用户自带的通用视觉/对话模型**（同时预留全双工 Realtime WebSocket 接口），在零新增第三方依赖的前提下，为 PocketRun 补齐**实时语音看屏控机**并反哺优化原有控机体验。

---

## 1. 双引擎统一架构：无障碍免配对直控 + 无线 ADB 后台分身

PocketRun 原有的 `TaskHostDisplayPort` 接口已经将 `app.open / app.observe / app.tap / app.swipe / app.input_text / app.press_key` 与底层传输解耦。我们在不破坏任何既有第 4—16 章无线 ADB 契约的前提下，引入 `DualEngineDisplayPort.kt`：

- **`PocketRunAccessibilityService.kt`（零门槛大众引擎）**：
  - 声明标准 `AccessibilityService`（`canPerformGestures="true"`、`canTakeScreenshot="true"`、`canRetrieveWindowContent="true"`），用户只需在系统「无障碍」里打开开关，无需 Wi-Fi、无需开发者选项、重启不掉线。
  - **`ScreenCoordinateMapper.kt`**：把任意物理分辨率（如 `1080×2400`、`1260×2800`）的控件边界与点击/滑动坐标，双向无损映射到 PocketRun 既有工具协议的 `720×1280` 规范坐标系，`ToolContract` 与模型工具定义零破坏性改动。
  - **自动避让自身浮窗截屏**：在 Android 11+ 调用 `takeScreenshot(Display.DEFAULT_DISPLAY, ...)` 前自动将自身悬浮窗与指针临时隐藏 `60 ms`，拿到 `HardwareBuffer` 转为 JPEG 压缩后立刻恢复浮窗，确保视觉模型永远只看到干净的底层应用界面；UI 树遍历同样自动过滤 `TYPE_ACCESSIBILITY_OVERLAY` 与输入法窗口。
  - **中文输入与前台启动确认**：输入文字优先 `ACTION_SET_TEXT`，遇到自定义输入框自动回退剪贴板 `ACTION_PASTE`；`openAppAndConfirm` 启动目标应用后主动监听前台窗口切换（最长 `2.2 s`），回传 `foregroundConfirmed` 与 `observationMs`——并同步反哺到了无线 ADB 的 `BinderTaskHostDisplayPort.openApp`。
- **`CompositeTaskHostDisplayPort`（三档自由切换）**：
  - **智能优先（默认）**：已连接无线 ADB 分身时优先用后台分身不打扰主屏；未连接时自动切换无障碍直控当前屏。
  - **无障碍直控（免配对）** / **后台手机分身（无线 ADB）**：可在设置页「实时看屏与手机操控」中一键指定。一旦某轮任务绑定某个 `displayId`，整个任务期间严格锁定同一引擎，绝不中途错乱切换。

---

## 2. 零额外权限的悬浮字幕控制窗与可视化操作指针

利用 Android 无障碍服务自带的 `WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY`，**不需要再向用户申请繁琐的「显示在其他应用上层（`SYSTEM_ALERT_WINDOW`）」权限**，即可在任意第三方 App 之上绘制两层透明交互窗：

1. **`CursorOverlayWindow.kt`（可视化操作指针）**：全屏穿透（`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE`）的自定义 `Canvas` 视图。AI 每次点按都会在触点绽放蓝色光圈波纹，每次滑动都会画出平滑跟随轨迹，让用户清楚看见每一步操作落点。
2. **`CaptionOverlayWindow.kt`（可拖拽悬浮字幕与控制窗）**：
   - **默认展开展板**：展示状态灯、实时阶段（聆听中 / 看屏思考中 / 正在点击屏幕 / 语音播报中 / 等待你的确认）、4 行实时字幕、以及 **`说话/打断`**、**`看当前屏`**、**`打字`**、**`收起`**、**`停止`** 快捷操作。
   - **动态焦点打字**：平时保持 `FLAG_NOT_FOCUSABLE` 完全不抢底层 App 焦点；仅在点击「打字」展开输入框时临时开启焦点唤起软键盘，发送或收起后立刻归还焦点。
   - **悬浮窗内联安全审批**：当 `ChatEngine` 触发敏感操作（如点击/输入/打开应用）进入 `WAITING_APPROVAL` 时，无需切回 PocketRun，悬浮窗直接在当前第三方 App 上方展开琥珀色确认条（显示中文动作名与目标参数 + **`拒绝 / 允许执行`**）。
   - **贴边迷你胶囊**：点击「收起」缩为单枚紧凑胶囊（自动微调位置避开 App 左上角返回箭头），点击即可重新展开；随时点「停止」或通知栏「停止看屏」可立刻终止任务并清理全部浮窗。

---

## 3. 全模型通用连续语音看屏与预留全双工协议

- **`RealtimeTransport.kt`**：定义 `RealtimeSessionTransport` 抽象接口与 `RealtimeTransportMode`（当前激活 `MULTIMODAL_TURN` 通用视觉对话引擎，同时预留 `WEBSOCKET_DUPLEX` 标准全双工 PCM 音频流配置契约，后续对接 OpenAI Realtime / Qwen-Omni Realtime / Gemini Live 无需改动 UI 与浮窗）。
- **`LiveVoiceScreenController.kt`**：
  - 每次语音或悬浮窗打字提问前自动截取当前纯净屏幕 + 实时控件树，通过 `extraObservation` 注入运行时上下文，不污染聊天记录气泡正文；
  - 若用户当前配置的是纯文本模型（如 DeepSeek / 非视觉模型），捕获 `MODEL_NO_VISION` 后自动无缝降级为纯控件树模式重发，零报错中断；
  - 配合 `AgentForegroundService` 常驻通知栏胶囊（含计时器与「停止看屏」按钮）与 `VoiceReadAloudController` 自动播报及说话打断，形成完整免手眼闭环。

---

## 4. Android 16 ARM64 模拟器端到端实测与实拍

我们在专用 **Android 16（API 36）ARM64** 模拟器上全程**零无线 ADB** 跑通了完整闭环（13 组核心 JVM 单测全绿，干净零凭据 Release APK 体积 **`8.11 MB`**，冷启动 **`188 ms`**，0 崩溃）：

1. **开启无障碍前/后引导与设置页**：实测 `LiveScreenSheet` 实时感知无障碍开关状态，未开启时一键跳转系统设置，开启后秒变绿色「已就绪」并展示「开始实时看屏（自动悬浮到桌面）」。
2. **悬浮窗「看当前屏」真实视觉总结**：在 Android 系统「设置」上方点击悬浮窗「看当前屏」，无障碍隐藏自身浮窗截屏后交由 `qwen3.8-omni-flash` 分析，准确读出首页入口及底部 **`Storage（已用 29%，还剩 5.69 GB 空间）`**。
3. **悬浮窗打字 + 内联审批 + 免无线 ADB 点进子页**：在悬浮窗内点「打字」发送指令进入 Display 设置，浮窗原地弹出「允许执行 / 拒绝」，点「允许执行」后无障碍手势直接点击 `Display` 进入 `com.android.settings/.SubSettings`，并准确总结子页中的 **`亮度 83%`** 与 **`深色主题（关闭）`**。
4. **实测同步打磨**：检查实拍图后，同步修复了 `LiveScreenSheet` 与 `SettingsScreen` 的 2 处末字孤行折行、将悬浮窗底色提至 96% 不透明度增强白底可读性、为内联审批补齐中文动作动词，并让贴边收起胶囊自动避开 App 左上角返回箭头。

<div style={{display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: '1rem', margin: '1.25rem 0'}}>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-21-livesheet-ready.png').default} alt="实时语音看屏控机面板：无障碍与麦克风就绪及 3 项开关" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>一键开启面板：无障碍手势、操作指针与悬浮字幕开关</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-21-settings-controls.png').default} alt="设置页实时看屏与手机操控卡片：三档操控模式自由切换" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>设置页：智能优先 / 无障碍直控 / 后台分身双引擎切换</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-21-vision-summary.png').default} alt="悬浮字幕窗浮在 Android 设置上方，准确总结存储 29% / 5.69 GB" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>零权限悬浮窗「看当前屏」：准确读出底层存储 29% / 5.69 GB</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-21-inline-approval.png').default} alt="悬浮窗内联安全审批条：不切回 App 直接点允许执行或拒绝" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>悬浮窗内联安全确认：无需切回 PocketRun 直接放行</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-21-navigated-display.png').default} alt="免无线 ADB 无障碍点击进入 Display 子页并准确读出亮度 83%" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>免无线 ADB 直点进入「显示」页，准确汇总亮度 83%</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-21-overlay-docked.png').default} alt="悬浮字幕窗收起为迷你胶囊，不遮挡底层 App 内容" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>一键收起为迷你胶囊，随时展开或通知栏一键停止</figcaption>
  </figure>
</div>

完整构建校验和与验收明细已同步归档至[实机验收与工程档案](verification-records.md)。
