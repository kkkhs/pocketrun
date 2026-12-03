import { useCallback, useEffect, useRef, useState } from 'react';
import {
  Alert,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import type { ThemeColors } from './ChatScreen';
import {
  CheckIcon,
  ChevronIcon,
  FolderIcon,
  InfoIcon,
  MemoryIcon,
  PhoneScreenIcon,
  PlusIcon,
  SlidersIcon,
} from './PocketRunIcons';
import NativeTaskHost, {
  type MemorySnapshot,
  type ModelConfiguration,
  type TaskHostReadiness,
} from './specs/NativePocketRunTaskHost';
import NativeWorkspace from './specs/NativePocketRunWorkspace';

type MemoryItem = { id: string; text: string };
type WorkspaceFileSummary = { path: string; bytes: number };
type ProtocolType = 'anthropic' | 'openai';

export type ModelProfileItem = {
  id: string;
  name: string;
  endpoint: string;
  model: string;
  protocol: string;
  active: boolean;
};

const APP_VERSION = 'v1.0.0';

const PRESETS: ReadonlyArray<{
  id: string;
  label: string;
  name: string;
  protocol: ProtocolType;
  endpoint: string;
  model: string;
}> = [
  {
    id: 'zhipu',
    label: '智谱免费',
    name: '智谱 GLM',
    protocol: 'openai',
    endpoint: 'https://open.bigmodel.cn/api/paas/v4',
    model: 'glm-4-flash-250414',
  },
  {
    id: 'qwen',
    label: '通义 Qwen 3.8',
    name: '通义 Qwen 3.8',
    protocol: 'openai',
    endpoint: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    model: 'qwen3.8-flash',
  },
  {
    id: 'qwen_max',
    label: 'Qwen 3.8 Max',
    name: '通义 Qwen 3.8 Max',
    protocol: 'openai',
    endpoint: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    model: 'qwen3.8-max',
  },
  {
    id: 'modelscope',
    label: '魔搭免费',
    name: '魔搭社区',
    protocol: 'openai',
    endpoint: 'https://api-inference.modelscope.cn/v1',
    model: 'Qwen/Qwen2.5-72B-Instruct',
  },
  {
    id: 'deepseek',
    label: 'DeepSeek',
    name: 'DeepSeek',
    protocol: 'openai',
    endpoint: 'https://api.deepseek.com/v1',
    model: 'deepseek-chat',
  },
  {
    id: 'siliconflow',
    label: '硅基流动',
    name: '硅基流动',
    protocol: 'openai',
    endpoint: 'https://api.siliconflow.cn/v1',
    model: 'Qwen/Qwen2.5-7B-Instruct',
  },
  {
    id: 'doubao',
    label: '火山豆包',
    name: '火山豆包',
    protocol: 'openai',
    endpoint: 'https://ark.cn-beijing.volces.com/api/v3',
    model: 'doubao-1-5-pro-32k-250115',
  },
  {
    id: 'gemini',
    label: 'Gemini',
    name: 'Gemini',
    protocol: 'openai',
    endpoint: 'https://generativelanguage.googleapis.com/v1beta/openai',
    model: 'gemini-2.5-flash',
  },
  {
    id: 'openai',
    label: 'OpenAI',
    name: 'OpenAI',
    protocol: 'openai',
    endpoint: 'https://api.openai.com/v1',
    model: 'gpt-4o-mini',
  },
  {
    id: 'anthropic',
    label: 'Claude',
    name: 'Claude',
    protocol: 'anthropic',
    endpoint: 'https://api.anthropic.com',
    model: 'claude-opus-5-5',
  },
  ...(__DEV__
    ? [
        {
          id: 'local_debug',
          label: '本地 Debug',
          name: '本地 Debug',
          protocol: 'anthropic' as ProtocolType,
          endpoint: 'http://127.0.0.1:8790',
          model: 'claude-doubao-seed-2-1-turbo',
        },
      ]
    : []),
];

function parseProfiles(raw: string | null): ModelProfileItem[] {
  if (!raw) return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as ModelProfileItem[]) : [];
  } catch {
    return [];
  }
}

export default function SettingsScreen({
  colors,
  developerMode = false,
  onDeveloperModeChange,
  onOpenLab,
  onOpenFiles,
  onOpenWireless,
  onOpenOnboarding,
}: {
  colors: ThemeColors;
  developerMode?: boolean;
  onDeveloperModeChange?: (enabled: boolean) => void;
  onOpenLab: () => void;
  onOpenFiles?: () => void;
  onOpenWireless?: () => void;
  onOpenOnboarding?: () => void;
}) {
  const [config, setConfig] = useState<ModelConfiguration | null>(null);
  const [profiles, setProfiles] = useState<ModelProfileItem[]>([]);
  const [editingId, setEditingId] = useState('zhipu');
  const [profileName, setProfileName] = useState('智谱 GLM');
  const [protocol, setProtocol] = useState<ProtocolType>('openai');
  const [endpoint, setEndpoint] = useState('https://open.bigmodel.cn/api/paas/v4');
  const [model, setModel] = useState('glm-4-flash-250414');
  const [apiKey, setApiKey] = useState('');
  const [addFormOpen, setAddFormOpen] = useState(false);
  const [showAdvanced, setShowAdvanced] = useState(false);
  const [readiness, setReadiness] = useState<TaskHostReadiness | null>(null);
  const [files, setFiles] = useState<WorkspaceFileSummary[]>([]);
  const [memory, setMemory] = useState<MemorySnapshot | null>(null);
  const [notes, setNotes] = useState<MemoryItem[]>([]);
  const [newNote, setNewNote] = useState('');
  const [memoryOpen, setMemoryOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const versionTapCountRef = useRef(0);
  const versionTapTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const [versionHint, setVersionHint] = useState<string | null>(null);
  const live = useRef(true);

  const groupedBg = colors.groupedBackground ?? colors.background;
  const onlineColor = colors.online ?? '#16A34A';

  const loadAll = useCallback(async () => {
    if (!NativeTaskHost) return;
    try {
      const [cfg, rawProfiles, ready, mem, rawFiles] = await Promise.all([
        NativeTaskHost.getModelConfiguration().catch(() => null),
        NativeTaskHost.listModelProfiles?.().catch(() => null) ?? Promise.resolve(null),
        NativeTaskHost.getHostReadiness().catch(() => null),
        NativeTaskHost.getMemorySnapshot().catch(() => null),
        NativeTaskHost.listWorkspaceFiles().catch(() => '[]'),
      ]);
      if (!live.current) return;
      const list = parseProfiles(rawProfiles);
      setProfiles(list);
      if (cfg) {
        setConfig(cfg);
        const activeProfile = list.find(p => p.active);
        if (activeProfile) {
          setEditingId(activeProfile.id);
          setProfileName(activeProfile.name);
        } else {
          const matchedPreset = PRESETS.find(p => p.endpoint === cfg.endpoint);
          if (matchedPreset) {
            setEditingId(matchedPreset.id);
            setProfileName(matchedPreset.name);
          }
        }
        setProtocol(cfg.protocol === 'openai' ? 'openai' : 'anthropic');
        setEndpoint(cfg.endpoint);
        setModel(cfg.model);
      }
      if (ready) setReadiness(ready);
      if (mem) {
        setMemory(mem);
        try {
          const parsed = JSON.parse(mem.notesJson);
          setNotes(Array.isArray(parsed) ? parsed : []);
        } catch {
          setNotes([]);
        }
      }
      try {
        const parsedFiles = JSON.parse(rawFiles);
        setFiles(Array.isArray(parsedFiles) ? parsedFiles : []);
      } catch {
        setFiles([]);
      }
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '读取设置失败。');
      }
    }
  }, []);

  useEffect(() => {
    live.current = true;
    loadAll();
    return () => {
      live.current = false;
      if (versionTapTimerRef.current) clearTimeout(versionTapTimerRef.current);
    };
  }, [loadAll]);

  async function saveModel() {
    if (!NativeTaskHost || busy) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      if (NativeTaskHost.saveModelProfile) {
        const updatedJson = await NativeTaskHost.saveModelProfile(
          editingId,
          profileName.trim() || model.trim(),
          endpoint.trim(),
          model.trim(),
          apiKey.trim(),
          protocol,
        );
        if (!live.current) return;
        setProfiles(parseProfiles(updatedJson));
        const cfg = await NativeTaskHost.getModelConfiguration();
        if (!live.current) return;
        setConfig(cfg);
      } else {
        const saved = await NativeTaskHost.saveModelConfigurationWithProtocol(
          endpoint.trim(),
          model.trim(),
          apiKey.trim(),
          protocol,
        );
        if (!live.current) return;
        setConfig(saved);
      }
      setApiKey('');
      setAddFormOpen(false);
      setNotice('模型配置已安全保存');
    } catch (failure) {
      if (live.current) {
        setError(
          failure instanceof Error
            ? failure.message
            : '保存失败，请检查地址、模型名和有效的 API Key。',
        );
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  async function handleActivateProfile(item: ModelProfileItem) {
    if (!NativeTaskHost?.activateModelProfile || busy) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const cfg = await NativeTaskHost.activateModelProfile(item.id);
      if (!live.current) return;
      setConfig(cfg);
      setEditingId(item.id);
      setProfileName(item.name);
      setProtocol(cfg.protocol === 'openai' ? 'openai' : 'anthropic');
      setEndpoint(cfg.endpoint);
      setModel(cfg.model);
      setProfiles(prev => prev.map(p => ({ ...p, active: p.id === item.id })));
      setNotice(`已切换至 ${item.name}`);
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '切换模型失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  function confirmDeleteProfile(item: ModelProfileItem) {
    Alert.alert('移除模型配置', `确定移除「${item.name}」的本地凭据吗？`, [
      { text: '取消', style: 'cancel' },
      {
        text: '移除',
        style: 'destructive',
        onPress: async () => {
          if (!NativeTaskHost?.deleteModelProfile) return;
          setBusy(true);
          setError(null);
          try {
            const raw = await NativeTaskHost.deleteModelProfile(item.id);
            if (!live.current) return;
            setProfiles(parseProfiles(raw));
            const cfg = await NativeTaskHost.getModelConfiguration();
            if (live.current) {
              setConfig(cfg);
              setNotice(`已移除 ${item.name}`);
            }
          } catch (failure) {
            if (live.current) {
              setError(failure instanceof Error ? failure.message : '移除配置失败。');
            }
          } finally {
            if (live.current) setBusy(false);
          }
        },
      },
    ]);
  }

  async function prepareWorkspace() {
    if (!NativeWorkspace || busy) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await NativeWorkspace.prepareWorkspace();
      await loadAll();
      if (live.current) setNotice('演示文件 items.csv 已就绪');
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '初始化演示文件失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  async function addMemoryNote() {
    if (!NativeTaskHost || !memory || busy || !newNote.trim()) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await NativeTaskHost.saveMemoryNote(
        memory.revision,
        '',
        newNote.trim(),
      );
      if (!live.current) return;
      setMemory(updated);
      setNotes(JSON.parse(updated.notesJson));
      setNewNote('');
      setNotice('偏好记忆已保存');
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '保存偏好记忆失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  async function deleteMemoryNote(id: string) {
    if (!NativeTaskHost || !memory || busy) return;
    setBusy(true);
    setError(null);
    try {
      const updated = await NativeTaskHost.deleteMemoryNote(memory.revision, id);
      if (!live.current) return;
      setMemory(updated);
      setNotes(JSON.parse(updated.notesJson));
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '删除记忆失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  function confirmResetConversations() {
    Alert.alert('清空所有对话', '确定清除本地保存的全部对话记录吗？此操作不可恢复。', [
      { text: '取消', style: 'cancel' },
      {
        text: '清空',
        style: 'destructive',
        onPress: async () => {
          if (!NativeTaskHost) return;
          try {
            await NativeTaskHost.resetConversations();
            if (live.current) setNotice('对话记录已清空');
          } catch (failure) {
            if (live.current) {
              setError(failure instanceof Error ? failure.message : '清空失败。');
            }
          }
        },
      },
    ]);
  }

  async function handleVersionTap() {
    if (versionTapTimerRef.current) clearTimeout(versionTapTimerRef.current);
    versionTapCountRef.current += 1;
    const count = versionTapCountRef.current;
    versionTapTimerRef.current = setTimeout(() => {
      versionTapCountRef.current = 0;
      if (live.current) setVersionHint(null);
    }, 2200);

    if (count >= 5) {
      versionTapCountRef.current = 0;
      setVersionHint(null);
      const next = !developerMode;
      try {
        await NativeTaskHost?.setDeveloperMode?.(next);
      } catch {
        // Non-fatal in test mocks.
      }
      onDeveloperModeChange?.(next);
    } else if (count >= 3 && !developerMode) {
      setVersionHint(`再点 ${5 - count} 次开启`);
    }
  }

  const editingHasSaved = profiles.some(p => p.id === editingId) || Boolean(config?.hasCredential);
  const visibleFiles = developerMode ? files : files.filter(f => f.path !== 'items.csv');
  const showModelForm = profiles.length === 0 || addFormOpen;

  return (
    <ScrollView
      style={[styles.container, { backgroundColor: groupedBg }]}
      contentContainerStyle={styles.content}
      keyboardShouldPersistTaps="handled"
    >
      {notice ? (
        <View style={[styles.toastBanner, { backgroundColor: colors.accentSoft }]}>
          <Text style={[styles.toastText, { color: colors.accent }]}>{notice}</Text>
        </View>
      ) : null}

      {error ? (
        <View
          accessibilityRole="alert"
          style={[styles.toastBanner, { backgroundColor: colors.dangerSoft ?? colors.surfaceAlt }]}
        >
          <Text style={[styles.toastText, { color: colors.danger }]}>{error}</Text>
        </View>
      ) : null}

      {/* Saved AI Models list (multi-profile 1-tap switching) */}
      {profiles.length > 0 ? (
        <>
          <Text style={[styles.sectionHeader, { color: colors.muted }]}>已保存的 AI 模型</Text>
          <View style={[styles.insetCard, { backgroundColor: colors.surface }]}>
            {profiles.map(item => (
              <View
                key={item.id}
                style={[styles.insetRow, { borderBottomColor: colors.border }]}
              >
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel={`切换使用模型 ${item.name}`}
                  onPress={() => handleActivateProfile(item)}
                  style={styles.profileRowMain}
                >
                  <View style={styles.profileTextCol}>
                    <Text style={[styles.insetTitle, { color: colors.text }]}>{item.name}</Text>
                    <Text numberOfLines={1} style={[styles.profileModelSub, { color: colors.muted }]}>
                      {item.model}
                    </Text>
                  </View>
                  {item.active ? <CheckIcon size={16} color={colors.accent} /> : null}
                </Pressable>
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel={`移除模型 ${item.name}`}
                  onPress={() => confirmDeleteProfile(item)}
                  style={styles.profileDeleteBtn}
                >
                  <Text style={[styles.profileDeleteText, { color: colors.muted }]}>移除</Text>
                </Pressable>
              </View>
            ))}
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="添加或更新 AI 模型"
              onPress={() => setAddFormOpen(v => !v)}
              style={styles.insetRowLast}
            >
              <View style={styles.insetLeft}>
                <PlusIcon size={15} color={colors.accent} />
                <Text style={[styles.insetTitle, { color: colors.accent }]}>
                  {addFormOpen ? '收起模型表单' : '添加其他 AI 模型'}
                </Text>
              </View>
              <ChevronIcon
                size={11}
                color={colors.muted}
                direction={addFormOpen ? 'up' : 'down'}
              />
            </Pressable>
          </View>
        </>
      ) : null}

      {/* Add / Edit Model Card (collapsed by default once models are saved) */}
      {showModelForm ? (
        <>
          <Text style={[styles.sectionHeader, { color: colors.muted }]}>
            {profiles.length > 0 ? '添加或更新模型' : '配置 AI 模型'}
          </Text>
          <View style={[styles.card, { backgroundColor: colors.surface }]}>
        <ScrollView
          horizontal
          showsHorizontalScrollIndicator={false}
          contentContainerStyle={styles.presetRow}
        >
          {PRESETS.map(preset => {
            const selected = editingId === preset.id;
            return (
              <Pressable
                key={preset.id}
                accessibilityRole="button"
                accessibilityLabel={`预设 ${preset.label}`}
                onPress={() => {
                  setEditingId(preset.id);
                  setProfileName(preset.name);
                  setProtocol(preset.protocol);
                  setEndpoint(preset.endpoint);
                  setModel(preset.model);
                }}
                style={[
                  styles.presetChip,
                  { backgroundColor: selected ? colors.accentSoft : colors.surfaceAlt },
                ]}
              >
                <Text
                  style={[
                    styles.presetChipText,
                    { color: selected ? colors.accent : colors.text },
                  ]}
                >
                  {preset.label}
                </Text>
              </Pressable>
            );
          })}
        </ScrollView>

        <View style={[styles.inputGroup, { backgroundColor: colors.surfaceAlt }]}>
          <Text style={[styles.inputCaption, { color: colors.muted }]}>
            {editingHasSaved ? `${profileName} · API Key（已安全保存）` : `${profileName} · API Key`}
          </Text>
          <TextInput
            accessibilityLabel="设置模型 API Key"
            value={apiKey}
            onChangeText={setApiKey}
            autoCapitalize="none"
            autoCorrect={false}
            secureTextEntry
            placeholder={editingHasSaved ? '留空沿用已保存凭据' : '粘贴你的 API Key'}
            placeholderTextColor={colors.muted}
            style={[styles.input, { color: colors.text }]}
          />
        </View>

        <Pressable
          accessibilityRole="button"
          accessibilityLabel="展开或收起高级接口配置"
          onPress={() => setShowAdvanced(v => !v)}
          style={styles.advancedRow}
        >
          <Text style={[styles.advancedRowText, { color: colors.muted }]}>
            高级接口设置（{model}）
          </Text>
          <ChevronIcon
            size={11}
            color={colors.muted}
            direction={showAdvanced ? 'up' : 'down'}
          />
        </Pressable>

        {showAdvanced ? (
          <View style={styles.advancedBox}>
            <View style={[styles.segmentedTrack, { backgroundColor: colors.surfaceAlt }]}>
              {(
                [
                  ['openai', 'OpenAI 兼容'],
                  ['anthropic', 'Anthropic'],
                ] as const
              ).map(([key, label]) => {
                const active = protocol === key;
                return (
                  <Pressable
                    key={key}
                    accessibilityRole="button"
                    accessibilityLabel={label}
                    accessibilityState={{ selected: active }}
                    onPress={() => setProtocol(key)}
                    style={[
                      styles.segmentedItem,
                      active && [styles.segmentedItemActive, { backgroundColor: colors.surface }],
                    ]}
                  >
                    <Text
                      style={[
                        styles.segmentedText,
                        { color: active ? colors.text : colors.muted },
                      ]}
                    >
                      {label}
                    </Text>
                  </Pressable>
                );
              })}
            </View>

            <View style={[styles.inputGroup, { backgroundColor: colors.surfaceAlt }]}>
              <Text style={[styles.inputCaption, { color: colors.muted }]}>接口地址</Text>
              <TextInput
                accessibilityLabel="设置模型地址"
                value={endpoint}
                onChangeText={setEndpoint}
                autoCapitalize="none"
                autoCorrect={false}
                placeholder="https://open.bigmodel.cn/api/paas/v4"
                placeholderTextColor={colors.muted}
                style={[styles.input, { color: colors.text }]}
              />
            </View>

            <View style={[styles.inputGroup, { backgroundColor: colors.surfaceAlt }]}>
              <Text style={[styles.inputCaption, { color: colors.muted }]}>模型名称</Text>
              <TextInput
                accessibilityLabel="设置模型名"
                value={model}
                onChangeText={setModel}
                autoCapitalize="none"
                autoCorrect={false}
                placeholder="glm-4-flash-250414"
                placeholderTextColor={colors.muted}
                style={[styles.input, { color: colors.text }]}
              />
            </View>
          </View>
        ) : null}

        <Pressable
          accessibilityRole="button"
          accessibilityLabel="保存设置中的模型配置"
          disabled={busy}
          onPress={saveModel}
          style={[styles.primaryPill, { backgroundColor: colors.accent }, busy && styles.dimmed]}
        >
          <Text style={styles.primaryPillLightText}>保存并启用</Text>
        </Pressable>
      </View>
        </>
      ) : null}

      {/* Consumer Phone Twin & Personal Space */}
      <Text style={[styles.sectionHeader, { color: colors.muted }]}>手机分身与个人空间</Text>
      <View style={[styles.insetCard, { backgroundColor: colors.surface }]}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="管理无线调试与后台虚拟屏"
          onPress={onOpenWireless ?? onOpenLab}
          style={[styles.insetRow, { borderBottomColor: colors.border }]}
        >
          <View style={styles.insetLeft}>
            <PhoneScreenIcon
              size={17}
              color={readiness?.displayReady ? onlineColor : colors.muted}
            />
            <Text style={[styles.insetTitle, { color: colors.text }]}>后台手机分身</Text>
          </View>
          <View style={styles.insetRight}>
            <Text
              style={[
                styles.insetTrail,
                { color: readiness?.displayReady ? onlineColor : colors.muted },
              ]}
            >
              {readiness?.displayReady ? '运行中' : '未开启'}
            </Text>
            <ChevronIcon size={11} color={colors.muted} direction="right" />
          </View>
        </Pressable>

        <Pressable
          accessibilityRole="button"
          accessibilityLabel="管理私有工作区"
          onPress={onOpenFiles ?? prepareWorkspace}
          style={[styles.insetRow, { borderBottomColor: colors.border }]}
        >
          <View style={styles.insetLeft}>
            <FolderIcon size={17} color={colors.accent} />
            <Text style={[styles.insetTitle, { color: colors.text }]}>我的文件</Text>
          </View>
          <View style={styles.insetRight}>
            <Text style={[styles.insetTrail, { color: colors.muted }]}>{visibleFiles.length} 个</Text>
            <ChevronIcon size={11} color={colors.muted} direction="right" />
          </View>
        </Pressable>

        <Pressable
          accessibilityRole="button"
          accessibilityLabel="展开长期偏好记忆"
          onPress={() => setMemoryOpen(v => !v)}
          style={[styles.insetRowLast, memoryOpen && { borderBottomWidth: StyleSheet.hairlineWidth, borderBottomColor: colors.border }]}
        >
          <View style={styles.insetLeft}>
            <MemoryIcon size={17} color={colors.muted} />
            <Text style={[styles.insetTitle, { color: colors.text }]}>偏好记忆</Text>
          </View>
          <View style={styles.insetRight}>
            <Text style={[styles.insetTrail, { color: colors.muted }]}>{notes.length} 条</Text>
            <ChevronIcon
              size={11}
              color={colors.muted}
              direction={memoryOpen ? 'up' : 'down'}
            />
          </View>
        </Pressable>

        {memoryOpen ? (
          <View style={styles.memoryPanel}>
            {notes.map(note => (
              <View
                key={note.id}
                style={[styles.notePill, { backgroundColor: colors.surfaceAlt }]}
              >
                <Text style={[styles.noteText, { color: colors.text }]}>{note.text}</Text>
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel={`删除记忆笔记 ${note.text}`}
                  onPress={() => deleteMemoryNote(note.id)}
                >
                  <Text style={[styles.noteDelete, { color: colors.muted }]}>删除</Text>
                </Pressable>
              </View>
            ))}
            <View style={styles.noteComposer}>
              <TextInput
                accessibilityLabel="新增偏好记忆输入"
                value={newNote}
                onChangeText={setNewNote}
                placeholder="例如：默认用中文简短回复"
                placeholderTextColor={colors.muted}
                style={[styles.noteInput, { backgroundColor: colors.surfaceAlt, color: colors.text }]}
              />
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="添加偏好记忆"
                disabled={busy || !newNote.trim()}
                onPress={addMemoryNote}
                style={[styles.addNoteBtn, { backgroundColor: colors.accentSoft }]}
              >
                <Text style={[styles.addNoteText, { color: colors.accent }]}>添加</Text>
              </Pressable>
            </View>
          </View>
        ) : null}
      </View>

      {/* About section (5 taps on version unlocks Developer Mode) */}
      <Text style={[styles.sectionHeader, { color: colors.muted }]}>关于</Text>
      <View style={[styles.insetCard, { backgroundColor: colors.surface }]}>
        {onOpenOnboarding ? (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="重新打开新手引导"
            onPress={onOpenOnboarding}
            style={[styles.insetRow, { borderBottomColor: colors.border }]}
          >
            <View style={styles.insetLeft}>
              <InfoIcon size={17} color={colors.muted} />
              <Text style={[styles.insetTitle, { color: colors.text }]}>重新查看使用引导</Text>
            </View>
            <ChevronIcon size={11} color={colors.muted} direction="right" />
          </Pressable>
        ) : null}

        <Pressable
          accessibilityRole="button"
          accessibilityLabel="PocketRun 版本号"
          onPress={handleVersionTap}
          style={styles.insetRowLast}
        >
          <View style={styles.insetLeft}>
            <SlidersIcon size={16} color={colors.muted} />
            <Text style={[styles.insetTitle, { color: colors.text }]}>PocketRun 版本</Text>
          </View>
          <Text style={[styles.insetTrail, { color: versionHint ? colors.accent : colors.muted }]}>
            {versionHint ?? `${APP_VERSION}${developerMode ? ' · 开发者' : ''}`}
          </Text>
        </Pressable>
      </View>

      {/* Developer Options — completely hidden from ordinary users until unlocked */}
      {developerMode ? (
        <>
          <Text style={[styles.sectionHeader, { color: colors.muted }]}>开发者选项</Text>
          <View style={[styles.insetCard, { backgroundColor: colors.surface }]}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="进入开发者实验室"
              onPress={onOpenLab}
              style={[styles.insetRow, { borderBottomColor: colors.border }]}
            >
              <Text style={[styles.insetTitle, { color: colors.text }]}>
                开发者实验室（第 1–13 章）
              </Text>
              <ChevronIcon size={11} color={colors.muted} direction="right" />
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="准备私有工作区"
              onPress={prepareWorkspace}
              style={[styles.insetRow, { borderBottomColor: colors.border }]}
            >
              <Text style={[styles.insetTitle, { color: colors.text }]}>初始化演示 CSV</Text>
              <ChevronIcon size={11} color={colors.muted} direction="right" />
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="重置损坏的对话存储"
              onPress={confirmResetConversations}
              style={[styles.insetRow, { borderBottomColor: colors.border }]}
            >
              <Text style={[styles.insetTitle, { color: colors.danger }]}>清空全部本地对话</Text>
              <ChevronIcon size={11} color={colors.muted} direction="right" />
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="关闭开发者模式"
              onPress={async () => {
                await NativeTaskHost?.setDeveloperMode?.(false).catch(() => {});
                onDeveloperModeChange?.(false);
                setNotice('已关闭开发者模式');
              }}
              style={styles.insetRowLast}
            >
              <Text style={[styles.insetMutedTitle, { color: colors.muted }]}>关闭开发者模式</Text>
            </Pressable>
          </View>
        </>
      ) : null}
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1 },
  content: { paddingHorizontal: 18, paddingTop: 8, paddingBottom: 36, gap: 12 },
  toastBanner: {
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
  },
  toastText: { fontSize: 13.5, fontWeight: '500' },
  sectionHeader: {
    fontSize: 12.5,
    fontWeight: '600',
    paddingHorizontal: 6,
    marginTop: 4,
  },
  card: {
    borderRadius: 22,
    padding: 16,
    gap: 12,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 14,
    shadowOffset: { width: 0, height: 4 },
    elevation: 2,
  },
  presetRow: { gap: 8, paddingVertical: 2 },
  presetChip: {
    borderRadius: 18,
    paddingHorizontal: 14,
    paddingVertical: 8,
  },
  presetChipText: { fontSize: 13, fontWeight: '600' },
  inputGroup: {
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
    gap: 4,
  },
  inputCaption: { fontSize: 12, fontWeight: '500' },
  input: { fontSize: 14.5, padding: 0 },
  advancedRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 5,
    paddingVertical: 2,
  },
  advancedRowText: { fontSize: 12.5, fontWeight: '500' },
  advancedBox: { gap: 10 },
  segmentedTrack: {
    flexDirection: 'row',
    borderRadius: 16,
    padding: 3,
    gap: 4,
  },
  segmentedItem: {
    flex: 1,
    paddingVertical: 8,
    borderRadius: 13,
    alignItems: 'center',
  },
  segmentedItemActive: {
    shadowColor: '#000',
    shadowOpacity: 0.05,
    shadowRadius: 6,
    shadowOffset: { width: 0, height: 2 },
    elevation: 1,
  },
  segmentedText: { fontSize: 13.5, fontWeight: '600' },
  primaryPill: {
    minHeight: 46,
    borderRadius: 23,
    alignItems: 'center',
    justifyContent: 'center',
  },
  primaryPillLightText: { color: '#FFFFFF', fontSize: 14.5, fontWeight: '600' },
  insetCard: {
    borderRadius: 22,
    paddingHorizontal: 16,
    overflow: 'hidden',
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 14,
    shadowOffset: { width: 0, height: 4 },
    elevation: 2,
  },
  insetRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingVertical: 14,
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  insetRowLast: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingVertical: 14,
  },
  insetLeft: { flexDirection: 'row', alignItems: 'center', gap: 11 },
  insetRight: { flexDirection: 'row', alignItems: 'center', gap: 6 },
  insetTitle: { fontSize: 15, fontWeight: '500' },
  insetMutedTitle: { fontSize: 14.5 },
  insetTrail: { fontSize: 13.5 },
  profileRowMain: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingRight: 10,
  },
  profileTextCol: { flex: 1, gap: 2 },
  profileModelSub: { fontSize: 12 },
  profileDeleteBtn: { paddingHorizontal: 8, paddingVertical: 4 },
  profileDeleteText: { fontSize: 12.5 },
  memoryPanel: { paddingBottom: 14, gap: 8 },
  notePill: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 9,
    gap: 10,
  },
  noteText: { flex: 1, fontSize: 13.5, lineHeight: 19 },
  noteDelete: { fontSize: 12.5 },
  noteComposer: { flexDirection: 'row', gap: 8, marginTop: 2 },
  noteInput: {
    flex: 1,
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 9,
    fontSize: 14,
  },
  addNoteBtn: {
    borderRadius: 14,
    paddingHorizontal: 14,
    justifyContent: 'center',
  },
  addNoteText: { fontSize: 13.5, fontWeight: '600' },
  dimmed: { opacity: 0.45 },
});
