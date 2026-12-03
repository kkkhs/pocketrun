import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import ChatScreen, { type ThemeColors } from '../ChatScreen';
import NativeAdb from '../specs/NativePocketRunAdb';
import NativeTaskHost, {
  type ChatRuntimeState,
} from '../specs/NativePocketRunTaskHost';

jest.mock('../specs/NativePocketRunAdb', () => ({
  __esModule: true,
  default: {
    captureScreenshot: jest.fn(),
    injectAppTap: jest.fn(),
    injectAppSwipe: jest.fn(),
    injectAppText: jest.fn(),
    injectAppKey: jest.fn(),
    releaseDisplay: jest.fn(),
    connect: jest.fn(),
    pair: jest.fn(),
    pairAuto: jest.fn(),
    connectAuto: jest.fn(),
    startDiscovery: jest.fn(),
    stopDiscovery: jest.fn(),
    getDiscoveryStatus: jest.fn(),
    startPairingNotification: jest.fn(),
    stopPairingNotification: jest.fn(),
    getStatus: jest.fn(),
    getBackendStatus: jest.fn(),
    startBackend: jest.fn(),
    createDemoDisplay: jest.fn(),
  },
}));

jest.mock('../specs/NativePocketRunTaskHost', () => ({
  __esModule: true,
  default: {
    prepareHost: jest.fn(),
    listConversations: jest.fn(),
    getConversation: jest.fn(),
    createConversation: jest.fn(),
    deleteConversation: jest.fn(),
    sendChatMessage: jest.fn(),
    getChatRuntimeState: jest.fn(),
    cancelChatTurn: jest.fn(),
    getChatApprovalMode: jest.fn(),
    setChatApprovalMode: jest.fn(),
    getModelConfiguration: jest.fn(),
    listModelProfiles: jest.fn(),
    saveModelProfile: jest.fn(),
    activateModelProfile: jest.fn(),
    deleteModelProfile: jest.fn(),
    getDeveloperMode: jest.fn(),
    setDeveloperMode: jest.fn(),
    getHostReadiness: jest.fn(),
    getMemorySnapshot: jest.fn(),
    listWorkspaceFiles: jest.fn(),
    readWorkspaceFileText: jest.fn(),
    writeWorkspaceFileText: jest.fn(),
    copyToClipboard: jest.fn(),
    openWirelessDebuggingSettings: jest.fn(),
    decideFromAppUi: jest.fn(),
  },
}));

const mockHost = NativeTaskHost as jest.Mocked<NonNullable<typeof NativeTaskHost>>;
const mockAdb = NativeAdb as jest.Mocked<NonNullable<typeof NativeAdb>>;

const colors: ThemeColors = {
  dark: false,
  background: '#ffffff',
  groupedBackground: '#f7f9fc',
  surface: '#ffffff',
  surfaceAlt: '#f3f5f9',
  border: 'rgba(15, 23, 42, 0.06)',
  text: '#1a1c1e',
  muted: '#747b86',
  accent: '#1967d2',
  accentSoft: '#e4effd',
  online: '#16a34a',
  danger: '#dc2626',
  dangerSoft: '#fef2f2',
  warningBg: '#fffdf5',
  warningBorder: '#d97706',
};

const idleRuntime: ChatRuntimeState = {
  phase: 'idle',
  conversationId: null,
  taskId: null,
  streamingText: '',
  pendingNonce: null,
  pendingHash: null,
  pendingTool: null,
  pendingTarget: null,
  pendingArgs: null,
  activeToolsJson: '[]',
  rounds: 0,
  outputTokens: 0,
  code: null,
  errorMessage: null,
};

beforeEach(() => {
  jest.useFakeTimers();
  jest.clearAllMocks();
  mockHost.listConversations.mockResolvedValue({ conversationsJson: '[]' });
  mockHost.listWorkspaceFiles.mockResolvedValue(JSON.stringify([{ path: 'items.csv', bytes: 31 }]));
  mockHost.getModelConfiguration.mockResolvedValue({
    endpoint: 'https://api.anthropic.com',
    model: 'claude-opus-5-5',
    hasCredential: true,
  });
  mockHost.listModelProfiles.mockResolvedValue(
    JSON.stringify([
      {
        id: 'claude',
        name: 'Claude',
        endpoint: 'https://api.anthropic.com',
        model: 'claude-opus-5-5',
        protocol: 'anthropic',
        active: true,
      },
      {
        id: 'zhipu-flash',
        name: '智谱免费',
        endpoint: 'https://open.bigmodel.cn/api/paas/v4',
        model: 'glm-4-flash-250414',
        protocol: 'openai',
        active: false,
      },
    ]),
  );
  mockHost.activateModelProfile.mockResolvedValue({
    endpoint: 'https://open.bigmodel.cn/api/paas/v4',
    model: 'glm-4-flash-250414',
    protocol: 'openai',
    hasCredential: true,
  });
  mockAdb.injectAppKey.mockResolvedValue(true);
  mockAdb.injectAppText.mockResolvedValue(true);
  mockAdb.injectAppTap.mockResolvedValue(true);
  mockAdb.injectAppSwipe.mockResolvedValue(true);
  mockHost.getHostReadiness.mockResolvedValue({
    packageUid: 10150,
    linuxReady: true,
    rootfsGeneration: 'v1',
    displayReady: false,
    displayEpoch: null,
    displayId: null,
  });
  mockHost.getMemorySnapshot.mockResolvedValue({
    revision: 'r_00000000000000000000000000000001',
    notesJson: JSON.stringify([{ id: 'note_00000000000000000000000000000001', text: '简短回答' }]),
    maxNotes: 8,
    maxNoteBytes: 256,
    maxSelected: 4,
    maxSelectedBytes: 2048,
  });
  mockHost.getChatRuntimeState.mockResolvedValue(idleRuntime);
  mockHost.getChatApprovalMode.mockResolvedValue('ask_sensitive');
  mockHost.setChatApprovalMode.mockImplementation(async mode => mode);
  mockHost.prepareHost.mockResolvedValue({
    packageUid: 10150,
    linuxReady: true,
    rootfsGeneration: 'v1',
    displayReady: false,
    displayEpoch: null,
    displayId: null,
  });
  mockAdb.startDiscovery.mockResolvedValue(undefined);
  mockAdb.stopDiscovery.mockResolvedValue(undefined);
  mockAdb.getDiscoveryStatus.mockResolvedValue({
    discovering: true,
    pairingServiceActive: false,
    pairingHost: '',
    pairingPort: 0,
    connectHost: '',
    connectPort: 0,
    pairingState: 'idle',
    pairingMessage: '',
    notificationPermissionGranted: true,
  });
  mockAdb.startPairingNotification.mockResolvedValue(true);
});

afterEach(() => {
  jest.useRealTimers();
});

test('shows compact reminder pill when model or ADB is incomplete and hides when both are ready', async () => {
  mockHost.getModelConfiguration.mockResolvedValueOnce({
    endpoint: 'https://api.anthropic.com',
    model: 'claude-opus-5-5',
    hasCredential: false,
  });
  const onOpenSettings = jest.fn();
  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={onOpenSettings} />,
    );
  });
  const rendered = JSON.stringify(screen.toJSON());
  expect(rendered).toContain('PocketRun 标志');
  expect(rendered).toContain('尚未配置 AI 模型');
  const btn = screen.root.find(node => node.props.accessibilityLabel === '前往模型设置');
  await ReactTestRenderer.act(async () => {
    btn.props.onPress();
  });
  expect(onOpenSettings).toHaveBeenCalledTimes(1);
  await ReactTestRenderer.act(async () => screen.unmount());

  // When both model & virtual display are ready, reminder disappears cleanly.
  mockHost.getHostReadiness.mockResolvedValueOnce({
    packageUid: 10150,
    linuxReady: true,
    rootfsGeneration: 'v1',
    displayReady: true,
    displayEpoch: '3',
    displayId: 2,
  });
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={onOpenSettings} />,
    );
  });
  const cleanJson = JSON.stringify(screen.toJSON());
  expect(cleanJson).not.toContain('尚未配置 AI 模型');
  expect(cleanJson).not.toContain('开启「手机分身」');
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('sends user prompt with memory toggle and renders floating confirmation card', async () => {
  const convId = 'conv_00000000000000000000000000000001';
  const waitingRuntime: ChatRuntimeState = {
    ...idleRuntime,
    phase: 'waiting_approval',
    conversationId: convId,
    taskId: 'task-1',
    pendingNonce: '1_nonce123456789012',
    pendingHash: 'abcdef',
    pendingTool: 'workspace.write_file',
    pendingTarget: '写入私有工作区文件 summary.md（24 字节） · UID 10150',
    pendingArgs: 'path=summary.md · content=items=2',
    activeToolsJson: JSON.stringify([
      { tool: 'workspace.list_files', status: 'succeeded', summary: '共 1 个文件' },
    ]),
  };

  mockHost.sendChatMessage.mockResolvedValueOnce(waitingRuntime);
  mockHost.listConversations.mockResolvedValue({
    conversationsJson: JSON.stringify([
      {
        id: convId,
        title: '帮我写一份摘要',
        createdAtMillis: 1000,
        updatedAtMillis: 1000,
        messageCount: 1,
        lastPreview: '帮我写一份摘要',
      },
    ]),
  });
  mockHost.getConversation.mockResolvedValue({
    id: convId,
    title: '帮我写一份摘要',
    createdAtMillis: 1000,
    updatedAtMillis: 1000,
    messagesJson: JSON.stringify([
      {
        id: 'msg_00000000000000000000000000000001',
        role: 'user',
        text: '帮我写一份摘要',
        timestampMillis: 1000,
        tools: [],
        outputTokens: 0,
      },
    ]),
  });
  mockHost.getChatRuntimeState.mockResolvedValueOnce(idleRuntime);
  mockHost.getChatRuntimeState.mockResolvedValue(waitingRuntime);
  mockHost.decideFromAppUi.mockResolvedValue({} as never);

  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} />,
    );
  });

  const memSwitch = screen.root.find(
    node => node.props.accessibilityLabel === '切换是否携带偏好记忆',
  );
  await ReactTestRenderer.act(async () => {
    memSwitch.props.onPress();
  });

  const input = screen.root.find(node => node.props.accessibilityLabel === '对话输入框');
  await ReactTestRenderer.act(async () => {
    input.props.onChangeText('帮我写一份摘要');
  });

  const sendBtn = screen.root.find(node => node.props.accessibilityLabel === '发送消息');
  await ReactTestRenderer.act(async () => {
    await sendBtn.props.onPress();
  });

  expect(mockHost.sendChatMessage).toHaveBeenCalledWith(convId, '帮我写一份摘要', true);
  const rendered = JSON.stringify(screen.toJSON());
  expect(rendered).toContain('等待确认');
  expect(rendered).toContain('写入文件');
  expect(rendered).not.toContain('UID 10150');

  const approveBtn = screen.root.find(node => node.props.accessibilityLabel === '允许工具执行');
  await ReactTestRenderer.act(async () => {
    await approveBtn.props.onPress();
  });
  expect(mockHost.decideFromAppUi).toHaveBeenCalledWith('1_nonce123456789012', 'approve');
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('opens Interactive Virtual Display Sheet from top pill, captures live frame, and supports key/text takeover', async () => {
  mockHost.getHostReadiness.mockResolvedValueOnce({
    packageUid: 10150,
    linuxReady: true,
    rootfsGeneration: 'v1',
    displayReady: true,
    displayEpoch: '5',
    displayId: 37,
  });
  mockAdb.captureScreenshot.mockResolvedValue({
    displayId: 37,
    width: 720,
    height: 1280,
    frameTimestampNanos: '12345',
    uri: 'file:///cache/vd-live.jpg',
  });

  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} onOpenLab={jest.fn()} />,
    );
  });

  const vdPill = screen.root.find(
    node => node.props.accessibilityLabel === '打开手机分身实时画面',
  );
  await ReactTestRenderer.act(async () => {
    await vdPill.props.onPress();
  });

  expect(mockAdb.captureScreenshot).toHaveBeenCalledWith(37);
  const preview = screen.root.find(node => node.props.accessibilityLabel === '虚拟屏大屏实时画面');
  expect(preview.props.source).toEqual({ uri: 'file:///cache/vd-live.jpg' });

  // Interactive takeover: Back key + UTF-8 text injection
  const backBtn = screen.root.find(node => node.props.accessibilityLabel === '手机分身返回');
  await ReactTestRenderer.act(async () => {
    const p = backBtn.props.onPress();
    await jest.advanceTimersByTimeAsync(300);
    await p;
  });
  expect(mockAdb.injectAppKey).toHaveBeenCalledWith(37, 'BACK');

  const toggleInputBtn = screen.root.find(
    node => node.props.accessibilityLabel === '切换手机分身文字输入栏',
  );
  await ReactTestRenderer.act(async () => {
    toggleInputBtn.props.onPress();
  });
  const textBox = screen.root.find(node => node.props.accessibilityLabel === '向手机分身输入文字');
  await ReactTestRenderer.act(async () => {
    textBox.props.onChangeText('QQ');
  });
  const sendTextBtn = screen.root.find(
    node => node.props.accessibilityLabel === '发送文字到手机分身',
  );
  await ReactTestRenderer.act(async () => {
    const p = sendTextBtn.props.onPress();
    await jest.advanceTimersByTimeAsync(300);
    await p;
  });
  expect(mockAdb.injectAppText).toHaveBeenCalledWith(37, 'QQ');
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('supports zero-port wireless discovery and auto-submits pairing when 6-digit code is entered', async () => {
  mockAdb.getDiscoveryStatus.mockResolvedValue({
    discovering: true,
    pairingServiceActive: false,
    pairingHost: '100.81.118.32',
    pairingPort: 41521,
    connectHost: '100.81.118.32',
    connectPort: 37315,
    pairingState: 'pairing_found',
    pairingMessage: '已检测到配对窗口',
    notificationPermissionGranted: true,
  });
  mockAdb.getBackendStatus.mockResolvedValue({ running: false, uid: -1, pid: -1, reply: '' });
  mockAdb.getStatus.mockResolvedValue({ connected: false, busy: false, port: 0, uid: -1 });
  mockAdb.pairAuto.mockResolvedValue(undefined);
  mockAdb.connectAuto.mockResolvedValue(2000);
  mockAdb.startBackend.mockResolvedValue({ running: true, uid: 2000, pid: 99, reply: 'ok' });
  mockAdb.createDemoDisplay.mockResolvedValue({ active: true, displayId: 5 });
  mockHost.openWirelessDebuggingSettings.mockResolvedValue(true);

  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} onOpenLab={jest.fn()} />,
    );
  });

  const adbGuideBtn = screen.root.find(node => node.props.accessibilityLabel === '提示条开启手机分身');
  await ReactTestRenderer.act(async () => {
    adbGuideBtn.props.onPress();
  });

  expect(mockAdb.startDiscovery).toHaveBeenCalled();
  const sheetText = JSON.stringify(screen.toJSON());
  expect(sheetText).toContain('开启手机分身');
  expect(sheetText).toContain('已检测到配对窗口');

  const settingsBtn = screen.root.find(
    node => node.props.accessibilityLabel === '打开系统无线调试设置',
  );
  await ReactTestRenderer.act(async () => {
    await settingsBtn.props.onPress();
  });
  expect(mockHost.openWirelessDebuggingSettings).toHaveBeenCalledTimes(1);

  const codeInput = screen.root.find(node => node.props.accessibilityLabel === '自动配对 6 位配对码');
  await ReactTestRenderer.act(async () => {
    codeInput.props.onChangeText('151377');
    await Promise.resolve();
  });
  expect(mockAdb.pairAuto).toHaveBeenCalledWith('151377');
  expect(mockAdb.connectAuto).toHaveBeenCalledTimes(1);
  expect(mockAdb.startBackend).toHaveBeenCalledTimes(1);
  expect(mockAdb.createDemoDisplay).toHaveBeenCalledTimes(1);
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('auto-prepares Linux on startup and does not leak stale conversation errors to New Chat', async () => {
  const convId = 'conv_00000000000000000000000000000009';
  mockHost.getHostReadiness.mockResolvedValueOnce({
    packageUid: 10150,
    linuxReady: false,
    rootfsGeneration: null,
    displayReady: false,
    displayEpoch: null,
    displayId: null,
  });
  mockHost.listConversations.mockResolvedValueOnce({
    conversationsJson: JSON.stringify([
      {
        id: convId,
        title: '旧会话',
        createdAtMillis: 1000,
        updatedAtMillis: 1000,
        messageCount: 1,
        lastPreview: '旧会话',
      },
    ]),
  });
  mockHost.getConversation.mockResolvedValueOnce({
    id: convId,
    title: '旧会话',
    createdAtMillis: 1000,
    updatedAtMillis: 1000,
    messagesJson: JSON.stringify([
      { id: 'm1', role: 'user', text: '旧消息', timestampMillis: 1000, tools: [], outputTokens: 0 },
    ]),
  });
  mockHost.getChatRuntimeState.mockResolvedValue({
    ...idleRuntime,
    phase: 'failed',
    conversationId: convId,
    errorMessage: '工具审批已超时，请重新发送需求。',
  });

  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} />,
    );
  });

  expect(mockHost.prepareHost).toHaveBeenCalledTimes(1);
  const activeChatJson = JSON.stringify(screen.toJSON());
  expect(activeChatJson).toContain('工具审批已超时，请重新发送需求。');
  expect(activeChatJson).toContain('开启手机分身，AI 后台操控应用');

  const newChatBtn = screen.root.find(node => node.props.accessibilityLabel === '新建对话');
  await ReactTestRenderer.act(async () => {
    newChatBtn.props.onPress();
  });
  expect(JSON.stringify(screen.toJSON())).not.toContain('工具审批已超时');
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('renders collapsed tool summary, artifact card, hides token count by default, and copies reply', async () => {
  const convId = 'conv_00000000000000000000000000000003';
  mockHost.listConversations.mockResolvedValueOnce({
    conversationsJson: JSON.stringify([
      {
        id: convId,
        title: '读取 items.csv',
        createdAtMillis: 3000,
        updatedAtMillis: 3000,
        messageCount: 2,
        lastPreview: '已完成汇总',
      },
    ]),
  });
  mockHost.getConversation.mockResolvedValueOnce({
    id: convId,
    title: '读取 items.csv',
    createdAtMillis: 3000,
    updatedAtMillis: 3000,
    messagesJson: JSON.stringify([
      {
        id: 'm1',
        role: 'user',
        text: '读取 items.csv 并写入 summary.md',
        timestampMillis: 3000,
        tools: [],
        outputTokens: 0,
      },
      {
        id: 'm2',
        role: 'assistant',
        text: '已完成汇总。',
        timestampMillis: 3100,
        tools: [
          { tool: 'workspace.read_file', status: 'succeeded', summary: '已读取 items.csv（31 B）' },
          { tool: 'workspace.write_file', status: 'succeeded', summary: '已创建 summary.md（212 B）' },
        ],
        outputTokens: 403,
      },
    ]),
  });
  mockHost.copyToClipboard.mockResolvedValueOnce(true);

  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} onOpenFiles={jest.fn()} />,
    );
  });

  const rendered = JSON.stringify(screen.toJSON());
  expect(rendered).toContain('已完成');
  expect(rendered).toContain('summary.md');
  expect(rendered).not.toContain('403 tokens');

  const copyBtn = screen.root.find(node => node.props.accessibilityLabel === '复制回复全文');
  await ReactTestRenderer.act(async () => {
    await copyBtn.props.onPress();
  });
  expect(mockHost.copyToClipboard).toHaveBeenCalledWith('已完成汇总。');
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('switches saved AI model profile in one tap from top bar popover', async () => {
  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} />,
    );
  });

  const modelPill = screen.root.find(
    node => node.props.accessibilityLabel === '切换模型或打开设置',
  );
  await ReactTestRenderer.act(async () => {
    modelPill.props.onPress();
  });

  const switcherJson = JSON.stringify(screen.toJSON());
  expect(switcherJson).toContain('切换 AI 模型');
  expect(switcherJson).toContain('智谱免费');

  const zhipuOpt = screen.root.find(
    node => node.props.accessibilityLabel === '切换模型：智谱免费',
  );
  await ReactTestRenderer.act(async () => {
    await zhipuOpt.props.onPress();
  });

  expect(mockHost.activateModelProfile).toHaveBeenCalledWith('zhipu-flash');
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('switches chat permission mode via floating popover and persists turbo mode', async () => {
  mockHost.getChatApprovalMode.mockResolvedValueOnce('ask_sensitive');
  mockHost.setChatApprovalMode.mockResolvedValueOnce('turbo');

  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} />,
    );
  });

  expect(JSON.stringify(screen.toJSON())).toContain('默认');
  const modeChip = screen.root.find(node => node.props.accessibilityLabel === '切换对话权限模式');
  await ReactTestRenderer.act(async () => {
    modeChip.props.onPress();
  });

  const menuJson = JSON.stringify(screen.toJSON());
  expect(menuJson).toContain('当前对话权限');
  expect(menuJson).toContain('默认允许全部权限');

  const turboOpt = screen.root.find(node => node.props.accessibilityLabel === '切换权限模式：极速');
  await ReactTestRenderer.act(async () => {
    await turboOpt.props.onPress();
  });

  expect(mockHost.setChatApprovalMode).toHaveBeenCalledWith('turbo');
  expect(JSON.stringify(screen.toJSON())).toContain('极速');
  await ReactTestRenderer.act(async () => screen.unmount());
});

test('atomically swaps streaming reply into persisted message without unmounting reply first', async () => {
  const convId = 'conv_00000000000000000000000000000077';
  const streamingRuntime: ChatRuntimeState = {
    ...idleRuntime,
    phase: 'streaming',
    conversationId: convId,
    taskId: 'task-77',
    streamingText: '正在生成的长段落内容 A',
  };
  const completedRuntime: ChatRuntimeState = {
    ...idleRuntime,
    phase: 'completed',
    conversationId: convId,
    taskId: 'task-77',
    streamingText: '',
    outputTokens: 128,
  };

  mockHost.sendChatMessage.mockResolvedValueOnce(streamingRuntime);
  mockHost.getConversation.mockResolvedValueOnce({
    id: convId,
    title: '写一篇总结',
    createdAtMillis: 1000,
    updatedAtMillis: 1000,
    messagesJson: JSON.stringify([
      { id: 'm1', role: 'user', text: '写一篇总结', timestampMillis: 1000, tools: [], outputTokens: 0 },
    ]),
  });

  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <ChatScreen colors={colors} onOpenSettings={jest.fn()} />,
    );
  });

  const input = screen.root.find(node => node.props.accessibilityLabel === '对话输入框');
  await ReactTestRenderer.act(async () => {
    input.props.onChangeText('写一篇总结');
  });
  const sendBtn = screen.root.find(node => node.props.accessibilityLabel === '发送消息');
  await ReactTestRenderer.act(async () => {
    await sendBtn.props.onPress();
  });

  expect(JSON.stringify(screen.toJSON())).toContain('正在生成的长段落内容 A');

  // Delay getConversation resolution when completion arrives and verify streaming text stays mounted until resolved.
  let resolveFinalDetail!: (val: {
    id: string;
    title: string;
    createdAtMillis: number;
    updatedAtMillis: number;
    messagesJson: string;
  }) => void;
  mockHost.getConversation.mockImplementationOnce(
    () =>
      new Promise(resolve => {
        resolveFinalDetail = resolve;
      }),
  );
  mockHost.getChatRuntimeState.mockResolvedValue(completedRuntime);

  await ReactTestRenderer.act(async () => {
    jest.advanceTimersByTime(80);
    await Promise.resolve();
  });

  // While getConversation is still in-flight, streaming reply MUST remain mounted (no height collapse!).
  expect(JSON.stringify(screen.toJSON())).toContain('正在生成的长段落内容 A');

  await ReactTestRenderer.act(async () => {
    resolveFinalDetail({
      id: convId,
      title: '写一篇总结',
      createdAtMillis: 1000,
      updatedAtMillis: 2000,
      messagesJson: JSON.stringify([
        { id: 'm1', role: 'user', text: '写一篇总结', timestampMillis: 1000, tools: [], outputTokens: 0 },
        {
          id: 'm2',
          role: 'assistant',
          text: '最终持久化的完整长段落内容 B',
          timestampMillis: 2000,
          tools: [],
          outputTokens: 128,
        },
      ]),
    });
    await Promise.resolve();
  });

  const finalJson = JSON.stringify(screen.toJSON());
  expect(finalJson).toContain('最终持久化的完整长段落内容 B');
  expect(finalJson).not.toContain('正在生成的长段落内容 A');
  await ReactTestRenderer.act(async () => screen.unmount());
});
