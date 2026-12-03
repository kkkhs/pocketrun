import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import App from '../App';
import NativePocketRunDevice, {
  type DeviceInfo,
} from '../specs/NativePocketRunDevice';

jest.mock(
  'react-native-safe-area-context',
  () => require('react-native-safe-area-context/jest/mock').default,
);
jest.mock('../ChatScreen', () => 'ChatScreen');
jest.mock('../OnboardingScreen', () => 'OnboardingScreen');
jest.mock('../WorkspaceFilesScreen', () => 'WorkspaceFilesScreen');
jest.mock('../SettingsScreen', () => 'SettingsScreen');
jest.mock('../AdbPanel', () => 'AdbPanel');
jest.mock('../BackendPanel', () => 'BackendPanel');
jest.mock('../DisplayPanel', () => 'DisplayPanel');
jest.mock('../WorkspacePanel', () => 'WorkspacePanel');
jest.mock('../LinuxPanel', () => 'LinuxPanel');
jest.mock('../PtyPanel', () => 'PtyPanel');
jest.mock('../TaskHostPanel', () => 'TaskHostPanel');
jest.mock('../SingleTaskPanel', () => 'SingleTaskPanel');
jest.mock('../AgentLoopPanel', () => 'AgentLoopPanel');
jest.mock('../MemoryPanel', () => 'MemoryPanel');
jest.mock('../CompleteTaskPanel', () => 'CompleteTaskPanel');
jest.mock('../specs/NativePocketRunDevice', () => ({
  __esModule: true,
  default: { getDeviceInfo: jest.fn() },
}));

const readInfo = NativePocketRunDevice!.getDeviceInfo as jest.MockedFunction<
  NonNullable<typeof NativePocketRunDevice>['getDeviceInfo']
>;
const device: DeviceInfo = {
  androidVersion: '16',
  apiLevel: 36,
  supportedAbis: ['arm64-v8a'],
  appUid: 10123,
};
let screen: ReactTestRenderer.ReactTestRenderer;

const chatHost = () =>
  screen.root.find(node => (node.type as unknown) === 'ChatScreen');

const backButton = () =>
  screen.root.find(
    node =>
      node.props.accessibilityLabel === '返回对话' &&
      typeof node.props.onPress === 'function',
  );

const button = () =>
  screen.root.find(
    node =>
      node.props.accessibilityLabel === '检查设备' &&
      typeof node.props.onPress === 'function',
  );

async function openLabScreen() {
  // Developer Lab is hidden by default until developerMode is enabled from Settings.
  await ReactTestRenderer.act(() => {
    chatHost().props.onOpenSettings();
  });
  const settings = screen.root.find(node => (node.type as unknown) === 'SettingsScreen');
  await ReactTestRenderer.act(() => {
    settings.props.onDeveloperModeChange(true);
    settings.props.onOpenLab();
  });
}

beforeEach(async () => {
  readInfo.mockReset();
  await ReactTestRenderer.act(() => {
    screen = ReactTestRenderer.create(<App />);
  });
});

afterEach(async () => {
  await ReactTestRenderer.act(() => screen.unmount());
});

test('launches into full-screen Chat shell by default, hides Lab until developer mode unlocks, and navigates subpages', async () => {
  expect(JSON.stringify(screen.toJSON())).toContain('ChatScreen');
  expect(chatHost().props.developerMode).toBe(false);
  expect(chatHost().props.onOpenLab).toBeUndefined();

  await ReactTestRenderer.act(() => {
    chatHost().props.onOpenFiles();
  });
  expect(JSON.stringify(screen.toJSON())).toContain('WorkspaceFilesScreen');
  await ReactTestRenderer.act(() => {
    backButton().props.onPress();
  });
  expect(JSON.stringify(screen.toJSON())).toContain('ChatScreen');

  await ReactTestRenderer.act(() => {
    chatHost().props.onOpenSettings();
  });
  expect(JSON.stringify(screen.toJSON())).toContain('SettingsScreen');
  await ReactTestRenderer.act(() => {
    backButton().props.onPress();
  });

  await openLabScreen();
  expect(chatHost().props.developerMode).toBe(true);
  expect(JSON.stringify(screen.toJSON())).toContain('检查设备');
});

test('keeps ChatScreen mounted across subpage switches and routes Settings wireless action back to Chat', async () => {
  await ReactTestRenderer.act(() => {
    chatHost().props.onOpenSettings();
  });
  const settings = screen.root.find(node => (node.type as unknown) === 'SettingsScreen');
  expect(chatHost().props.isVisible).toBe(false);
  expect(chatHost().props.openWirelessSignal).toBe(0);

  await ReactTestRenderer.act(() => {
    settings.props.onOpenWireless();
  });
  expect(chatHost().props.isVisible).toBe(true);
  expect(chatHost().props.openWirelessSignal).toBe(1);
});

test('disables the button while reading and displays the native result in Lab screen', async () => {
  await openLabScreen();
  let finish!: (value: DeviceInfo) => void;
  readInfo.mockImplementationOnce(
    () =>
      new Promise(resolve => {
        finish = resolve;
      }),
  );

  await ReactTestRenderer.act(() => {
    button().props.onPress();
  });
  expect(readInfo).toHaveBeenCalledTimes(1);
  expect(button().props.disabled).toBe(true);

  await ReactTestRenderer.act(async () => finish(device));
  const output = JSON.stringify(screen.toJSON());
  expect(output).toContain('arm64-v8a');
  expect(output).toContain('10123');
  expect(output).toContain('API Level');
  expect(button().props.disabled).toBe(false);
});

test('shows a native error and allows retry in Lab screen', async () => {
  await openLabScreen();
  readInfo.mockRejectedValueOnce(new Error('设备信息读取失败'));
  await ReactTestRenderer.act(async () => {
    await button().props.onPress();
  });
  expect(JSON.stringify(screen.toJSON())).toContain('设备信息读取失败');
  expect(button().props.disabled).toBe(false);

  readInfo.mockResolvedValueOnce(device);
  await ReactTestRenderer.act(async () => {
    await button().props.onPress();
  });
  expect(JSON.stringify(screen.toJSON())).not.toContain('设备信息读取失败');
  expect(JSON.stringify(screen.toJSON())).toContain('10123');
});

test('reports a missing native module without crashing the Lab screen', async () => {
  await openLabScreen();
  const bridge = jest.requireMock('../specs/NativePocketRunDevice');
  const original = bridge.default;
  bridge.default = null;
  try {
    await ReactTestRenderer.act(async () => {
      await button().props.onPress();
    });
    expect(JSON.stringify(screen.toJSON())).toContain('原生模块未注册');
    expect(button().props.disabled).toBe(false);
  } finally {
    bridge.default = original;
  }
});
