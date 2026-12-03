import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import type { ThemeColors } from '../ChatScreen';
import OnboardingScreen from '../OnboardingScreen';
import NativeAdb from '../specs/NativePocketRunAdb';
import NativeTaskHost from '../specs/NativePocketRunTaskHost';

jest.mock('../specs/NativePocketRunAdb', () => ({
  __esModule: true,
  default: {
    startDiscovery: jest.fn(),
    stopDiscovery: jest.fn(),
    getDiscoveryStatus: jest.fn(),
    startPairingNotification: jest.fn(),
    pairAuto: jest.fn(),
    connectAuto: jest.fn(),
    getStatus: jest.fn(),
    getBackendStatus: jest.fn(),
    startBackend: jest.fn(),
    createDemoDisplay: jest.fn(),
  },
}));

jest.mock('../specs/NativePocketRunTaskHost', () => ({
  __esModule: true,
  default: {
    getModelConfiguration: jest.fn(),
    getHostReadiness: jest.fn(),
    saveModelProfile: jest.fn(),
    saveModelConfigurationWithProtocol: jest.fn(),
    openWirelessDebuggingSettings: jest.fn(),
  },
}));

const mockAdb = NativeAdb as jest.Mocked<NonNullable<typeof NativeAdb>>;
const mockHost = NativeTaskHost as jest.Mocked<NonNullable<typeof NativeTaskHost>>;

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

beforeEach(() => {
  jest.useFakeTimers();
  jest.clearAllMocks();
  mockHost.getModelConfiguration.mockResolvedValue({
    endpoint: 'https://api.anthropic.com',
    model: 'claude-opus-5-5',
    hasCredential: false,
  });
  mockHost.getHostReadiness.mockResolvedValue({
    packageUid: 10277,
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
    pairingHost: '100.81.119.12',
    pairingPort: 40989,
    connectHost: '100.81.119.12',
    connectPort: 33443,
    pairingState: 'pairing_found',
    pairingMessage: '已自动发现本机配对端口 40989',
    notificationPermissionGranted: true,
  });
});

afterEach(() => {
  jest.useRealTimers();
});

test('walks through full-screen Welcome -> Model Setup -> Phone Twin Pairing -> Enter App', async () => {
  mockHost.saveModelProfile.mockResolvedValueOnce('[]');
  mockHost.getModelConfiguration
    .mockResolvedValueOnce({
      endpoint: 'https://api.anthropic.com',
      model: 'claude-opus-5-5',
      hasCredential: false,
    })
    .mockResolvedValueOnce({
      endpoint: 'https://open.bigmodel.cn/api/paas/v4',
      model: 'glm-4-flash-250414',
      protocol: 'openai',
      hasCredential: true,
    });
  mockAdb.getBackendStatus.mockResolvedValueOnce({ running: false, uid: -1, pid: -1, reply: '' });
  mockAdb.getStatus.mockResolvedValueOnce({ connected: false, busy: false, port: 0, uid: -1 });
  mockAdb.connectAuto.mockResolvedValueOnce(2000);
  mockAdb.startBackend.mockResolvedValueOnce({ running: true, uid: 2000, pid: 123, reply: 'ok' });
  mockAdb.createDemoDisplay.mockResolvedValueOnce({ active: true, displayId: 3 });

  const onFinish = jest.fn();
  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <OnboardingScreen colors={colors} onFinish={onFinish} />,
    );
  });

  // Stage 0: Welcome (consumer-grade copy, zero Linux/ADB jargon)
  const welcomeJson = JSON.stringify(screen.toJSON());
  expect(welcomeJson).toContain('你好，PocketRun');
  expect(welcomeJson).not.toContain('Linux');
  const startBtn = screen.root.find(node => node.props.accessibilityLabel === '开始新手配置');
  await ReactTestRenderer.act(async () => {
    startBtn.props.onPress();
  });

  // Stage 1: Model Setup (defaults to 智谱免费 glm-4-flash-250414)
  expect(JSON.stringify(screen.toJSON())).toContain('第 1 / 2 步');
  const keyInput = screen.root.find(node => node.props.accessibilityLabel === '引导模型 API Key');
  await ReactTestRenderer.act(async () => {
    keyInput.props.onChangeText('zhipu-free-key-12345678');
  });
  const saveBtn = screen.root.find(node => node.props.accessibilityLabel === '引导保存模型并继续');
  await ReactTestRenderer.act(async () => {
    await saveBtn.props.onPress();
    await Promise.resolve();
  });
  expect(mockHost.saveModelProfile).toHaveBeenCalledWith(
    'zhipu',
    '智谱 GLM',
    'https://open.bigmodel.cn/api/paas/v4',
    'glm-4-flash-250414',
    'zhipu-free-key-12345678',
    'openai',
  );

  // Stage 2: Phone Twin Wireless Setup
  const step2Json = JSON.stringify(screen.toJSON());
  expect(step2Json).toContain('第 2 / 2 步');
  expect(step2Json).toContain('开启手机分身');
  const connectBtn = screen.root.find(node => node.props.accessibilityLabel === '引导一键连接并进入应用');
  await ReactTestRenderer.act(async () => {
    await connectBtn.props.onPress();
  });
  expect(mockAdb.connectAuto).toHaveBeenCalledTimes(1);
  expect(mockAdb.startBackend).toHaveBeenCalledTimes(1);
  expect(mockAdb.createDemoDisplay).toHaveBeenCalledTimes(1);
  expect(onFinish).toHaveBeenCalledTimes(1);

  await ReactTestRenderer.act(async () => screen.unmount());
});

test('auto-submits pairing and connects when 6-digit code is entered in split-screen mode', async () => {
  mockAdb.pairAuto.mockResolvedValueOnce(undefined);
  mockAdb.getBackendStatus.mockResolvedValueOnce({ running: false, uid: -1, pid: -1, reply: '' });
  mockAdb.getStatus.mockResolvedValueOnce({ connected: false, busy: false, port: 0, uid: -1 });
  mockAdb.connectAuto.mockResolvedValueOnce(2000);
  mockAdb.startBackend.mockResolvedValueOnce({ running: true, uid: 2000, pid: 123, reply: 'ok' });
  mockAdb.createDemoDisplay.mockResolvedValueOnce({ active: true, displayId: 4 });

  const onFinish = jest.fn();
  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <OnboardingScreen colors={colors} initialStage="wireless" onFinish={onFinish} />,
    );
  });

  const codeInput = screen.root.find(node => node.props.accessibilityLabel === '引导自动配对码');
  await ReactTestRenderer.act(async () => {
    codeInput.props.onChangeText('915941');
    await Promise.resolve();
  });

  expect(mockAdb.pairAuto).toHaveBeenCalledWith('915941');
  expect(mockAdb.connectAuto).toHaveBeenCalledTimes(1);
  expect(mockAdb.startBackend).toHaveBeenCalledTimes(1);
  expect(mockAdb.createDemoDisplay).toHaveBeenCalledTimes(1);
  expect(mockAdb.startPairingNotification).not.toHaveBeenCalled();
  expect(onFinish).toHaveBeenCalledTimes(1);

  await ReactTestRenderer.act(async () => screen.unmount());
});
