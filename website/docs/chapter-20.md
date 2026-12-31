---
sidebar_position: 20
sidebar_label: 第 20 章：走向大众消费级体验与深度排雷
title: 第 20 章：从极客玩具到大众日常助手——多模态识图、主动记忆、语音输入与三轮真机/模拟器深度排雷
description: 面向大众消费者重构 PocketRun 的每日高频体验：零权限原生相册与拍照识图、系统分享图片直达、AI 自动记忆偏好、原生语音输入与朗读、一键测速引导、中文文档导入与全量防误删，以及四轮模拟器深度实测挖出并根治的 16 项真实 Bug 与体验细节。
---

截至第 19 章，PocketRun 已经具备纯原生 Jetpack Compose 架构、实时联网检索、Android 原生 `AlarmManager` 定时任务以及「今日动态」收件箱。但如果把它交到一位**不写代码的普通大众用户**手里，仍然会遇到四道门槛：

1. **不能发图、只能打字**：日常生活中最高频的 AI 场景（拍小票算账、拍外文菜单翻译、截长图提重点、分享聊天截图）都需要原生多模态识图。
2. **每次都要重复交代习惯**：偏好记忆默认关闭且只能手动去弹窗里填，普通人根本想不起来开。
3. **不想打字时没有一键语音**：主流移动端助手在输入框为空时都会把发送键自然切换成麦克风。
4. **界面仍有工程师味**：顶栏直出模型代号、审批默认每步弹窗确认、欢迎页缺少时段问候与开箱即用的生活场景。

本章记录了 PocketRun **大众消费化 1.0—2.0** 的完整工程落地，以及随后在 **Android 16（API 36）ARM64** 模拟器上围绕首次引导、亮/暗色视觉、多模态真图识别、自动记忆、一键连接测速、开发者模式开关、零权限中文文档导入、全量删除二次确认与边界交互进行的**四轮深度实测与根因修复**。

---

## 1. 零新增依赖的原生多模态识图：相册、拍照与系统分享直达

手机原图动辄 4～12 MB、分辨率超过 4000px，直接 Base64 上送大模型既拖慢速度又容易触及接口上限。我们实现了纯 Kotlin 的 `ImageAttachmentStore.kt`，全程仅用 Android 系统标准 API：

- **零存储权限选图与拍照**：相册调用 `ActivityResultContracts.PickVisualMedia`（Android 13+ 系统隐私照片选择器，无需申请全局相册权限）；拍照通过 `FileProvider`（`res/xml/file_paths.xml`）落到私有缓存目录 `cacheDir/camera/` 并定期清理。
- **单次流落盘 + EXIF 纠偏 + 预算压缩**：将任意 `ContentResolver` 流一次性写入有界临时文件（上限 25 MB），先读 `ExifInterface` 旋转纠偏，再缩放到最长边 ≤ 1280px，按 `82 → 70 → 58 → 46` 阶梯压缩至目标 **≤ 180 KiB**（实测 95.6 KB 小票 PNG 压至 **56.9 KB** 清晰 JPEG），落入私有目录 `filesDir/chat_attachments/`（40 张 LRU 自动滚动清理）。
- **Anthropic + OpenAI 双协议视觉传输**：
  - `ChatEngine` 在首条用户消息中构造标准的 `ImageBlockParam`（`Base64ImageSource`）与文本块（未填文字时自动补齐默认指令「请帮我识别并总结这张图片里的核心信息。」），Anthropic SDK 原生直发；
  - `OpenAiModelTransport` 自动将其转换为 OpenAI 多模态内容数组 `[{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,..."}}, {"type":"text",...}]`；
  - `ConversationCodec` 向后兼容可选字段 `imagePath`，并在「重试 / 重说」时自动从本地附件重载原图，避免重试丢图。
- **任意 App 分享图片直达**：`QuickPromptActivity` 新增 `ACTION_SEND` `image/*` 入口——在相册、微信或截图后点击「分享 → PocketRun」，即可直接在悬浮快捷窗里带图提问。

---

## 2. AI 主动记忆（`memory.remember`）与默认开启同步

为了让助手越用越顺手，同时继续守住第 12 章定下的**「用户可见、可删改、绝不越权授权工具」**底线：

- **新增免批工具 `memory.remember`**：在 `ToolContract` 与 `ModelToolSurface`（仅 `ModelMode.CHAT`）暴露 `memory_remember`，约束单条 ≤ 200 UTF-8 字节、无控制字符；当用户在聊天中自然提到称呼、兴趣或回复风格时，大模型主动调用保存（自动去重，满 8 条自动替换最旧一条），且 `beforeCommit = {}` 确保保存记忆不中断当前对话轮次。
- **默认开启记忆参考**：`ChatScreen` 默认 `includeMemory = true`，并优先注入最新保存的 `takeLast(MAX_SELECTED)` 偏好笔记。
- **内联可溯源气泡**：凡本轮触发了 `memory.remember` 的助手回复下方，自动渲染一枚轻盈蓝底胶囊 **`✦ 已记住：… · 管理 ›`**，用户随时一点即可在 `MemorySheet` 查看、补充或一键删除。

---

## 3. 原生一键语音输入与去极客化界面

- **原生语音识别（`VoiceInputHelper.kt`）**：封装系统 `SpeechRecognizer`（实时 partial 转写 + 录音横幅）与 `RecognizerIntent` Activity 兜底；在 `AndroidManifest.xml` `<queries>` 中显式声明 `android.speech.RecognitionService` 与 `RECOGNIZE_SPEECH`（解决 Android 11+ 包可见性拦截）；设备未启用语音服务时优雅浮层提示，零崩溃。
- **原生语音朗读（`VoiceReadAloudHelper.kt`）**：复用 Android 系统自带 `TextToSpeech`（`TTS_SERVICE` 包可见性声明 + 懒加载，冷启动零开销），通过 `VoiceSpeechFormatter` 自动剥离代码块、URL 与 Markdown 符号并按句号智能分片朗读；支持在对话消息栏点「朗读 / 停止朗读」以及在「今日动态」早报卡片点「听一听」，实现通勤/做饭时的免手眼语音闭环。
- **首次引导、一键测速与防误删**：重构 `OnboardingScreen` 为三场景消费级欢迎页，在首次引导与 `SettingsScreen` 同时提供「测试连接」（直接复用双协议传输层实测毫秒延迟与精准错误分类）和多模态预设（`通义 Qwen 3.8 Omni` / `Gemini 2.5 Flash`）；在设置页补齐「开发者模式」开关，非开发态隐藏全部原始模型标识与内核诊断入口；为删除对话、模型配置、定时任务与文件统一补齐二次确认弹窗；在「我的文件」页支持零权限 `OpenDocument` 导入文本文档（`.md/.txt/.csv/.json`）、新建笔记与分享。
- **输入框多态交互**：输入为空且无附带图片时，右下角显示麦克风按钮；输入文字或附加图片后自然变为蓝色发送箭头；录音中或模型生成中变为红色停止键；输入框左侧提供 `+`（打开含「相册选图 / 拍照识图 / 今日动态 / 我的文件 / 偏好记忆 / 悬浮快捷窗」的 3×2 面板）与一枚一键相册图标。
- **去极客化与智能默认**：
  - 首次默认策略从「每步弹窗」调整为 **`AUTO_SAFE`（日常免批）**——联网搜索、读网页、读文件、自动记忆均顺滑无打扰执行，而创建定时任务、写文件、跑 Shell、操作外部 App 仍需用户一键确认。
  - 非开发者模式下，顶栏隐藏原始模型 slug，展示友好的「`PocketRun · 极速` / `PocketRun · 深度`」；侧边栏隐藏「原生内核诊断」；模型切换器展示通俗场景说明。
  - 欢迎页按时段动态问候（早上好 / 中午好 / 下午好 / 晚上好），无定时任务时提供一键开启「早 8:30 专属早报」横幅，4 张单行高频卡片直接覆盖识图、热点、待办与记忆。
  - 补齐可点击 Markdown 链接（`LinkAnnotation.Url`，仅放行 `http/https`）、删除线、侧边栏历史关键词搜索、助手回复快捷操作栏（复制 / 分享 / 存动态 / 重说）、剪贴板 1 键智能建议条、定时任务编辑与桌面第 3 枚长按捷径「今日动态」。

---

## 4. 四轮模拟器深度实测挖出并根治的 16 项真实 Bug 与体验细节

本次没有停留在「编译通过」，而是在专用 **Android 16（API 36）ARM64** 模拟器上连续执行了四轮端到端实测（消费化 1.0 三轮 + 消费化 2.0 专项复测），逐屏审查截图与 UI 节点树，直接抓出并彻底修复了 **16 项靠静态看代码极难察觉的问题**：

| # | 实测发现的真实问题 | 根因定位 | 彻底修复方案 |
| --- | --- | --- | --- |
| 1 | **相册选图 100% 报错「无法读取所选图片」** | `ImageAttachmentStore.importFromUri` 对 `inJustDecodeBounds = true` 的 `BitmapFactory.decodeStream` 写了 `?.use { ... } ?: throw`，而 Android 该模式按规范永远返回 `null` | 改为将输入流一次性落入临时文件再解码 + 读取 EXIF，同时兼容单次流 URI，彻底根治 |
| 2 | **在偏好记忆弹窗手动点「添加」必败** | `MemorySheet` 传入了自定义短 ID `note_xxxxxx`，触发 `MemoryStore.save` 的 32 位 UUID 校验与既有记录查找失败 | 新建笔记统一传空字符串 `""` 交由 `MemoryCodec.newNoteId()` 生成合规 ID |
| 3 | **动态切换深色模式时底部系统导航栏仍为刺眼纯白** | `MainActivity` 声明了 `configChanges="uiMode"`，`enableEdgeToEdge()` 仅在首次创建时注入浅色导航栏背景，暗色切换时被系统对比度遮罩锁死 | 在 `PocketRunTheme` 的 `SideEffect` 中关闭 `isNavigationBarContrastEnforced` 并设为透明状态/导航栏，同步切换图标亮暗 |
| 4 | **顶部 Toast 提示把整页内容上下顶动 40dp** | Toast 渲染在主 `Column` 内部流式排版中，出现与消失均引起整屏重排跳动 | 改为外层 `Box` 顶部浮层叠加 + 淡入淡出动画，零布局抖动 |
| 5 | **欢迎页第 2～4 张快捷卡中文折行出现单字孤行（如「论」）** | 卡片文案略长导致在 360～411dp 屏宽不等高换行 | 精简全部 4 张卡片为均匀单行节奏（实测均为精确 63px 单行），后台仍触发完整提示词 |
| 6 | **聊天气泡里的竖屏小票被裁掉店名与底部 Wi-Fi** | 用户图片气泡使用了固定 `168.dp` 高度 + `ContentScale.Crop` | 改为 `ContentScale.Fit` + `widthIn(max = 220.dp).heightIn(max = 260.dp)`，完整保留自然比例 |
| 7 | **模型额度耗尽返回 `403 + insufficient_quota` 被误报为「API Key 无权限」；失败重试丢失原图** | `OpenAiModelTransport` 丢弃了错误 JSON 中的结构化分类；`ChatScreen` 重试回调只回传文字未重载 `imagePath` | 脱敏提取 `:QUOTA` / `:NO_VISION` / `:CONTEXT_LIMIT` 给出精准人话指引；重试与重说均自动重载原图附件 |
| 8 | **今日动态摘要残留 `· - ` 符号，且 KPI「待阅读 0」与「1 项待处理」视觉打架** | `AgentInboxCodec.cleanSummaryPreview` 未剥离行首 Markdown 列表符，加粗替换为多余空格；首张 KPI 仅统计 `UNREAD` | 行首剥离 `- / • / +`、行内装饰符置空；首张 KPI 与筛选统一为「待处理」，并在 `+` 工具面板同步展示待处理条数 |
| 9 | **后台审批/执行期间点「新建对话」，空白页仍显示旧会话审批卡** | `LiveRuntimeBlock` 与 `showWelcome` 未按 `chatRuntime.conversationId == activeConversation?.id` 隔离 | 按会话 ID 严格隔离运行时块；切到其他对话时顶部轻提示「另一段对话正在执行/等待确认 · 返回查看 ›」 |
| 10 | **首次引导第 3 张卡片末字孤行折行（「存」）** | 浅/深色 1080p 屏宽下副标题偏长 1 个汉字 | 精简为「自动记住你的偏好与风格，数据全程本机加密」，3 张卡片全部严格单行对齐 |
| 11 | **首次引导第 2 步「测试连接」按钮与未选预设胶囊在浅色背景几乎隐身** | 纯白 `colors.surface` 按钮直接叠在纯白无边框卡片上，缺乏对比度 | 卡片补齐 `1.dp colors.border`，次级按钮与未选预设胶囊切换为 `colors.surfaceAlt` + 描边，空密钥提示由「首次保存请先粘贴…」改为通用「请先粘贴有效的 API Key。」 |
| 12 | **「我的文件」空态两行提示在居中卡片内左对齐** | `Text` 缺少 `TextAlign.Center`，视觉重心偏移 | 补齐 `textAlign = TextAlign.Center`，与图标和标题居中对齐 |
| 13 | **手动点「存动态」收藏的对话卡片在「今日动态」被误标为「定时简报」** | `InboxFeedCard` 仅按 `kind == BRIEFING` 判定标签，未区分 `taskId` 为空的手动收藏 | `kind == BRIEFING && taskId.isNullOrBlank()` 显示「收藏动态」并搭配 `SparkleIcon`，与自动定时简报清晰区分 |
| 14 | **「动态与任务」与「我的文件」内联 Toast 导致列表上下跳动 ~115px，误触定时任务删除键** | 提示条内联排在 `LazyColumn` 上方，弹出及 2.2 秒消失时顶移下方全部卡片（实测点击 `删除定时任务` 时按钮刚好上移落空） | 统一升级为底部浮层 `AnimatedVisibility` Toast，并补齐编辑/删除按钮无障碍语义；实测 Toast 显示前后按钮坐标完全一致（`0 px` 偏移），`删除定时助手？` 弹窗稳定触发 |
| 15 | **新建笔记或导入中文文档时，文件名被正则替换成 `____.md`** | 文件名清洗正则仅放行 ASCII `a-zA-Z0-9._-`，抹掉了汉字 | 统一收口至 `PocketRunController.sanitizeWorkspaceFileName`，改用 `[^\p{L}\p{N}._-]` 保留中文/Unicode，同时严守防路径穿越与 ≤ 80 UTF-8 字节上限（单测与模拟器实测导入 `读书笔记.txt` 完整保留） |
| 16 | **系统无语音朗读引擎时点击「朗读 / 听一听」缺少明确提示** | AOSP 精简环境无系统 TTS 引擎时仅回调失败状态 | 懒加载初始化 + 友好浮层提示「当前设备未安装或未启用语音朗读引擎」，零崩溃并保持 5 按钮单行排版 |

---

## 5. Android 16 ARM64 端到端验收实拍

经四轮修复并重编后，最终干净零凭据 ARM64 Release APK 体积为 **`8.06 MB`**（`8,456,869 B`，冷启动实测 **`104～201 ms`**，11 组核心 JVM 单元测试全绿，0 崩溃）：

- **真实多模态识图**：在模拟相册选中 `星云咖啡 · 消费小票` PNG（95.6 KB → 自动压至 56.9 KB JPEG），`qwen3.8-omni-flash` 13 秒内准确提取门店、单号、4 项明细 Markdown 表格、核验实付 `¥82.00` 及店内 Wi-Fi 密码，聊天气泡完整无裁剪。
- **主动记忆与跨会话生效**：自动调用 `memory.remember` 落盘加密记忆并展示内联 `✦ 已记住… · 管理 ›` 胶囊，新建联网调研对话自动延续「结论在前、简短分点」偏好。
- **一键测速、开发者模式与安全护栏**：实测「设置与模型 → 测试连接」2.26 秒返回 `✓ 连接成功（2261ms），接口与密钥均可正常使用。`；「开发者模式」默认关闭隐藏原生内核诊断与原始模型 slug，开启后立即可见；删除对话、模型、文件、定时任务四处二次确认弹窗全部真机/模拟器点通。
- **零权限中文文档导入与系统闹钟**：通过 Android `OpenDocument` 直接导入 `读书笔记.txt`（`92 B`）完整保留中文名且支持分享与新建笔记；一键创建每天 `08:30` 的「每日 AI 与科技早报」后，`adb shell dumpsys alarm` 实测确认系统真实挂载 `RTC_WAKEUP` 闹钟（`tag=*walarm*:io.github.kkkhs.pocketrun.action.TRIGGER_SCHEDULED_TASK`）。

<div style={{display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: '1rem', margin: '1.25rem 0'}}>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-welcome-light.png').default} alt="消费级浅色欢迎页：时段问候、早报横幅、4 张单行卡片与语音/识图底栏" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>浅色欢迎页：时段问候、4 张单行卡片与识图/语音底栏</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-welcome-dark.png').default} alt="深色欢迎页与无缝融合的暗色底部系统导航栏" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>深色模式：底部系统导航栏无缝融合，零白条违和</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-vision-receipt.png').default} alt="端到端多模态小票识图：自然比例完整小票与结构化总结" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>端到端小票识图：原图无裁剪，精准提取明细与总额</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-auto-memory.png').default} alt="AI 主动记忆 memory.remember 与内联管理胶囊" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>AI 主动记忆与内联「已记住 · 管理 ›」一键入口</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-inbox-clean.png').default} alt="清洗后的今日动态收件箱与一致的待处理 KPI" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>今日动态收件箱：摘要去噪与待处理计数完全一致</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-schedules-armed.png').default} alt="定时助手卡片（含编辑按钮与 AlarmManager 挂载）" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>定时助手挂载系统闹钟，支持直接编辑与一键运行</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-onboarding.png').default} alt="消费级 3 卡片首次引导页（零孤行折行）" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>首次引导页：3 场景单行卡片与 1 分钟快速连接入口</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-files-import.png').default} alt="我的文件：零权限导入中文文档读书笔记.txt 与底部零抖动浮层 Toast" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>我的文件：零权限导入中文文档，底部浮层 Toast 零抖动</figcaption>
  </figure>
  <figure style={{margin: 0}}>
    <img src={require('./assets/chapter-20-delete-confirm.png').default} alt="删除定时助手二次确认弹窗" style={{width: '100%', borderRadius: 12, border: '1px solid var(--ifm-color-emphasis-200)'}} />
    <figcaption style={{fontSize: '0.85rem', marginTop: 6}}>全量防误删二次确认弹窗（对话 / 模型 / 文件 / 定时任务）</figcaption>
  </figure>
</div>

完整构建校验和与各轮验收明细已同步归档至[实机验收与工程档案](verification-records.md)。
