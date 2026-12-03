import { type ComponentRef, useCallback, useEffect, useRef, useState } from 'react';
import {
  Alert,
  Animated,
  AppState,
  Easing,
  Image,
  Keyboard,
  KeyboardAvoidingView,
  Modal,
  type NativeScrollEvent,
  type NativeSyntheticEvent,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  Vibration,
  View,
} from 'react-native';
import { ArtifactSheet, VirtualDisplaySheet, WirelessSetupSheet } from './AgentSheets';
import MarkdownView, { StreamingMarkdown } from './MarkdownView';
import { MenuIcon, PocketRunLogo, PulseDot, WelcomeAtmosphere } from './PocketRunBrand';
import {
  AppGridIcon,
  BoltIcon,
  CheckIcon,
  ChevronIcon,
  CloseIcon,
  ComposeIcon,
  CopyIcon,
  FolderIcon,
  LockIcon,
  MemoryIcon,
  PhoneScreenIcon,
  PlusIcon,
  SendArrowIcon,
  ShieldIcon,
  SlidersIcon,
  SparkleIcon,
} from './PocketRunIcons';
import type { ModelProfileItem } from './SettingsScreen';
import NativeTaskHost, {
  type ChatRuntimeState,
  type ModelConfiguration,
  type TaskHostReadiness,
} from './specs/NativePocketRunTaskHost';

export type ThemeColors = {
  dark?: boolean;
  background: string;
  groupedBackground?: string;
  surface: string;
  surfaceAlt: string;
  border: string;
  text: string;
  muted: string;
  accent: string;
  accentSoft: string;
  online?: string;
  danger: string;
  dangerSoft?: string;
  warningBg: string;
  warningBorder: string;
};

type ConversationSummary = {
  id: string;
  title: string;
  createdAtMillis: number;
  updatedAtMillis: number;
  messageCount: number;
  lastPreview: string;
};

type ToolTrace = {
  tool: string;
  status: string;
  summary: string;
};

type MessageItem = {
  id: string;
  role: 'user' | 'assistant';
  text: string;
  timestampMillis: number;
  tools: ToolTrace[];
  outputTokens: number;
};

type ApprovalMode = 'ask_sensitive' | 'auto_safe' | 'turbo';

const APPROVAL_MODE_OPTIONS: ReadonlyArray<{
  id: ApprovalMode;
  label: string;
  shortLabel: string;
  badge?: string;
  desc: string;
}> = [
  {
    id: 'ask_sensitive',
    label: '默认',
    shortLabel: '默认',
    desc: '执行每项工具操作前询问确认。',
  },
  {
    id: 'auto_safe',
    label: '自动',
    shortLabel: '自动',
    desc: '读文件与界面观察自动放行，写入和命令先询问。',
  },
  {
    id: 'turbo',
    label: '极速',
    shortLabel: '极速',
    badge: '默认允许',
    desc: '默认允许全部权限，自动运行所有命令与操作。',
  },
];

function normalizeApprovalMode(raw?: string | null): ApprovalMode {
  if (raw === 'auto_safe' || raw === 'turbo') return raw;
  return 'ask_sensitive';
}

function isActivePhase(phase?: string | null): boolean {
  return phase === 'streaming' || phase === 'waiting_approval' || phase === 'tool_executing';
}

function sameRuntime(a: ChatRuntimeState | null, b: ChatRuntimeState | null): boolean {
  if (a === b) return true;
  if (!a || !b) return false;
  return (
    a.phase === b.phase &&
    a.conversationId === b.conversationId &&
    a.taskId === b.taskId &&
    a.streamingText === b.streamingText &&
    a.pendingNonce === b.pendingNonce &&
    a.pendingHash === b.pendingHash &&
    a.pendingTool === b.pendingTool &&
    a.pendingTarget === b.pendingTarget &&
    a.pendingArgs === b.pendingArgs &&
    a.activeToolsJson === b.activeToolsJson &&
    a.rounds === b.rounds &&
    a.outputTokens === b.outputTokens &&
    a.code === b.code &&
    a.errorMessage === b.errorMessage &&
    (a.latestPreviewUri ?? null) === (b.latestPreviewUri ?? null)
  );
}

const SUGGESTIONS: ReadonlyArray<{
  icon: 'apps' | 'sparkle' | 'phone';
  label: string;
  prompt: string;
}> = [
  {
    icon: 'apps',
    label: '在应用商店帮我搜索并安装软件',
    prompt: '在应用商店帮我搜索并安装 QQ',
  },
  {
    icon: 'sparkle',
    label: '帮我规划今天的待办并保存笔记',
    prompt: '帮我按上午、下午、晚上规划一份具体实用的今日效率待办清单（用勾选框列出），并保存为 today-todo.md',
  },
  {
    icon: 'phone',
    label: '查看手机系统设置与基本状态',
    prompt: '在后台手机分身打开系统设置，观察界面后汇报手机的主要设置概览',
  },
];

function parseModelProfiles(raw: string | null): ModelProfileItem[] {
  if (!raw) return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as ModelProfileItem[]) : [];
  } catch {
    return [];
  }
}

function cleanUserTarget(raw?: string | null): string {
  if (!raw) return '';
  return raw.replace(/\s*·\s*UID\s*\d+/g, '').replace(/私有工作区/g, '我的文件').trim();
}

function parseSummaries(raw: string): ConversationSummary[] {
  const parsed: unknown = JSON.parse(raw);
  return Array.isArray(parsed) ? (parsed as ConversationSummary[]) : [];
}

function parseMessages(raw: string): MessageItem[] {
  const parsed: unknown = JSON.parse(raw);
  return Array.isArray(parsed) ? (parsed as MessageItem[]) : [];
}

function parseTraces(raw: string): ToolTrace[] {
  try {
    const parsed: unknown = JSON.parse(raw);
    return Array.isArray(parsed) ? (parsed as ToolTrace[]) : [];
  } catch {
    return [];
  }
}

function extractArtifacts(tools: ToolTrace[]): string[] {
  const written: string[] = [];
  const read: string[] = [];
  for (const trace of tools) {
    if (trace.status !== 'succeeded') continue;
    const m = /(?:已创建|已更新|已读取)\s+([^\s（(]+)/.exec(trace.summary);
    const path = m?.[1];
    if (!path) continue;
    if (trace.tool === 'workspace.write_file' && !written.includes(path)) {
      written.push(path);
    } else if (trace.tool === 'workspace.read_file' && !read.includes(path)) {
      read.push(path);
    }
  }
  return [...written, ...read.filter(p => !written.includes(p))];
}

function shortModelLabel(model?: string): string {
  if (!model) return '配置模型';
  const base = model.includes('/') ? model.split('/').pop() ?? model : model;
  if (base.includes('seed-2-1-turbo')) return 'Seed 2.1';
  if (base.startsWith('qwen3.8-max')) return 'Qwen 3.8 Max';
  if (base.startsWith('qwen3.8-flash')) return 'Qwen 3.8 Flash';
  if (base.startsWith('qwen3.7-plus')) return 'Qwen 3.7 Plus';
  if (base.startsWith('deepseek-v4')) return 'DeepSeek V4';
  if (base.startsWith('glm-4-flash')) return 'GLM-4 Flash';
  if (base.startsWith('glm-4.5-flash')) return 'GLM-4.5 Flash';
  if (base.startsWith('gemini-2.5-flash')) return 'Gemini 2.5';
  if (base.startsWith('qwen-plus')) return '通义千问';
  if (base.startsWith('qwen-long')) return 'Qwen Long';
  if (base === 'deepseek-chat') return 'DeepSeek';
  if (base.length <= 16) return base;
  return `${base.slice(0, 15)}…`;
}

function countVisibleFiles(raw: string, developerMode: boolean): number {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return 0;
    return developerMode
      ? parsed.length
      : parsed.filter(item => (item as { path?: string })?.path !== 'items.csv').length;
  } catch {
    return 0;
  }
}

function renderApprovalIcon(mode: ApprovalMode, size: number, color: string) {
  if (mode === 'turbo') return <BoltIcon size={size} color={color} />;
  if (mode === 'auto_safe') return <ShieldIcon size={size} color={color} />;
  return <LockIcon size={size} color={color} />;
}

function formatTimer(seconds: number): string {
  const mm = String(Math.floor(seconds / 60)).padStart(2, '0');
  const ss = String(seconds % 60).padStart(2, '0');
  return `${mm}:${ss}`;
}

function triggerHaptic(ms: number) {
  try {
    Vibration.vibrate(ms);
  } catch {
    // Ignore on test renderers or devices without vibrator.
  }
}

function toolDisplayName(wireName: string): string {
  switch (wireName) {
    case 'android.device_info':
      return '读取设备信息';
    case 'workspace.list_files':
      return '查看我的文件';
    case 'workspace.read_file':
      return '读取文件';
    case 'workspace.write_file':
      return '写入文件';
    case 'linux.count_demo_csv':
      return '统计表格数据';
    case 'linux.run_shell':
      return '执行本机命令';
    case 'app.list_apps':
      return '查找手机应用';
    case 'app.open':
      return '打开应用';
    case 'app.observe':
      return '读取应用界面';
    case 'app.tap':
      return '点击界面';
    case 'app.swipe':
      return '滑动界面';
    case 'app.input_text':
      return '输入文字';
    case 'app.press_key':
      return '按下按键';
    case 'android.virtual_display_observe_or_demo_input':
      return '查看分身画面';
    default:
      return wireName;
  }
}

export default function ChatScreen({
  colors,
  isVisible = true,
  developerMode = false,
  openWirelessSignal = 0,
  onOpenSettings,
  onOpenFiles,
  onOpenLab,
  onOpenOnboarding,
  initialPrompt,
  onConsumeInitialPrompt,
}: {
  colors: ThemeColors;
  isVisible?: boolean;
  developerMode?: boolean;
  openWirelessSignal?: number;
  onOpenSettings: () => void;
  onOpenFiles?: () => void;
  onOpenLab?: () => void;
  onOpenOnboarding?: (stage?: 'welcome' | 'model' | 'wireless') => void;
  initialPrompt?: string | null;
  onConsumeInitialPrompt?: () => void;
}) {
  const [conversations, setConversations] = useState<ConversationSummary[]>([]);
  const [currentId, setCurrentId] = useState<string | null>(null);
  const [messages, setMessages] = useState<MessageItem[]>([]);
  const [runtime, setRuntime] = useState<ChatRuntimeState | null>(null);
  const [config, setConfig] = useState<ModelConfiguration | null>(null);
  const [modelProfiles, setModelProfiles] = useState<ModelProfileItem[]>([]);
  const [modelMenuOpen, setModelMenuOpen] = useState(false);
  const [plusMenuOpen, setPlusMenuOpen] = useState(false);
  const [readiness, setReadiness] = useState<TaskHostReadiness | null>(null);
  const [workspaceCount, setWorkspaceCount] = useState(0);
  const [previewUri, setPreviewUri] = useState<string | null>(null);
  const [vdSheetOpen, setVdSheetOpen] = useState(false);
  const [setupSheetOpen, setSetupSheetOpen] = useState(false);
  const [artifactPath, setArtifactPath] = useState<string | null>(null);
  const [expandedTraces, setExpandedTraces] = useState<Record<string, boolean>>({});
  const [liveStepsOpen, setLiveStepsOpen] = useState(true);
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [elapsedSec, setElapsedSec] = useState(0);
  const [memoryCount, setMemoryCount] = useState(0);
  const [includeMemory, setIncludeMemory] = useState(false);
  const [approvalMode, setApprovalMode] = useState<ApprovalMode>('ask_sensitive');
  const [modeMenuOpen, setModeMenuOpen] = useState(false);
  const [draft, setDraft] = useState('');
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const drawerSlide = useRef(new Animated.Value(-320)).current;
  const drawerFade = useRef(new Animated.Value(0)).current;

  const live = useRef(true);
  const currentIdRef = useRef<string | null>(null);
  const lastRuntimeRef = useRef<ChatRuntimeState | null>(null);
  const wasActiveRef = useRef(false);
  const wasVisibleRef = useRef(isVisible);
  const lastWirelessSignalRef = useRef(openWirelessSignal);
  const lastPendingNonceRef = useRef<string | null>(null);
  const activeStartMsRef = useRef<number | null>(null);
  const copiedTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pollTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const pollInFlightRef = useRef(false);
  const schedulePollRef = useRef<(delayMs: number) => void>(() => {});
  const stickToBottomRef = useRef(true);
  const pendingFinalScrollRef = useRef(false);
  const lastScrollYRef = useRef(0);
  const rafIdRef = useRef<number | null>(null);
  const autoPreparedLinuxRef = useRef(false);
  const scrollRef = useRef<ComponentRef<typeof ScrollView> | null>(null);

  const onlineColor = colors.online ?? '#16A34A';
  currentIdRef.current = currentId;

  useEffect(() => {
    if (initialPrompt) {
      setDraft(initialPrompt);
      onConsumeInitialPrompt?.();
    }
  }, [initialPrompt, onConsumeInitialPrompt]);

  const applyRuntime = useCallback((rt: ChatRuntimeState | null) => {
    if (sameRuntime(lastRuntimeRef.current, rt)) {
      return;
    }
    lastRuntimeRef.current = rt;
    setRuntime(rt);
    if (rt?.latestPreviewUri) {
      const nextPreview = rt.latestPreviewUri;
      setPreviewUri(prev => (prev === nextPreview ? prev : nextPreview));
    }
  }, []);

  const copyText = useCallback(async (text: string, tagId?: string) => {
    if (!text) return;
    try {
      await NativeTaskHost?.copyToClipboard?.(text);
    } catch {
      // Ignore native clipboard errors in tests.
    }
    triggerHaptic(12);
    if (tagId) {
      setCopiedId(tagId);
      if (copiedTimerRef.current) clearTimeout(copiedTimerRef.current);
      copiedTimerRef.current = setTimeout(() => {
        if (live.current) setCopiedId(prev => (prev === tagId ? null : prev));
      }, 1500);
    }
  }, []);

  const handleCopyCode = useCallback(
    (code: string) => {
      copyText(code).catch(() => {});
    },
    [copyText],
  );

  const loadConversation = useCallback(async (id: string) => {
    if (!NativeTaskHost) return;
    const detail = await NativeTaskHost.getConversation(id);
    if (!live.current) return;
    setCurrentId(detail.id);
    setMessages(parseMessages(detail.messagesJson));
  }, []);

  const refreshMetadata = useCallback(async () => {
    if (!NativeTaskHost) return;
    try {
      const [listRes, cfg, ready, memSnap, rawFiles, modeRaw, profilesRaw] = await Promise.all([
        NativeTaskHost.listConversations(),
        NativeTaskHost.getModelConfiguration().catch(() => null),
        NativeTaskHost.getHostReadiness().catch(() => null),
        NativeTaskHost.getMemorySnapshot().catch(() => null),
        NativeTaskHost.listWorkspaceFiles().catch(() => '[]'),
        NativeTaskHost.getChatApprovalMode?.().catch(() => null) ?? Promise.resolve(null),
        NativeTaskHost.listModelProfiles?.().catch(() => null) ?? Promise.resolve(null),
      ]);
      if (!live.current) return;
      setConversations(parseSummaries(listRes.conversationsJson));
      if (cfg) setConfig(cfg);
      if (profilesRaw !== null) setModelProfiles(parseModelProfiles(profilesRaw));
      if (ready) {
        setReadiness(ready);
        if (!ready.displayReady) setPreviewUri(null);
      }
      if (memSnap) {
        try {
          const notes = JSON.parse(memSnap.notesJson);
          setMemoryCount(Array.isArray(notes) ? notes.length : 0);
        } catch {
          setMemoryCount(0);
        }
      }
      setWorkspaceCount(countVisibleFiles(rawFiles, developerMode));
      if (modeRaw) {
        setApprovalMode(normalizeApprovalMode(modeRaw));
      }
    } catch {
      // Non-fatal metadata refresh.
    }
  }, [developerMode]);

  const refreshAll = useCallback(
    async (selectId?: string | null) => {
      if (!NativeTaskHost) return;
      try {
        const [listRes, cfg, ready, memSnap, rt, rawFiles, modeRaw, profilesRaw] =
          await Promise.all([
            NativeTaskHost.listConversations(),
            NativeTaskHost.getModelConfiguration().catch(() => null),
            NativeTaskHost.getHostReadiness().catch(() => null),
            NativeTaskHost.getMemorySnapshot().catch(() => null),
            NativeTaskHost.getChatRuntimeState().catch(() => null),
            NativeTaskHost.listWorkspaceFiles().catch(() => '[]'),
            NativeTaskHost.getChatApprovalMode?.().catch(() => null) ?? Promise.resolve(null),
            NativeTaskHost.listModelProfiles?.().catch(() => null) ?? Promise.resolve(null),
          ]);
        if (!live.current) return;
        const list = parseSummaries(listRes.conversationsJson);
        const target = selectId !== undefined ? selectId : currentIdRef.current ?? list[0]?.id ?? null;
        let detail: Awaited<ReturnType<NonNullable<typeof NativeTaskHost>['getConversation']>> | null =
          null;
        if (target && list.some(item => item.id === target)) {
          detail = await NativeTaskHost.getConversation(target);
          if (!live.current) return;
        }
        setConversations(list);
        if (cfg) setConfig(cfg);
        if (profilesRaw !== null) setModelProfiles(parseModelProfiles(profilesRaw));
        if (ready) {
          setReadiness(ready);
          if (!ready.displayReady) setPreviewUri(null);
        }
        if (memSnap) {
          try {
            const notes = JSON.parse(memSnap.notesJson);
            setMemoryCount(Array.isArray(notes) ? notes.length : 0);
          } catch {
            setMemoryCount(0);
          }
        }
        setWorkspaceCount(countVisibleFiles(rawFiles, developerMode));
        if (modeRaw) {
          setApprovalMode(normalizeApprovalMode(modeRaw));
        }
        if (detail) {
          setCurrentId(detail.id);
          setMessages(parseMessages(detail.messagesJson));
        } else {
          setCurrentId(null);
          setMessages([]);
        }
        if (rt) {
          applyRuntime(rt);
          wasActiveRef.current = isActivePhase(rt.phase);
          schedulePollRef.current(wasActiveRef.current ? 50 : 1500);
        }
      } catch (failure) {
        if (live.current) {
          setError(failure instanceof Error ? failure.message : '加载对话记录失败，可在设置中检查存储。');
        }
      }
    },
    [applyRuntime, developerMode],
  );

  useEffect(() => {
    live.current = true;

    const schedulePoll = (delayMs: number) => {
      if (!live.current) return;
      if (pollTimerRef.current) {
        clearTimeout(pollTimerRef.current);
      }
      pollTimerRef.current = setTimeout(() => {
        pollTimerRef.current = null;
        pollOnce().catch(() => {});
      }, delayMs);
    };

    const pollOnce = async () => {
      if (!NativeTaskHost || !live.current) return;
      if (pollInFlightRef.current) {
        schedulePoll(50);
        return;
      }
      pollInFlightRef.current = true;
      let nextDelay = 1500;
      try {
        const rt = await NativeTaskHost.getChatRuntimeState();
        if (!live.current) return;
        const activeNow = isActivePhase(rt.phase);
        nextDelay = activeNow ? 50 : 1500;

        if (wasActiveRef.current && !activeNow) {
          // Fetch persisted messages BEFORE flipping runtime off so the streaming reply
          // never unmounts ahead of the final message (prevents post-reply scroll bounce).
          triggerHaptic(18);
          activeStartMsRef.current = null;
          lastPendingNonceRef.current = null;
          wasActiveRef.current = false;

          const targetConvId = rt.conversationId ?? currentIdRef.current;
          const shouldApplyConversation =
            Boolean(targetConvId) &&
            (!currentIdRef.current || currentIdRef.current === targetConvId);
          let detail: Awaited<ReturnType<NonNullable<typeof NativeTaskHost>['getConversation']>> | null =
            null;
          if (shouldApplyConversation && targetConvId) {
            try {
              detail = await NativeTaskHost.getConversation(targetConvId);
            } catch {
              // Fall through so runtime still settles cleanly.
            }
          }
          if (!live.current) return;

          const keepBottom = stickToBottomRef.current && shouldApplyConversation;
          if (keepBottom) {
            pendingFinalScrollRef.current = true;
          }
          if (detail) {
            setCurrentId(detail.id);
            setMessages(parseMessages(detail.messagesJson));
          }
          applyRuntime(rt);

          if (keepBottom) {
            if (rafIdRef.current !== null && typeof cancelAnimationFrame === 'function') {
              cancelAnimationFrame(rafIdRef.current);
            }
            if (typeof requestAnimationFrame === 'function') {
              rafIdRef.current = requestAnimationFrame(() => {
                rafIdRef.current = null;
                if (live.current && stickToBottomRef.current) {
                  scrollRef.current?.scrollToEnd({ animated: false });
                  pendingFinalScrollRef.current = false;
                }
              });
            }
          }
          refreshMetadata().catch(() => {});
        } else {
          applyRuntime(rt);
          if (
            rt.phase === 'waiting_approval' &&
            rt.pendingNonce &&
            rt.pendingNonce !== lastPendingNonceRef.current
          ) {
            lastPendingNonceRef.current = rt.pendingNonce;
            triggerHaptic(30);
          }
          if (activeNow) {
            if (activeStartMsRef.current === null) activeStartMsRef.current = Date.now();
            const nextSec = Math.floor((Date.now() - activeStartMsRef.current) / 1000);
            setElapsedSec(prev => (prev === nextSec ? prev : nextSec));
          } else {
            activeStartMsRef.current = null;
            lastPendingNonceRef.current = null;
          }
          wasActiveRef.current = activeNow;
        }
      } catch {
        // Ignore transient poll errors; explicit actions surface errors.
      } finally {
        pollInFlightRef.current = false;
        if (live.current) {
          schedulePoll(nextDelay);
        }
      }
    };

    schedulePollRef.current = schedulePoll;
    refreshAll();
    schedulePoll(1500);

    const appStateSub = AppState.addEventListener?.('change', state => {
      if (state === 'active' && live.current) {
        refreshAll(currentIdRef.current);
      }
    });
    const kbSub = Keyboard?.addListener?.('keyboardDidShow', () => {
      if (live.current && currentIdRef.current && stickToBottomRef.current) {
        scrollRef.current?.scrollToEnd({ animated: true });
      }
    });
    return () => {
      live.current = false;
      if (pollTimerRef.current) {
        clearTimeout(pollTimerRef.current);
        pollTimerRef.current = null;
      }
      if (rafIdRef.current !== null && typeof cancelAnimationFrame === 'function') {
        cancelAnimationFrame(rafIdRef.current);
        rafIdRef.current = null;
      }
      appStateSub?.remove?.();
      kbSub?.remove?.();
      if (copiedTimerRef.current) {
        clearTimeout(copiedTimerRef.current);
        copiedTimerRef.current = null;
      }
    };
  }, [applyRuntime, refreshAll, refreshMetadata]);

  useEffect(() => {
    if (isVisible && !wasVisibleRef.current) {
      refreshMetadata();
    }
    wasVisibleRef.current = isVisible;
  }, [isVisible, refreshMetadata]);

  useEffect(() => {
    if (
      !readiness ||
      readiness.linuxReady ||
      autoPreparedLinuxRef.current ||
      !NativeTaskHost?.prepareHost
    ) {
      return;
    }
    autoPreparedLinuxRef.current = true;
    NativeTaskHost.prepareHost()
      .then(updated => {
        if (!live.current) return;
        setReadiness(updated);
        NativeTaskHost?.listWorkspaceFiles?.()
          .then(raw => {
            if (!live.current) return;
            setWorkspaceCount(countVisibleFiles(raw, developerMode));
          })
          .catch(() => {});
      })
      .catch(() => {
        // Non-fatal; Linux also prepares lazily on first shell tool run.
      });
  }, [readiness, developerMode]);

  useEffect(() => {
    if (openWirelessSignal > lastWirelessSignalRef.current) {
      lastWirelessSignalRef.current = openWirelessSignal;
      if (readiness?.displayReady && readiness.displayId) {
        setVdSheetOpen(true);
      } else {
        setSetupSheetOpen(true);
      }
    }
  }, [openWirelessSignal, readiness]);

  const active = isActivePhase(runtime?.phase);

  async function handleSend(textOverride?: string) {
    const prompt = (textOverride ?? draft).trim();
    if (!NativeTaskHost || !prompt || busy || active) return;
    setBusy(true);
    setError(null);
    setElapsedSec(0);
    activeStartMsRef.current = Date.now();
    stickToBottomRef.current = true;
    pendingFinalScrollRef.current = true;
    triggerHaptic(12);
    try {
      const targetId = currentId ?? '';
      const next = await NativeTaskHost.sendChatMessage(
        targetId,
        prompt,
        includeMemory && memoryCount > 0,
      );
      if (!live.current) return;
      setDraft('');
      applyRuntime(next);
      wasActiveRef.current = true;
      if (next.conversationId) {
        setCurrentId(next.conversationId);
        await loadConversation(next.conversationId);
        refreshMetadata().catch(() => {});
      }
      schedulePollRef.current(50);
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '发送消息失败，请检查模型配置。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  async function handleStop() {
    if (!NativeTaskHost || busy) return;
    setBusy(true);
    triggerHaptic(20);
    try {
      await NativeTaskHost.cancelChatTurn();
      schedulePollRef.current(20);
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '停止生成失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  async function handleSelectApprovalMode(nextMode: ApprovalMode) {
    setApprovalMode(nextMode);
    setModeMenuOpen(false);
    triggerHaptic(12);
    if (!NativeTaskHost?.setChatApprovalMode) return;
    try {
      const saved = await NativeTaskHost.setChatApprovalMode(nextMode);
      if (!live.current) return;
      setApprovalMode(normalizeApprovalMode(saved));
      if (active) {
        schedulePollRef.current(40);
      }
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '切换对话权限模式失败。');
      }
    }
  }

  useEffect(() => {
    if (!drawerOpen) return;
    drawerSlide.setValue(-300);
    drawerFade.setValue(0);
    Animated.parallel([
      Animated.timing(drawerSlide, {
        toValue: 0,
        duration: 220,
        easing: Easing.out(Easing.cubic),
        useNativeDriver: true,
      }),
      Animated.timing(drawerFade, {
        toValue: 1,
        duration: 180,
        useNativeDriver: true,
      }),
    ]).start();
  }, [drawerOpen, drawerSlide, drawerFade]);

  async function handleSwitchModelProfile(item: ModelProfileItem) {
    setModelMenuOpen(false);
    if (!NativeTaskHost?.activateModelProfile || item.active) return;
    triggerHaptic(12);
    try {
      const updated = await NativeTaskHost.activateModelProfile(item.id);
      if (!live.current) return;
      setConfig(updated);
      const nextRaw = await NativeTaskHost.listModelProfiles?.().catch(() => null);
      if (live.current && nextRaw !== null && nextRaw !== undefined) {
        setModelProfiles(parseModelProfiles(nextRaw));
      }
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '切换 AI 模型失败。');
      }
    }
  }

  function handleFeedScroll(event: NativeSyntheticEvent<NativeScrollEvent>) {
    const { contentOffset, contentSize, layoutMeasurement } = event.nativeEvent;
    const distFromBottom = contentSize.height - (contentOffset.y + layoutMeasurement.height);
    if (contentOffset.y < lastScrollYRef.current - 4 && distFromBottom > 80) {
      stickToBottomRef.current = false;
      pendingFinalScrollRef.current = false;
    } else if (distFromBottom <= 72) {
      stickToBottomRef.current = true;
    }
    lastScrollYRef.current = contentOffset.y;
  }

  async function startNewChat() {
    if (active || busy) return;
    setError(null);
    setCurrentId(null);
    setMessages([]);
    stickToBottomRef.current = true;
    pendingFinalScrollRef.current = false;
    setDrawerOpen(false);
  }

  function handleDeleteConversation(id: string) {
    Alert.alert('删除这段对话', '删除后该对话的本地消息记录将无法恢复。', [
      { text: '取消', style: 'cancel' },
      {
        text: '删除',
        style: 'destructive',
        onPress: async () => {
          if (!NativeTaskHost) return;
          try {
            const res = await NativeTaskHost.deleteConversation(id);
            if (!live.current) return;
            const list = parseSummaries(res.conversationsJson);
            setConversations(list);
            if (currentId === id) {
              const fallback = list[0]?.id ?? null;
              if (fallback) {
                await loadConversation(fallback);
              } else {
                setCurrentId(null);
                setMessages([]);
              }
            }
          } catch (failure) {
            if (live.current) {
              setError(failure instanceof Error ? failure.message : '删除对话失败。');
            }
          }
        },
      },
    ]);
  }

  async function handleDecision(decision: 'approve' | 'reject') {
    const nonce = runtime?.pendingNonce;
    if (!NativeTaskHost || !nonce || busy) return;
    setBusy(true);
    setError(null);
    triggerHaptic(decision === 'approve' ? 16 : 25);
    try {
      await NativeTaskHost.decideFromAppUi(nonce, decision);
      const next = await NativeTaskHost.getChatRuntimeState();
      if (live.current) {
        if (isActivePhase(next.phase)) {
          applyRuntime(next);
        }
        schedulePollRef.current(50);
      }
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '提交审批决定失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  function handleOpenVirtualDisplay() {
    if (readiness?.displayReady && readiness.displayId) {
      setVdSheetOpen(true);
    } else {
      setSetupSheetOpen(true);
    }
  }

  const activeTraces = runtime ? parseTraces(runtime.activeToolsJson) : [];
  const showActiveTurn = active && (!currentId || runtime?.conversationId === currentId);
  const isWelcome = messages.length === 0 && !showActiveTurn;
  const hasAppTrace = activeTraces.some(t => t.tool.startsWith('app.'));
  const turnUsesVirtualDisplay =
    hasAppTrace ||
    Boolean(runtime?.pendingTool?.startsWith('app.')) ||
    Boolean(runtime?.latestPreviewUri);
  const modelReady = Boolean(config?.hasCredential);
  const adbReady = Boolean(readiness?.displayReady);
  const budgetPaused =
    runtime?.phase === 'budget_exhausted' && runtime.conversationId === currentId;
  const runtimeError =
    runtime &&
    (runtime.phase === 'failed' || runtime.phase === 'budget_exhausted') &&
    runtime.conversationId === currentId
      ? runtime.errorMessage
      : null;
  const visibleError = error ?? runtimeError;
  const lastUserMessage = [...messages].reverse().find(item => item.role === 'user') ?? null;
  const activeApprovalOption =
    APPROVAL_MODE_OPTIONS.find(opt => opt.id === approvalMode) ?? APPROVAL_MODE_OPTIONS[0];
  const activeProfile = modelProfiles.find(item => item.active) ?? null;
  const topModelTitle = modelReady
    ? activeProfile?.name || shortModelLabel(config?.model)
    : '配置模型';

  const RootContainer = Platform.OS === 'ios' ? KeyboardAvoidingView : View;
  const rootProps =
    Platform.OS === 'ios'
      ? { behavior: 'padding' as const }
      : {};

  return (
    <RootContainer
      {...rootProps}
      style={[styles.container, { backgroundColor: colors.background }]}
    >
      {/* Gemini pale ice-blue atmospheric wash ONLY on the Welcome empty state */}
      {isWelcome ? <WelcomeAtmosphere dark={Boolean(colors.dark)} /> : null}

      {/* Single ultra-slim floating top bar */}
      <View style={styles.topBar}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="打开历史对话列表"
          onPress={() => setDrawerOpen(true)}
          style={[styles.circleBtn, { backgroundColor: colors.surface }]}
        >
          <MenuIcon color={colors.text} />
        </Pressable>

        <View style={styles.topCenterPills}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="切换模型或打开设置"
            onPress={() => {
              if (modelReady) {
                setModelMenuOpen(true);
              } else {
                onOpenSettings();
              }
            }}
            style={[styles.topPill, { backgroundColor: colors.surface }]}
          >
            <Text numberOfLines={1} style={[styles.topPillText, { color: colors.text }]}>
              {topModelTitle}
            </Text>
            <ChevronIcon size={11} color={colors.muted} direction="down" />
          </Pressable>

          <Pressable
            accessibilityRole="button"
            accessibilityLabel={
              readiness?.displayReady ? '打开手机分身实时画面' : '开启后台手机分身'
            }
            onPress={handleOpenVirtualDisplay}
            style={[
              styles.topPill,
              {
                backgroundColor: readiness?.displayReady
                  ? colors.accentSoft
                  : colors.surfaceAlt,
              },
            ]}
          >
            <View
              style={[
                styles.topDot,
                {
                  backgroundColor: readiness?.displayReady ? onlineColor : colors.muted,
                },
              ]}
            />
            <PhoneScreenIcon
              size={14}
              color={readiness?.displayReady ? colors.accent : colors.muted}
            />
            <Text
              numberOfLines={1}
              style={[
                styles.topPillText,
                {
                  color: readiness?.displayReady ? colors.accent : colors.muted,
                },
              ]}
            >
              手机分身
            </Text>
          </Pressable>
        </View>

        <Pressable
          accessibilityRole="button"
          accessibilityLabel="新建对话"
          disabled={busy || active}
          onPress={startNewChat}
          style={[
            styles.circleBtn,
            { backgroundColor: colors.surface },
            (busy || active) && styles.dimmed,
          ]}
        >
          <ComposeIcon size={17} color={colors.text} />
        </Pressable>
      </View>

      {/* Subtle single-line setup reminder whenever Model or Phone Companion is incomplete */}
      {config && !modelReady ? (
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="前往模型设置"
          onPress={() => (onOpenOnboarding ? onOpenOnboarding('model') : onOpenSettings())}
          style={[styles.adbReminderBar, { backgroundColor: colors.surfaceAlt }]}
        >
          <View style={[styles.topDot, { backgroundColor: colors.accent }]} />
          <Text numberOfLines={1} style={[styles.adbReminderText, { color: colors.text }]}>
            尚未配置 AI 模型，完成后即可开始对话
          </Text>
          <Text style={[styles.adbReminderAction, { color: colors.accent }]}>去配置</Text>
          <ChevronIcon size={11} color={colors.accent} direction="right" />
        </Pressable>
      ) : modelReady && readiness && !adbReady ? (
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="提示条开启手机分身"
          onPress={() => setSetupSheetOpen(true)}
          style={[styles.adbReminderBar, { backgroundColor: colors.surfaceAlt }]}
        >
          <View style={[styles.topDot, { backgroundColor: colors.muted }]} />
          <Text numberOfLines={1} style={[styles.adbReminderText, { color: colors.muted }]}>
            开启手机分身，AI 后台操控应用
          </Text>
          <Text style={[styles.adbReminderAction, { color: colors.accent }]}>去开启</Text>
          <ChevronIcon size={11} color={colors.accent} direction="right" />
        </Pressable>
      ) : null}

      {/* Main conversation stream or high-whitespace Welcome empty state */}
      <ScrollView
        ref={scrollRef}
        style={styles.feed}
        contentContainerStyle={[
          styles.feedContent,
          isWelcome && styles.feedContentWelcome,
        ]}
        keyboardShouldPersistTaps="handled"
        scrollEventThrottle={64}
        onScroll={handleFeedScroll}
        onScrollBeginDrag={() => {
          pendingFinalScrollRef.current = false;
        }}
        onContentSizeChange={() => {
          if (stickToBottomRef.current && (showActiveTurn || pendingFinalScrollRef.current)) {
            if (typeof requestAnimationFrame === 'function') {
              if (rafIdRef.current !== null && typeof cancelAnimationFrame === 'function') {
                cancelAnimationFrame(rafIdRef.current);
              }
              rafIdRef.current = requestAnimationFrame(() => {
                rafIdRef.current = null;
                if (live.current && stickToBottomRef.current) {
                  scrollRef.current?.scrollToEnd({ animated: false });
                  if (!showActiveTurn) {
                    pendingFinalScrollRef.current = false;
                  }
                }
              });
            } else {
              scrollRef.current?.scrollToEnd({ animated: false });
              if (!showActiveTurn) {
                pendingFinalScrollRef.current = false;
              }
            }
          }
        }}
      >

        {isWelcome ? (
          <View style={styles.welcome}>
            <PocketRunLogo size={64} dark={Boolean(colors.dark)} />
            <Text style={[styles.welcomeHeading, { color: colors.text }]}>
              你好，我是 PocketRun
            </Text>
            <Text style={[styles.welcomeSub, { color: colors.muted }]}>
              装进口袋的个人 AI 助手
            </Text>
            <View style={styles.chips}>
              {SUGGESTIONS.map(item => (
                <Pressable
                  key={item.prompt}
                  accessibilityRole="button"
                  accessibilityLabel={`快捷提问：${item.prompt}`}
                  disabled={busy || active || !config?.hasCredential}
                  onPress={() => handleSend(item.prompt)}
                  style={[
                    styles.suggestionPill,
                    { backgroundColor: colors.surface },
                    (busy || active || !config?.hasCredential) && styles.dimmed,
                  ]}
                >
                  <View
                    style={[
                      styles.suggestionIconBadge,
                      { backgroundColor: colors.surfaceAlt },
                    ]}
                  >
                    {item.icon === 'apps' ? (
                      <AppGridIcon size={15} color={colors.accent} />
                    ) : item.icon === 'sparkle' ? (
                      <SparkleIcon size={15} color={colors.accent} />
                    ) : (
                      <PhoneScreenIcon size={15} color={colors.accent} />
                    )}
                  </View>
                  <Text style={[styles.suggestionText, { color: colors.text }]}>
                    {item.label}
                  </Text>
                  <ChevronIcon size={12} color={colors.muted} direction="right" />
                </Pressable>
              ))}
            </View>
          </View>
        ) : (
          messages.map(msg => {
            if (msg.role === 'user') {
              return (
                <View key={msg.id} style={styles.userRow}>
                  <View style={[styles.userPill, { backgroundColor: colors.surfaceAlt }]}>
                    <Text selectable style={[styles.userPillText, { color: colors.text }]}>
                      {msg.text}
                    </Text>
                  </View>
                </View>
              );
            }
            const traceOpen = Boolean(expandedTraces[msg.id]);
            const artifacts = extractArtifacts(msg.tools);
            return (
              <View key={msg.id} style={styles.assistantFlow}>
                {msg.tools.length > 0 ? (
                  <View style={styles.traceBlock}>
                    <Pressable
                      accessibilityRole="button"
                      accessibilityLabel={`展开或收起 ${msg.tools.length} 步操作记录`}
                      onPress={() =>
                        setExpandedTraces(prev => ({ ...prev, [msg.id]: !prev[msg.id] }))
                      }
                      style={styles.traceSummaryRow}
                    >
                      {msg.tools.every(t => t.status !== 'succeeded') ? (
                        <CloseIcon size={11} color={colors.muted} />
                      ) : (
                        <CheckIcon size={12} color={colors.accent} />
                      )}
                      <Text style={[styles.traceSummaryText, { color: colors.muted }]}>
                        {msg.tools.every(t => t.status !== 'succeeded')
                          ? `已取消（${msg.tools.length} 步）`
                          : `已完成 ${msg.tools.length} 步操作`}
                      </Text>
                      <ChevronIcon
                        size={11}
                        color={colors.muted}
                        direction={traceOpen ? 'down' : 'right'}
                      />
                    </Pressable>
                    {traceOpen ? (
                      <View
                        style={[
                          styles.timelineList,
                          { borderLeftColor: colors.border },
                        ]}
                      >
                        {msg.tools.map((trace, idx) => (
                          <Text
                            key={`${msg.id}-t-${idx}`}
                            style={[styles.timelineItem, { color: colors.muted }]}
                          >
                            {trace.status === 'succeeded' ? '· ' : '× '}
                            {toolDisplayName(trace.tool)} · {cleanUserTarget(trace.summary)}
                          </Text>
                        ))}
                      </View>
                    ) : null}
                  </View>
                ) : null}

                <MarkdownView
                  text={msg.text}
                  colors={colors}
                  onCopyCode={handleCopyCode}
                />

                {artifacts.map(path => (
                  <Pressable
                    key={`${msg.id}-art-${path}`}
                    accessibilityRole="button"
                    accessibilityLabel={`预览文件 ${path}`}
                    onPress={() => setArtifactPath(path)}
                    style={[styles.artifactCard, { backgroundColor: colors.surface }]}
                  >
                    <View style={[styles.artifactIconCircle, { backgroundColor: colors.accentSoft }]}>
                      <FolderIcon size={17} color={colors.accent} />
                    </View>
                    <View style={styles.artifactMeta}>
                      <Text style={[styles.artifactTitle, { color: colors.text }]}>{path}</Text>
                      <Text style={[styles.artifactSub, { color: colors.muted }]}>
                        我的文件 · 已保存
                      </Text>
                    </View>
                    <View style={styles.inlineLinkRow}>
                      <Text style={[styles.artifactAction, { color: colors.accent }]}>查看</Text>
                      <ChevronIcon size={11} color={colors.accent} direction="right" />
                    </View>
                  </Pressable>
                ))}

                <View style={styles.msgActionRow}>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel="复制回复全文"
                    onPress={() => copyText(msg.text, msg.id)}
                    style={styles.msgActionBtn}
                  >
                    {copiedId === msg.id ? (
                      <CheckIcon size={12} color={colors.accent} />
                    ) : (
                      <CopyIcon size={12} color={colors.muted} />
                    )}
                    <Text
                      style={[
                        styles.msgActionText,
                        { color: copiedId === msg.id ? colors.accent : colors.muted },
                      ]}
                    >
                      {copiedId === msg.id ? '已复制' : '复制'}
                    </Text>
                  </Pressable>
                  {developerMode && msg.outputTokens > 0 ? (
                    <Text style={[styles.msgTokenMeta, { color: colors.muted }]}>
                      · {msg.outputTokens} tokens
                    </Text>
                  ) : null}
                </View>
              </View>
            );
          })
        )}

        {/* Active Agent execution (borderless timeline + weightless confirmation card) */}
        {showActiveTurn && runtime ? (
          <View style={styles.assistantFlow}>
            <View style={styles.liveProgressBlock}>
              <Pressable
                accessibilityRole="button"
                onPress={() => setLiveStepsOpen(v => !v)}
                style={styles.liveHeaderRow}
              >
                <View style={styles.liveTitleLeft}>
                  <PulseDot color={colors.accent} />
                  <Text style={[styles.liveTitle, { color: colors.text }]}>
                    {runtime.phase === 'waiting_approval'
                      ? '等待你的确认'
                      : hasAppTrace || runtime.pendingTool?.startsWith('app.')
                        ? '正在后台操作应用'
                        : runtime.phase === 'tool_executing'
                          ? '正在处理中'
                          : '正在思考'}
                  </Text>
                </View>
                <View style={styles.liveTimerRow}>
                  <Text style={[styles.liveTimer, { color: colors.muted }]}>
                    {formatTimer(elapsedSec)}
                  </Text>
                  <ChevronIcon
                    size={11}
                    color={colors.muted}
                    direction={liveStepsOpen ? 'up' : 'down'}
                  />
                </View>
              </Pressable>

              {liveStepsOpen &&
              (activeTraces.length > 0 ||
                (turnUsesVirtualDisplay && previewUri && readiness?.displayReady)) ? (
                <View style={[styles.timelineList, { borderLeftColor: colors.border }]}>
                  {activeTraces.slice(-3).map((trace, idx) => (
                    <Text
                      key={`live-t-${idx}`}
                      style={[styles.timelineItem, { color: colors.muted }]}
                    >
                      {toolDisplayName(trace.tool)} · {cleanUserTarget(trace.summary)}
                    </Text>
                  ))}

                  {turnUsesVirtualDisplay && previewUri && readiness?.displayReady ? (
                    <Pressable
                      accessibilityRole="button"
                      accessibilityLabel="打开手机分身实时接管画面"
                      onPress={() => setVdSheetOpen(true)}
                      style={[styles.miniVdStrip, { backgroundColor: colors.surfaceAlt }]}
                    >
                      <Image
                        accessibilityLabel="手机分身实时画面"
                        source={{ uri: previewUri }}
                        fadeDuration={0}
                        resizeMode="cover"
                        style={styles.miniVdThumb}
                      />
                      <View style={styles.miniVdMeta}>
                        <Text style={[styles.miniVdLabel, { color: colors.text }]}>
                          手机分身实时画面
                        </Text>
                        <Text style={[styles.miniVdSub, { color: colors.muted }]}>
                          点此可随时查看或直接手动接管
                        </Text>
                      </View>
                      <View style={styles.inlineLinkRow}>
                        <Text style={[styles.miniVdLink, { color: colors.accent }]}>接管</Text>
                        <ChevronIcon size={11} color={colors.accent} direction="right" />
                      </View>
                    </Pressable>
                  ) : null}
                </View>
              ) : null}
            </View>

            {runtime.phase === 'waiting_approval' && runtime.pendingNonce ? (
              <View
                accessibilityLiveRegion="polite"
                style={[styles.floatingCard, { backgroundColor: colors.surface }]}
              >
                <View style={[styles.confirmTag, { backgroundColor: colors.accentSoft }]}>
                  <View style={[styles.confirmTagDot, { backgroundColor: colors.accent }]} />
                  <Text style={[styles.confirmTagText, { color: colors.accent }]}>等待确认</Text>
                </View>
                <Text style={[styles.confirmTitle, { color: colors.text }]}>
                  {toolDisplayName(runtime.pendingTool ?? '')}
                </Text>
                {runtime.pendingTarget ? (
                  <Text selectable style={[styles.confirmDesc, { color: colors.muted }]}>
                    {cleanUserTarget(runtime.pendingTarget)}
                  </Text>
                ) : null}
                {runtime.pendingArgs && runtime.pendingArgs !== '无额外参数' ? (
                  <Text selectable style={[styles.confirmArgs, { color: colors.muted }]}>
                    {runtime.pendingArgs}
                  </Text>
                ) : null}
                <View style={styles.confirmActions}>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel="拒绝工具执行"
                    disabled={busy}
                    onPress={() => handleDecision('reject')}
                    style={[styles.confirmPill, { backgroundColor: colors.surfaceAlt }]}
                  >
                    <Text style={[styles.confirmRejectText, { color: colors.text }]}>拒绝</Text>
                  </Pressable>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel="允许工具执行"
                    disabled={busy}
                    onPress={() => handleDecision('approve')}
                    style={[styles.confirmPill, { backgroundColor: colors.accentSoft }]}
                  >
                    <Text style={[styles.confirmApproveText, { color: colors.accent }]}>
                      允许执行
                    </Text>
                  </Pressable>
                </View>
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="开启极速模式默认允许后续操作"
                  disabled={busy}
                  onPress={() => handleSelectApprovalMode('turbo')}
                  style={styles.confirmTurboLink}
                >
                  <BoltIcon size={13} color={colors.warningBorder} />
                  <Text style={[styles.confirmTurboText, { color: colors.muted }]}>
                    切换「极速」默认允许全部操作
                  </Text>
                </Pressable>
              </View>
            ) : runtime.streamingText ? (
              <StreamingMarkdown
                text={runtime.streamingText}
                colors={colors}
                onCopyCode={handleCopyCode}
              />
            ) : null}
          </View>
        ) : null}

        {visibleError ? (
          <View
            accessibilityRole="alert"
            style={[
              styles.errorPill,
              { backgroundColor: colors.dangerSoft ?? colors.surfaceAlt },
            ]}
          >
            <Text style={[styles.errorText, { color: colors.danger }]}>
              {visibleError}
            </Text>
            {budgetPaused && !active && !busy && modelReady ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="继续执行剩余步骤"
                onPress={() => handleSend('请接着刚才的进度继续完成剩余步骤')}
                style={[styles.errorRetryBtn, { backgroundColor: colors.accent }]}
              >
                <Text style={[styles.errorRetryText, styles.onAccentText]}>继续执行</Text>
              </Pressable>
            ) : lastUserMessage && !active && !busy && modelReady ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="重试上一条消息"
                onPress={() => handleSend(lastUserMessage.text)}
                style={[styles.errorRetryBtn, { backgroundColor: colors.surface }]}
              >
                <Text style={[styles.errorRetryText, { color: colors.text }]}>重试</Text>
              </Pressable>
            ) : null}
          </View>
        ) : null}
      </ScrollView>

      {/* Bottom-First Floating Pill Composer */}
      <View
        style={[
          styles.composerArea,
          !isWelcome && {
            backgroundColor: colors.background,
            borderTopWidth: StyleSheet.hairlineWidth,
            borderTopColor: colors.border,
          },
        ]}
      >
        <View style={styles.quickChipsRow}>
          <Pressable
            accessibilityRole="switch"
            accessibilityLabel="切换是否携带偏好记忆"
            accessibilityState={{ checked: includeMemory && memoryCount > 0 }}
            onPress={() => {
              if (memoryCount === 0) onOpenSettings();
              else setIncludeMemory(v => !v);
            }}
            style={[
              styles.quickChip,
              {
                backgroundColor:
                  includeMemory && memoryCount > 0 ? colors.accentSoft : colors.surface,
              },
            ]}
          >
            <MemoryIcon
              size={13}
              color={includeMemory && memoryCount > 0 ? colors.accent : colors.muted}
            />
            <Text
              style={[
                styles.quickChipText,
                {
                  color:
                    includeMemory && memoryCount > 0 ? colors.accent : colors.muted,
                },
              ]}
            >
              {memoryCount === 0
                ? '记忆'
                : includeMemory
                  ? `记忆 (${memoryCount})`
                  : '记忆 · 关'}
            </Text>
          </Pressable>

          {onOpenFiles ? (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="打开我的文件"
              onPress={onOpenFiles}
              style={[styles.quickChip, { backgroundColor: colors.surface }]}
            >
              <FolderIcon size={13} color={colors.muted} />
              <Text style={[styles.quickChipText, { color: colors.muted }]}>
                文件 ({workspaceCount})
              </Text>
            </Pressable>
          ) : null}

          <Pressable
            accessibilityRole="button"
            accessibilityLabel="切换对话权限模式"
            onPress={() => setModeMenuOpen(true)}
            style={[
              styles.quickChip,
              styles.permissionChip,
              approvalMode === 'turbo'
                ? {
                    backgroundColor: colors.warningBg,
                    borderColor: colors.warningBorder,
                  }
                : approvalMode === 'auto_safe'
                  ? {
                      backgroundColor: colors.accentSoft,
                      borderColor: colors.accentSoft,
                    }
                  : {
                      backgroundColor: colors.surface,
                      borderColor: colors.border,
                    },
            ]}
          >
            {renderApprovalIcon(
              approvalMode,
              13,
              approvalMode === 'turbo'
                ? colors.warningBorder
                : approvalMode === 'auto_safe'
                  ? colors.accent
                  : colors.muted,
            )}
            <Text
              style={[
                styles.quickChipText,
                {
                  color:
                    approvalMode === 'turbo'
                      ? colors.warningBorder
                      : approvalMode === 'auto_safe'
                        ? colors.accent
                        : colors.muted,
                },
              ]}
            >
              {activeApprovalOption.shortLabel}
            </Text>
            <ChevronIcon
              size={10}
              color={
                approvalMode === 'turbo'
                  ? colors.warningBorder
                  : approvalMode === 'auto_safe'
                    ? colors.accent
                    : colors.muted
              }
              direction="down"
            />
          </Pressable>
        </View>

        <View style={[styles.floatingComposer, { backgroundColor: colors.surface }]}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="打开快捷操作菜单"
            onPress={() => setPlusMenuOpen(true)}
            style={styles.composerPlusBtn}
          >
            <PlusIcon size={18} color={colors.muted} />
          </Pressable>

          <TextInput
            accessibilityLabel="对话输入框"
            value={draft}
            onChangeText={setDraft}
            editable={!busy && !active}
            multiline
            placeholder={isWelcome ? '向 PocketRun 说点什么…' : '继续追问或下达新任务…'}
            placeholderTextColor={colors.muted}
            style={[styles.composerInput, { color: colors.text }]}
          />

          {active ? (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="停止生成"
              onPress={handleStop}
              style={[styles.composerCircleAction, { backgroundColor: colors.surfaceAlt }]}
            >
              <View style={[styles.stopSquare, { backgroundColor: colors.text }]} />
            </Pressable>
          ) : (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="发送消息"
              disabled={busy || !draft.trim() || !config?.hasCredential}
              onPress={() => handleSend()}
              style={[
                styles.composerCircleAction,
                { backgroundColor: colors.accentSoft },
                (busy || !draft.trim() || !config?.hasCredential) && styles.dimmed,
              ]}
            >
              <SendArrowIcon size={17} color={colors.accent} />
            </Pressable>
          )}
        </View>
      </View>

      {/* Horizontal Slide-In Side Drawer Modal */}
      <Modal
        visible={drawerOpen}
        transparent
        statusBarTranslucent
        animationType="none"
        onRequestClose={() => setDrawerOpen(false)}
      >
        <Animated.View style={[styles.drawerBackdrop, { opacity: drawerFade }]}>
          <Animated.View
            style={[
              styles.drawerPanel,
              {
                backgroundColor: colors.surface,
                transform: [{ translateX: drawerSlide }],
              },
            ]}
          >
            <View style={styles.drawerHeader}>
              <PocketRunLogo size={32} dark={Boolean(colors.dark)} />
              <Text style={[styles.drawerBrand, { color: colors.text }]}>PocketRun</Text>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="关闭侧边抽屉"
                onPress={() => setDrawerOpen(false)}
                style={[styles.drawerCloseBtn, { backgroundColor: colors.surfaceAlt }]}
              >
                <CloseIcon size={13} color={colors.muted} />
              </Pressable>
            </View>

            <Pressable
              accessibilityRole="button"
              accessibilityLabel="抽屉新建对话"
              onPress={startNewChat}
              style={[styles.drawerNewBtn, { backgroundColor: colors.accentSoft }]}
            >
              <ComposeIcon size={15} color={colors.accent} />
              <Text style={[styles.drawerNewText, { color: colors.accent }]}>新建对话</Text>
            </Pressable>

            {active ? (
              <View style={[styles.drawerActivePill, { backgroundColor: colors.surfaceAlt }]}>
                <PulseDot color={colors.accent} />
                <Text style={[styles.drawerActiveText, { color: colors.text }]}>
                  后台任务运行中 · {formatTimer(elapsedSec)}
                </Text>
              </View>
            ) : null}

            <Text style={[styles.drawerSectionLabel, { color: colors.muted }]}>
              最近对话（{conversations.length}）
            </Text>

            <ScrollView style={styles.drawerList}>
              {conversations.length === 0 ? (
                <Text style={[styles.drawerEmpty, { color: colors.muted }]}>
                  还没有对话记录
                </Text>
              ) : (
                conversations.map(item => {
                  const selected = item.id === currentId;
                  return (
                    <View
                      key={item.id}
                      style={[
                        styles.drawerItem,
                        selected && { backgroundColor: colors.surfaceAlt },
                      ]}
                    >
                      <Pressable
                        accessibilityRole="button"
                        accessibilityLabel={`切换对话 ${item.title}`}
                        style={styles.drawerItemMain}
                        onPress={async () => {
                          setDrawerOpen(false);
                          stickToBottomRef.current = true;
                          pendingFinalScrollRef.current = true;
                          await loadConversation(item.id);
                        }}
                      >
                        <Text
                          numberOfLines={1}
                          style={[styles.drawerItemTitle, { color: colors.text }]}
                        >
                          {item.title}
                        </Text>
                        <Text
                          numberOfLines={1}
                          style={[styles.drawerItemSub, { color: colors.muted }]}
                        >
                          {item.messageCount} 条消息
                        </Text>
                      </Pressable>
                      <Pressable
                        accessibilityRole="button"
                        accessibilityLabel={`删除对话 ${item.title}`}
                        onPress={() => handleDeleteConversation(item.id)}
                        style={styles.drawerDeleteBtn}
                      >
                        <Text style={[styles.drawerDeleteText, { color: colors.muted }]}>
                          删除
                        </Text>
                      </Pressable>
                    </View>
                  );
                })
              )}
            </ScrollView>

            <View style={[styles.drawerFooter, { borderTopColor: colors.border }]}>
              {onOpenFiles ? (
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="抽屉打开我的文件"
                  onPress={() => {
                    setDrawerOpen(false);
                    onOpenFiles();
                  }}
                  style={styles.drawerNavRow}
                >
                  <View style={styles.drawerNavLeft}>
                    <FolderIcon size={16} color={colors.muted} />
                    <Text style={[styles.drawerNavText, { color: colors.text }]}>
                      我的文件（{workspaceCount}）
                    </Text>
                  </View>
                  <ChevronIcon size={12} color={colors.muted} direction="right" />
                </Pressable>
              ) : null}
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="抽屉打开设置"
                onPress={() => {
                  setDrawerOpen(false);
                  onOpenSettings();
                }}
                style={styles.drawerNavRow}
              >
                <View style={styles.drawerNavLeft}>
                  <SlidersIcon size={16} color={colors.muted} />
                  <Text style={[styles.drawerNavText, { color: colors.text }]}>设置</Text>
                </View>
                <ChevronIcon size={12} color={colors.muted} direction="right" />
              </Pressable>
              {developerMode && onOpenLab ? (
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="抽屉打开开发者实验室"
                  onPress={() => {
                    setDrawerOpen(false);
                    onOpenLab();
                  }}
                  style={styles.drawerNavRow}
                >
                  <Text style={[styles.drawerNavMuted, { color: colors.muted }]}>
                    开发者实验室
                  </Text>
                  <ChevronIcon size={12} color={colors.muted} direction="right" />
                </Pressable>
              ) : null}
            </View>
          </Animated.View>
          <Pressable
            style={styles.drawerScrim}
            onPress={() => setDrawerOpen(false)}
          />
        </Animated.View>
      </Modal>

      {/* Top-Bar Quick Model Switcher Popover Modal */}
      <Modal
        visible={modelMenuOpen}
        transparent
        statusBarTranslucent
        animationType="fade"
        onRequestClose={() => setModelMenuOpen(false)}
      >
        <View style={styles.topPopoverBackdrop}>
          <View
            style={[
              styles.topPopoverCard,
              {
                backgroundColor: colors.surface,
                borderColor: colors.border,
              },
            ]}
          >
            <View style={styles.modeMenuHeader}>
              <Text style={[styles.modeMenuTitle, { color: colors.muted }]}>
                切换 AI 模型
              </Text>
            </View>
            {modelProfiles.length > 0 ? (
              modelProfiles.map(item => (
                <Pressable
                  key={item.id}
                  accessibilityRole="button"
                  accessibilityLabel={`切换模型：${item.name}`}
                  accessibilityState={{ selected: item.active }}
                  onPress={() => handleSwitchModelProfile(item)}
                  style={[
                    styles.modeOptionRow,
                    item.active && { backgroundColor: colors.surfaceAlt },
                  ]}
                >
                  <SparkleIcon
                    size={16}
                    color={item.active ? colors.accent : colors.muted}
                  />
                  <View style={styles.modeOptionBody}>
                    <Text style={[styles.modeOptionTitle, { color: colors.text }]}>
                      {item.name}
                    </Text>
                    <Text
                      numberOfLines={1}
                      style={[styles.modeOptionDesc, { color: colors.muted }]}
                    >
                      {item.model}
                    </Text>
                  </View>
                  {item.active ? <CheckIcon size={15} color={colors.accent} /> : null}
                </Pressable>
              ))
            ) : (
              <View style={styles.modeOptionRow}>
                <SparkleIcon size={16} color={colors.accent} />
                <View style={styles.modeOptionBody}>
                  <Text style={[styles.modeOptionTitle, { color: colors.text }]}>
                    {shortModelLabel(config?.model)}
                  </Text>
                  <Text
                    numberOfLines={1}
                    style={[styles.modeOptionDesc, { color: colors.muted }]}
                  >
                    {config?.model ?? '当前已配置模型'}
                  </Text>
                </View>
                <CheckIcon size={15} color={colors.accent} />
              </View>
            )}
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="前往设置添加或管理模型"
              onPress={() => {
                setModelMenuOpen(false);
                onOpenSettings();
              }}
              style={[styles.popoverFooterAction, { borderTopColor: colors.border }]}
            >
              <SlidersIcon size={15} color={colors.accent} />
              <Text style={[styles.popoverFooterText, { color: colors.accent }]}>
                添加或管理模型
              </Text>
              <ChevronIcon size={11} color={colors.accent} direction="right" />
            </Pressable>
          </View>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="关闭模型菜单"
            style={styles.modeMenuScrim}
            onPress={() => setModelMenuOpen(false)}
          />
        </View>
      </Modal>

      {/* Composer '+' Quick Actions Popover Modal */}
      <Modal
        visible={plusMenuOpen}
        transparent
        statusBarTranslucent
        animationType="fade"
        onRequestClose={() => setPlusMenuOpen(false)}
      >
        <View style={styles.modeMenuBackdrop}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="关闭快捷菜单"
            style={styles.modeMenuScrim}
            onPress={() => setPlusMenuOpen(false)}
          />
          <View
            style={[
              styles.modeMenuCard,
              {
                backgroundColor: colors.surface,
                borderColor: colors.border,
              },
            ]}
          >
            <View style={styles.modeMenuHeader}>
              <Text style={[styles.modeMenuTitle, { color: colors.muted }]}>
                快捷操作
              </Text>
            </View>
            {onOpenFiles ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="快捷菜单打开我的文件"
                onPress={() => {
                  setPlusMenuOpen(false);
                  onOpenFiles();
                }}
                style={styles.modeOptionRow}
              >
                <FolderIcon size={17} color={colors.accent} />
                <View style={styles.modeOptionBody}>
                  <Text style={[styles.modeOptionTitle, { color: colors.text }]}>
                    我的文件
                  </Text>
                  <Text style={[styles.modeOptionDesc, { color: colors.muted }]}>
                    查看或新建笔记与文档（{workspaceCount} 项）
                  </Text>
                </View>
                <ChevronIcon size={12} color={colors.muted} direction="right" />
              </Pressable>
            ) : null}
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="快捷菜单打开手机分身"
              onPress={() => {
                setPlusMenuOpen(false);
                handleOpenVirtualDisplay();
              }}
              style={styles.modeOptionRow}
            >
              <PhoneScreenIcon size={17} color={colors.accent} />
              <View style={styles.modeOptionBody}>
                <Text style={[styles.modeOptionTitle, { color: colors.text }]}>
                  后台手机分身
                </Text>
                <Text style={[styles.modeOptionDesc, { color: colors.muted }]}>
                  {readiness?.displayReady
                    ? '实时预览并可随时直接点击接管'
                    : '完成配对后可让 AI 在后台操作任意应用'}
                </Text>
              </View>
              <ChevronIcon size={12} color={colors.muted} direction="right" />
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="快捷菜单管理偏好记忆与模型"
              onPress={() => {
                setPlusMenuOpen(false);
                onOpenSettings();
              }}
              style={styles.modeOptionRow}
            >
              <SlidersIcon size={17} color={colors.accent} />
              <View style={styles.modeOptionBody}>
                <Text style={[styles.modeOptionTitle, { color: colors.text }]}>
                  模型与偏好设置
                </Text>
                <Text style={[styles.modeOptionDesc, { color: colors.muted }]}>
                  管理已保存的 AI 模型与个人偏好记忆
                </Text>
              </View>
              <ChevronIcon size={12} color={colors.muted} direction="right" />
            </Pressable>
          </View>
        </View>
      </Modal>

      {/* Permission Mode Floating Popover Modal */}
      <Modal
        visible={modeMenuOpen}
        transparent
        statusBarTranslucent
        animationType="fade"
        onRequestClose={() => setModeMenuOpen(false)}
      >
        <View style={styles.modeMenuBackdrop}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="关闭权限菜单"
            style={styles.modeMenuScrim}
            onPress={() => setModeMenuOpen(false)}
          />
          <View
            style={[
              styles.modeMenuCard,
              {
                backgroundColor: colors.surface,
                borderColor: colors.border,
              },
            ]}
          >
            <View style={styles.modeMenuHeader}>
              <Text style={[styles.modeMenuTitle, { color: colors.muted }]}>
                当前对话权限
              </Text>
            </View>
            {APPROVAL_MODE_OPTIONS.map(opt => {
              const selected = opt.id === approvalMode;
              const iconColor =
                opt.id === 'turbo'
                  ? colors.warningBorder
                  : selected
                    ? colors.accent
                    : colors.muted;
              return (
                <Pressable
                  key={opt.id}
                  accessibilityRole="button"
                  accessibilityLabel={`切换权限模式：${opt.label}`}
                  accessibilityState={{ selected }}
                  onPress={() => handleSelectApprovalMode(opt.id)}
                  style={[
                    styles.modeOptionRow,
                    selected && { backgroundColor: colors.surfaceAlt },
                  ]}
                >
                  <View style={styles.modeOptionIconWrap}>
                    {renderApprovalIcon(opt.id, 17, iconColor)}
                  </View>
                  <View style={styles.modeOptionBody}>
                    <View style={styles.modeOptionTitleRow}>
                      <Text style={[styles.modeOptionTitle, { color: colors.text }]}>
                        {opt.label}
                      </Text>
                      {opt.badge ? (
                        <View
                          style={[
                            styles.modeOptionBadge,
                            {
                              backgroundColor:
                                opt.id === 'turbo' ? colors.warningBg : colors.surfaceAlt,
                            },
                          ]}
                        >
                          <Text
                            style={[
                              styles.modeOptionBadgeText,
                              {
                                color:
                                  opt.id === 'turbo' ? colors.warningBorder : colors.muted,
                              },
                            ]}
                          >
                            {opt.badge}
                          </Text>
                        </View>
                      ) : null}
                    </View>
                    <Text style={[styles.modeOptionDesc, { color: colors.muted }]}>
                      {opt.desc}
                    </Text>
                  </View>
                  {selected ? <CheckIcon size={15} color={colors.accent} /> : null}
                </Pressable>
              );
            })}
          </View>
        </View>
      </Modal>

      <VirtualDisplaySheet
        visible={vdSheetOpen}
        displayId={readiness?.displayId ?? null}
        previewUri={previewUri}
        agentActive={active}
        onStopAgent={handleStop}
        colors={colors}
        onClose={() => setVdSheetOpen(false)}
        onPreviewUpdated={uri => setPreviewUri(uri)}
        onReleased={() => {
          setPreviewUri(null);
          refreshAll(currentIdRef.current);
        }}
      />

      <ArtifactSheet
        visible={artifactPath !== null}
        filePath={artifactPath}
        colors={colors}
        onClose={() => setArtifactPath(null)}
        onCopy={text => copyText(text)}
      />

      <WirelessSetupSheet
        visible={setupSheetOpen}
        colors={colors}
        onClose={() => setSetupSheetOpen(false)}
        onReady={() => refreshMetadata()}
        onOpenLab={developerMode ? onOpenLab : undefined}
      />
    </RootContainer>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1 },
  topBar: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 14,
    paddingTop: 8,
    paddingBottom: 6,
    gap: 8,
  },
  circleBtn: {
    width: 40,
    height: 40,
    borderRadius: 20,
    alignItems: 'center',
    justifyContent: 'center',
    shadowColor: '#0F172A',
    shadowOpacity: 0.06,
    shadowRadius: 8,
    shadowOffset: { width: 0, height: 2 },
    elevation: 2,
  },
  topCenterPills: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  topPill: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 20,
    gap: 6,
    maxWidth: 150,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 6,
    shadowOffset: { width: 0, height: 2 },
    elevation: 1,
  },
  topDot: { width: 7, height: 7, borderRadius: 4 },
  topPillText: { fontSize: 13, fontWeight: '500', flexShrink: 1 },
  feed: { flex: 1 },
  feedContent: { paddingHorizontal: 18, paddingTop: 10, paddingBottom: 24, gap: 18 },
  feedContentWelcome: { flexGrow: 1, justifyContent: 'center', paddingBottom: 40 },
  adbReminderBar: {
    flexDirection: 'row',
    alignItems: 'center',
    marginHorizontal: 16,
    marginTop: 2,
    marginBottom: 4,
    paddingHorizontal: 14,
    paddingVertical: 9,
    borderRadius: 14,
    gap: 8,
  },
  adbReminderText: { flex: 1, fontSize: 12.5 },
  adbReminderAction: { fontSize: 12.5, fontWeight: '600' },
  welcome: { alignItems: 'center', gap: 12, paddingHorizontal: 8 },
  welcomeHeading: { fontSize: 25, fontWeight: '700', marginTop: 6, letterSpacing: -0.3 },
  welcomeSub: { fontSize: 14, textAlign: 'center', marginBottom: 10 },
  chips: { width: '100%', gap: 10, marginTop: 4 },
  suggestionPill: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 24,
    paddingHorizontal: 14,
    paddingVertical: 12,
    gap: 12,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 10,
    shadowOffset: { width: 0, height: 2 },
    elevation: 1,
  },
  suggestionIconBadge: {
    width: 32,
    height: 32,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  suggestionText: { flex: 1, fontSize: 14.5, fontWeight: '500' },
  userRow: { alignItems: 'flex-end' },
  userPill: {
    maxWidth: '84%',
    borderRadius: 20,
    paddingHorizontal: 16,
    paddingVertical: 11,
  },
  userPillText: { fontSize: 15, lineHeight: 22 },
  assistantFlow: { gap: 12 },
  traceBlock: { gap: 6 },
  traceSummaryRow: {
    alignSelf: 'flex-start',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    paddingVertical: 2,
  },
  traceSummaryText: { fontSize: 13, fontWeight: '500' },
  timelineList: {
    borderLeftWidth: 1.5,
    paddingLeft: 12,
    marginLeft: 7,
    gap: 8,
  },
  timelineItem: { fontSize: 13.5, lineHeight: 20 },
  liveProgressBlock: { gap: 8 },
  liveHeaderRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  liveTitleLeft: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  liveTitle: { fontSize: 15, fontWeight: '600' },
  liveTimerRow: { flexDirection: 'row', alignItems: 'center', gap: 5 },
  liveTimer: { fontSize: 13 },
  miniVdStrip: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 14,
    padding: 8,
    gap: 12,
    marginTop: 2,
  },
  miniVdThumb: {
    width: 36,
    height: 60,
    borderRadius: 7,
  },
  miniVdMeta: { flex: 1, gap: 2 },
  miniVdLabel: { fontSize: 14, fontWeight: '600' },
  miniVdSub: { fontSize: 12 },
  miniVdLink: { fontSize: 13.5, fontWeight: '600' },
  inlineLinkRow: { flexDirection: 'row', alignItems: 'center', gap: 4, paddingRight: 2 },
  floatingCard: {
    borderRadius: 22,
    padding: 18,
    gap: 10,
    shadowColor: '#0F172A',
    shadowOpacity: 0.06,
    shadowRadius: 16,
    shadowOffset: { width: 0, height: 6 },
    elevation: 3,
  },
  confirmTag: {
    alignSelf: 'flex-start',
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 12,
    paddingHorizontal: 10,
    paddingVertical: 4,
    gap: 6,
  },
  confirmTagDot: { width: 6, height: 6, borderRadius: 3 },
  confirmTagText: { fontSize: 12, fontWeight: '600' },
  confirmTitle: { fontSize: 17, fontWeight: '700' },
  confirmDesc: { fontSize: 14, lineHeight: 21 },
  confirmArgs: { fontSize: 12.5, lineHeight: 18, fontFamily: 'monospace' },
  confirmActions: { flexDirection: 'row', gap: 10, marginTop: 4 },
  confirmPill: {
    flex: 1,
    minHeight: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  confirmRejectText: { fontSize: 14.5, fontWeight: '500' },
  confirmApproveText: { fontSize: 14.5, fontWeight: '600' },
  confirmTurboLink: {
    alignSelf: 'center',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    paddingVertical: 4,
    paddingHorizontal: 8,
  },
  confirmTurboText: { fontSize: 12.5, fontWeight: '500' },
  artifactCard: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    paddingHorizontal: 14,
    paddingVertical: 12,
    gap: 12,
    shadowColor: '#0F172A',
    shadowOpacity: 0.05,
    shadowRadius: 12,
    shadowOffset: { width: 0, height: 4 },
    elevation: 2,
  },
  artifactIconCircle: {
    width: 36,
    height: 36,
    borderRadius: 18,
    alignItems: 'center',
    justifyContent: 'center',
  },
  artifactMeta: { flex: 1, gap: 2 },
  artifactTitle: { fontSize: 14.5, fontWeight: '600', fontFamily: 'monospace' },
  artifactSub: { fontSize: 12.5 },
  artifactAction: { fontSize: 13.5, fontWeight: '600' },
  msgActionRow: { flexDirection: 'row', alignItems: 'center', gap: 8, marginTop: -2 },
  msgActionBtn: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    paddingVertical: 4,
    paddingRight: 4,
  },
  msgActionText: { fontSize: 12.5, fontWeight: '500' },
  msgTokenMeta: { fontSize: 12 },
  errorPill: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
  },
  errorText: { flex: 1, fontSize: 13.5, lineHeight: 20 },
  errorRetryBtn: {
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 6,
  },
  errorRetryText: { fontSize: 12.5, fontWeight: '600' },
  onAccentText: { color: '#FFFFFF' },
  composerArea: {
    paddingHorizontal: 14,
    paddingTop: 6,
    paddingBottom: 12,
    gap: 8,
  },
  quickChipsRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  quickChip: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    borderRadius: 18,
    paddingHorizontal: 12,
    paddingVertical: 6,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 6,
    shadowOffset: { width: 0, height: 2 },
    elevation: 1,
  },
  permissionChip: {
    borderWidth: StyleSheet.hairlineWidth,
  },
  quickChipText: { fontSize: 12.5, fontWeight: '500' },
  floatingComposer: {
    flexDirection: 'row',
    alignItems: 'flex-end',
    borderRadius: 28,
    paddingLeft: 8,
    paddingRight: 7,
    paddingVertical: 6,
    gap: 6,
    shadowColor: '#0F172A',
    shadowOpacity: 0.08,
    shadowRadius: 16,
    shadowOffset: { width: 0, height: 4 },
    elevation: 4,
  },
  composerPlusBtn: {
    width: 38,
    height: 38,
    borderRadius: 19,
    alignItems: 'center',
    justifyContent: 'center',
  },
  composerInput: {
    flex: 1,
    minHeight: 38,
    maxHeight: 112,
    fontSize: 15,
    paddingVertical: 8,
  },
  composerCircleAction: {
    width: 38,
    height: 38,
    borderRadius: 19,
    alignItems: 'center',
    justifyContent: 'center',
  },
  stopSquare: { width: 12, height: 12, borderRadius: 2.5 },
  drawerBackdrop: {
    flex: 1,
    flexDirection: 'row',
    backgroundColor: 'rgba(15, 23, 42, 0.28)',
  },
  drawerPanel: {
    width: '80%',
    maxWidth: 320,
    paddingTop: 52,
    paddingBottom: 56,
    paddingHorizontal: 16,
    gap: 12,
  },
  drawerScrim: { flex: 1 },
  drawerHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  drawerBrand: { flex: 1, fontSize: 18, fontWeight: '700' },
  drawerCloseBtn: {
    width: 32,
    height: 32,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  drawerNewBtn: {
    minHeight: 42,
    borderRadius: 21,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 7,
  },
  drawerNewText: { fontSize: 14.5, fontWeight: '600' },
  drawerActivePill: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 9,
    gap: 8,
  },
  drawerActiveText: { fontSize: 13, fontWeight: '500' },
  drawerSectionLabel: { fontSize: 12, fontWeight: '500', paddingHorizontal: 4, marginTop: 2 },
  drawerList: { flex: 1 },
  drawerEmpty: { fontSize: 13.5, paddingHorizontal: 4, paddingVertical: 8 },
  drawerItem: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 10,
    marginBottom: 4,
    gap: 8,
  },
  drawerItemMain: { flex: 1, gap: 2 },
  drawerItemTitle: { fontSize: 14, fontWeight: '500' },
  drawerItemSub: { fontSize: 12 },
  drawerDeleteBtn: { paddingHorizontal: 6, paddingVertical: 4 },
  drawerDeleteText: { fontSize: 12 },
  drawerFooter: {
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingTop: 10,
    gap: 2,
  },
  drawerNavRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 6,
    paddingVertical: 11,
  },
  drawerNavLeft: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  drawerNavText: { fontSize: 14.5, fontWeight: '500' },
  drawerNavMuted: { fontSize: 13.5 },
  topPopoverBackdrop: {
    flex: 1,
    justifyContent: 'flex-start',
    backgroundColor: 'rgba(15, 23, 42, 0.22)',
  },
  topPopoverCard: {
    marginHorizontal: 16,
    marginTop: 94,
    borderRadius: 22,
    borderWidth: StyleSheet.hairlineWidth,
    padding: 12,
    gap: 4,
    shadowColor: '#0F172A',
    shadowOpacity: 0.14,
    shadowRadius: 24,
    shadowOffset: { width: 0, height: 10 },
    elevation: 10,
  },
  popoverFooterAction: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 7,
    borderTopWidth: StyleSheet.hairlineWidth,
    marginTop: 6,
    paddingTop: 12,
    paddingBottom: 4,
  },
  popoverFooterText: { fontSize: 14, fontWeight: '600' },
  modeMenuBackdrop: {
    flex: 1,
    justifyContent: 'flex-end',
    backgroundColor: 'rgba(15, 23, 42, 0.22)',
  },
  modeMenuScrim: { flex: 1 },
  modeMenuCard: {
    marginHorizontal: 16,
    marginBottom: 112,
    borderRadius: 22,
    borderWidth: StyleSheet.hairlineWidth,
    padding: 12,
    gap: 4,
    shadowColor: '#0F172A',
    shadowOpacity: 0.14,
    shadowRadius: 24,
    shadowOffset: { width: 0, height: 10 },
    elevation: 10,
  },
  modeMenuHeader: {
    paddingHorizontal: 10,
    paddingTop: 4,
    paddingBottom: 8,
  },
  modeMenuTitle: { fontSize: 13, fontWeight: '600' },
  modeOptionRow: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 11,
    gap: 12,
  },
  modeOptionIconWrap: {
    width: 24,
    alignItems: 'center',
    justifyContent: 'center',
  },
  modeOptionBody: { flex: 1, gap: 2 },
  modeOptionTitleRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  modeOptionTitle: { fontSize: 15, fontWeight: '600' },
  modeOptionBadge: {
    borderRadius: 8,
    paddingHorizontal: 6,
    paddingVertical: 2,
  },
  modeOptionBadgeText: { fontSize: 11, fontWeight: '600' },
  modeOptionDesc: { fontSize: 12.5, lineHeight: 18 },
  dimmed: { opacity: 0.45 },
});
