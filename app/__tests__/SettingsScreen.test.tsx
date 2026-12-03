import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import type { ThemeColors } from '../ChatScreen';
import SettingsScreen from '../SettingsScreen';
import NativeTaskHost from '../specs/NativePocketRunTaskHost';

jest.mock('../specs/NativePocketRunTaskHost', () => ({
  __esModule: true,
  default: {
    getModelConfiguration: jest.fn(),
    listModelProfiles: jest.fn(),
    saveModelProfile: jest.fn(),
    activateModelProfile: jest.fn(),
    deleteModelProfile: jest.fn(),
    setDeveloperMode: jest.fn(),
    getHostReadiness: jest.fn(),
    listWorkspaceFiles: jest.fn(),
    getMemorySnapshot: jest.fn(),
    addMemoryNote: jest.fn(),
    deleteMemoryNote: jest.fn(),
    resetCorruptedConversationStore: jest.fn(),
  },
}));

jest.mock('../specs/NativePocketRunWorkspace', () => ({
  __esModule: true,
  default: {
    prepareWorkspace: jest.fn(),
  },
}));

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
  jest.clearAllMocks();
  mockHost.getModelConfiguration.mockResolvedValue({
    endpoint: 'https://open.bigmodel.cn/api/paas/v4',
    model: 'glm-4-flash-250414',
    protocol: 'openai',
    hasCredential: true,
  });
  mockHost.listModelProfiles.mockResolvedValue(
    JSON.stringify([
      {
        id: 'zhipu-flash',
        name: '智谱免费',
        endpoint: 'https://open.bigmodel.cn/api/paas/v4',
        model: 'glm-4-flash-250414',
        protocol: 'openai',
        active: true,
      },
      {
        id: 'deepseek',
        name: 'DeepSeek',
        endpoint: 'https://api.deepseek.com/v1',
        model: 'deepseek-chat',
        protocol: 'openai',
        active: false,
      },
    ]),
  );
  mockHost.getHostReadiness.mockResolvedValue({
    packageUid: 10200,
    linuxReady: true,
    rootfsGeneration: 'v1',
    displayReady: true,
    displayEpoch: '1',
    displayId: 2,
  });
  mockHost.listWorkspaceFiles.mockResolvedValue('[]');
  mockHost.getMemorySnapshot.mockResolvedValue({
    revision: 'r1',
    notesJson: '[]',
    maxNotes: 8,
    maxNoteBytes: 256,
    maxSelected: 4,
    maxSelectedBytes: 2048,
  });
  mockHost.setDeveloperMode.mockResolvedValue(true);
  mockHost.activateModelProfile.mockResolvedValue({
    endpoint: 'https://api.deepseek.com/v1',
    model: 'deepseek-chat',
    protocol: 'openai',
    hasCredential: true,
  });
});

test('hides Developer Options by default and unlocks Developer Mode after 5 taps on version', async () => {
  const onDevChange = jest.fn();
  const onOpenLab = jest.fn();
  let screen!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    screen = ReactTestRenderer.create(
      <SettingsScreen
        colors={colors}
        developerMode={false}
        onDeveloperModeChange={onDevChange}
        onOpenFiles={jest.fn()}
        onOpenWireless={jest.fn()}
        onOpenLab={onOpenLab}
      />,
    );
  });

  const initialJson = JSON.stringify(screen.toJSON());
  expect(initialJson).not.toContain('开发者实验室');
  expect(initialJson).not.toContain('初始化演示 CSV');
  expect(initialJson).toContain('已保存的 AI 模型');
  expect(initialJson).toContain('DeepSeek');
  expect(initialJson).toContain('添加其他 AI 模型');
  expect(initialJson).not.toContain('保存并启用');

  // Expanding the collapsed add-model form reveals presets & save button
  const addToggle = screen.root.find(
    node => node.props.accessibilityLabel === '添加或更新 AI 模型',
  );
  await ReactTestRenderer.act(async () => {
    addToggle.props.onPress();
  });
  const expandedJson = JSON.stringify(screen.toJSON());
  expect(expandedJson).toContain('保存并启用');
  expect(expandedJson).toContain('通义 Qwen 3.8');
  await ReactTestRenderer.act(async () => {
    addToggle.props.onPress();
  });

  // Switch saved model in one tap
  const deepseekBtn = screen.root.find(
    node => node.props.accessibilityLabel === '切换使用模型 DeepSeek',
  );
  await ReactTestRenderer.act(async () => {
    await deepseekBtn.props.onPress();
  });
  expect(mockHost.activateModelProfile).toHaveBeenCalledWith('deepseek');

  // Tap version 5 times to unlock Developer Mode
  const versionBtn = screen.root.find(
    node => node.props.accessibilityLabel === 'PocketRun 版本号',
  );
  for (let i = 0; i < 5; i++) {
    await ReactTestRenderer.act(async () => {
      await versionBtn.props.onPress();
    });
  }
  expect(mockHost.setDeveloperMode).toHaveBeenCalledWith(true);
  expect(onDevChange).toHaveBeenCalledWith(true);

  // When rendered with developerMode=true, Developer Lab appears
  await ReactTestRenderer.act(async () => {
    screen.update(
      <SettingsScreen
        colors={colors}
        developerMode={true}
        onDeveloperModeChange={onDevChange}
        onOpenFiles={jest.fn()}
        onOpenWireless={jest.fn()}
        onOpenLab={onOpenLab}
      />,
    );
  });
  expect(JSON.stringify(screen.toJSON())).toContain('开发者实验室（第 1–13 章）');
  await ReactTestRenderer.act(async () => screen.unmount());
});
