import { useCallback, useEffect, useRef, useState } from 'react';
import {
  Animated,
  AppState,
  BackHandler,
  Easing,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import type { ThemeColors } from './ChatScreen';
import { PocketRunLogo, WelcomeAtmosphere } from './PocketRunBrand';
import {
  BackArrowIcon,
  ChevronIcon,
  PhoneScreenIcon,
  ShieldIcon,
  SparkleIcon,
} from './PocketRunIcons';
import NativeAdb, { type AdbDiscoveryStatus } from './specs/NativePocketRunAdb';
import NativeTaskHost, {
  type ModelConfiguration,
  type TaskHostReadiness,
} from './specs/NativePocketRunTaskHost';

type OnboardingStage = 'welcome' | 'model' | 'wireless';
type ProtocolType = 'anthropic' | 'openai';

const MODEL_PRESETS: ReadonlyArray<{
  id: string;
  label: string;
  name: string;
  hint: string;
  protocol: ProtocolType;
  endpoint: string;
  model: string;
}> = [
  {
    id: 'zhipu',
    label: '智谱免费',
    name: '智谱 GLM',
    hint: 'open.bigmodel.cn 手机号注册即可免费使用',
    protocol: 'openai',
    endpoint: 'https://open.bigmodel.cn/api/paas/v4',
    model: 'glm-4-flash-250414',
  },
  {
    id: 'qwen',
    label: '通义 Qwen 3.8',
    name: '通义 Qwen 3.8',
    hint: '阿里云百炼新用户送百万免费额度，工具调用强',
    protocol: 'openai',
    endpoint: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    model: 'qwen3.8-flash',
  },
  {
    id: 'modelscope',
    label: '魔搭免费',
    name: '魔搭社区',
    hint: 'modelscope.cn 每日免费 2000 次调用，零账单风险',
    protocol: 'openai',
    endpoint: 'https://api-inference.modelscope.cn/v1',
    model: 'Qwen/Qwen2.5-72B-Instruct',
  },
  {
    id: 'deepseek',
    label: 'DeepSeek',
    name: 'DeepSeek',
    hint: 'platform.deepseek.com 推理与工具调用稳定',
    protocol: 'openai',
    endpoint: 'https://api.deepseek.com/v1',
    model: 'deepseek-chat',
  },
  {
    id: 'siliconflow',
    label: '硅基流动',
    name: '硅基流动',
    hint: 'siliconflow.cn 注册送额度，支持多款开源模型',
    protocol: 'openai',
    endpoint: 'https://api.siliconflow.cn/v1',
    model: 'Qwen/Qwen2.5-7B-Instruct',
  },
  {
    id: 'gemini',
    label: 'Gemini',
    name: 'Gemini',
    hint: 'Google AI Studio 获取免费 Key',
    protocol: 'openai',
    endpoint: 'https://generativelanguage.googleapis.com/v1beta/openai',
    model: 'gemini-2.5-flash',
  },
  {
    id: 'openai',
    label: 'OpenAI',
    name: 'OpenAI',
    hint: '使用 OpenAI 官方或兼容代理 Key',
    protocol: 'openai',
    endpoint: 'https://api.openai.com/v1',
    model: 'gpt-4o-mini',
  },
  {
    id: 'anthropic',
    label: 'Claude',
    name: 'Claude',
    hint: '使用 Anthropic 官方 API Key',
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
          hint: '仅开发调试模式可用',
          protocol: 'anthropic' as ProtocolType,
          endpoint: 'http://127.0.0.1:8790',
          model: 'claude-doubao-seed-2-1-turbo',
        },
      ]
    : []),
];

/**
 * Full-screen consumer onboarding flow:
 * Product Intro -> Step 1 (Choose AI Model & Paste Key) -> Step 2 (Enable Phone Twin) -> Reveal Chat.
 */
export default function OnboardingScreen({
  colors,
  initialStage = 'welcome',
  topInset = 0,
  bottomInset = 0,
  onFinish,
}: {
  colors: ThemeColors;
  initialStage?: OnboardingStage;
  topInset?: number;
  bottomInset?: number;
  onFinish: () => void;
}) {
  const [stage, setStage] = useState<OnboardingStage>(initialStage);
  const stageFade = useRef(new Animated.Value(1)).current;
  const stageY = useRef(new Animated.Value(0)).current;
  const [config, setConfig] = useState<ModelConfiguration | null>(null);
  const [readiness, setReadiness] = useState<TaskHostReadiness | null>(null);

  const transitionTo = useCallback(
    (next: OnboardingStage) => {
      setError(null);
      setNotice(null);
      setStage(next);
      stageFade.setValue(0);
      stageY.setValue(14);
      Animated.parallel([
        Animated.timing(stageFade, {
          toValue: 1,
          duration: 240,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
        Animated.timing(stageY, {
          toValue: 0,
          duration: 240,
          easing: Easing.out(Easing.cubic),
          useNativeDriver: true,
        }),
      ]).start();
    },
    [stageFade, stageY],
  );

  // Step 1: Model form (defaults to free Zhipu GLM-4-Flash)
  const [selectedPresetId, setSelectedPresetId] = useState('zhipu');
  const [protocol, setProtocol] = useState<ProtocolType>('openai');
  const [endpoint, setEndpoint] = useState('https://open.bigmodel.cn/api/paas/v4');
  const [model, setModel] = useState('glm-4-flash-250414');
  const [apiKey, setApiKey] = useState('');
  const [showAdvancedModel, setShowAdvancedModel] = useState(false);

  // Step 2: Phone Twin wireless pairing
  const [discovery, setDiscovery] = useState<AdbDiscoveryStatus | null>(null);
  const [autoPairCode, setAutoPairCode] = useState('');
  const [showManual, setShowManual] = useState(false);
  const [connectPort, setConnectPort] = useState('');
  const [pairPort, setPairPort] = useState('');
  const [pairCode, setPairCode] = useState('');
  const [awaitingConnectPort, setAwaitingConnectPort] = useState(false);

  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const onlineColor = colors.online ?? '#16A34A';
  const groupedBg = colors.groupedBackground ?? colors.background;

  useEffect(() => {
    let active = true;
    Promise.all([
      NativeTaskHost?.getModelConfiguration?.().catch(() => null),
      NativeTaskHost?.getHostReadiness?.().catch(() => null),
    ]).then(([cfg, ready]) => {
      if (!active) return;
      if (cfg) {
        setConfig(cfg);
        if (cfg.hasCredential) {
          setProtocol(cfg.protocol === 'openai' ? 'openai' : 'anthropic');
          setEndpoint(cfg.endpoint);
          setModel(cfg.model);
          const matched = MODEL_PRESETS.find(
            p => p.endpoint === cfg.endpoint && p.protocol === (cfg.protocol === 'openai' ? 'openai' : 'anthropic'),
          );
          if (matched) setSelectedPresetId(matched.id);
        }
      }
      if (ready) setReadiness(ready);
    });
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    const sub = BackHandler?.addEventListener?.('hardwareBackPress', () => {
      if (stage === 'wireless') {
        transitionTo('model');
        return true;
      }
      if (stage === 'model') {
        transitionTo('welcome');
        return true;
      }
      return false;
    });
    return () => sub?.remove?.();
  }, [stage, transitionTo]);

  const pollDiscovery = useCallback(async () => {
    if (!NativeAdb?.getDiscoveryStatus) return;
    try {
      const snap = await NativeAdb.getDiscoveryStatus();
      setDiscovery(snap);
    } catch {
      // Ignore transient discovery errors.
    }
  }, []);

  useEffect(() => {
    if (stage !== 'wireless') return;
    let active = true;
    NativeAdb?.startDiscovery?.().catch(() => {});
    pollDiscovery();
    const timer = setInterval(() => {
      if (active) pollDiscovery();
    }, 1000);
    const appSub = AppState.addEventListener?.('change', state => {
      if (state === 'active' && active) {
        NativeAdb?.startDiscovery?.().catch(() => {});
        pollDiscovery();
      }
    });
    return () => {
      active = false;
      clearInterval(timer);
      appSub?.remove?.();
      NativeAdb?.stopDiscovery?.().catch(() => {});
    };
  }, [stage, pollDiscovery]);

  async function handleSaveModelAndContinue() {
    if (!NativeTaskHost || busy) return;
    if (config?.hasCredential && !apiKey.trim()) {
      transitionTo('wireless');
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const preset = MODEL_PRESETS.find(p => p.id === selectedPresetId);
      if (NativeTaskHost.saveModelProfile) {
        await NativeTaskHost.saveModelProfile(
          preset?.id ?? '',
          preset?.name ?? model.trim(),
          endpoint.trim(),
          model.trim(),
          apiKey.trim(),
          protocol,
        );
        const refreshed = await NativeTaskHost.getModelConfiguration();
        setConfig(refreshed);
      } else {
        const saved = await NativeTaskHost.saveModelConfigurationWithProtocol(
          endpoint.trim(),
          model.trim(),
          apiKey.trim(),
          protocol,
        );
        setConfig(saved);
      }
      setApiKey('');
      transitionTo('wireless');
    } catch (failure) {
      setError(
        failure instanceof Error
          ? failure.message
          : '保存失败，请检查模型地址与有效的 API Key。',
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleOpenSettings() {
    setError(null);
    try {
      await NativeTaskHost?.openWirelessDebuggingSettings?.();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '无法打开系统设置。');
    }
  }

  async function handleStartNotificationPairing() {
    if (busy) return;
    setError(null);
    setNotice(null);
    try {
      const started = await NativeAdb?.startPairingNotification?.();
      await pollDiscovery();
      if (started === false) {
        setNotice('请先允许通知权限，再点一次即可在通知栏输入 6 位码。');
        return;
      }
      setNotice('已开启通知栏配对：进入「使用配对码配对设备」后下拉通知栏输入。');
      await NativeTaskHost?.openWirelessDebuggingSettings?.();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '启动通知栏配对失败。');
    }
  }

  async function connectAndEnterFlow(afterPair = false): Promise<boolean> {
    if (readiness?.displayReady) {
      onFinish();
      return true;
    }
    if (!NativeAdb) return false;
    const backend = await NativeAdb.getBackendStatus().catch(() => null);
    if (!backend?.running) {
      const adbStatus = await NativeAdb.getStatus().catch(() => null);
      if (!adbStatus?.connected) {
        const manualPort = Number.parseInt(connectPort.trim(), 10);
        const hasManualPort = Number.isInteger(manualPort) && manualPort >= 1 && manualPort <= 65535;
        let latest = (await NativeAdb.getDiscoveryStatus?.().catch(() => null)) ?? discovery;
        if (!hasManualPort && (!latest || latest.connectPort <= 0)) {
          for (let attempt = 0; attempt < 4 && (!latest || latest.connectPort <= 0); attempt++) {
            await new Promise<void>(resolve => setTimeout(resolve, 400));
            latest = (await NativeAdb.getDiscoveryStatus?.().catch(() => null)) ?? latest;
          }
        }
        if (latest) setDiscovery(latest);
        const maxConnectAttempts = afterPair ? 3 : 1;
        let lastConnectError: unknown = null;
        let connected = false;

        for (let round = 0; round < maxConnectAttempts && !connected; round++) {
          try {
            if (hasManualPort) {
              setNotice(round === 0 ? '正在连接本机权限…' : '等待系统生效，正在自动重连…');
              await NativeAdb.connect(manualPort);
              connected = true;
            } else if (NativeAdb.connectAuto) {
              setNotice(
                round === 0
                  ? '正在连接本机权限…'
                  : `等待系统生效，正在自动重连（${round + 1}/${maxConnectAttempts}）…`,
              );
              await NativeAdb.connectAuto();
              connected = true;
            } else {
              break;
            }
          } catch (connectErr) {
            lastConnectError = connectErr;
            const errCode = (connectErr as { code?: string } | null)?.code;
            if (!hasManualPort && errCode === 'E_ADB_NO_CONNECT_SERVICE') {
              setAwaitingConnectPort(true);
              setNotice(null);
              setError(null);
              return false;
            }
            if (round + 1 < maxConnectAttempts) {
              setNotice('配对已生效，等待系统载入密钥后自动重试…');
              await new Promise<void>(resolve => setTimeout(resolve, 650 + round * 300));
              const refreshed = await NativeAdb.getDiscoveryStatus?.().catch(() => null);
              if (refreshed) setDiscovery(refreshed);
            }
          }
        }
        if (!connected) {
          if (afterPair && !hasManualPort) {
            setAwaitingConnectPort(true);
            setNotice(null);
            setError(null);
            return false;
          }
          throw lastConnectError instanceof Error
            ? lastConnectError
            : new Error('未能连上无线调试端口，请核对下方「IP 地址和端口」后的 5 位数字。');
        }
      }
      setNotice('正在启动后台服务…');
      await NativeAdb.startBackend();
    }
    setAwaitingConnectPort(false);
    setNotice('正在开启后台手机分身…');
    await NativeAdb.createDemoDisplay();
    NativeTaskHost?.exitSplitScreenIfNeeded?.().catch(() => {});
    onFinish();
    return true;
  }

  const autoConnectRef = useRef<() => void>(() => {});
  autoConnectRef.current = () => {
    if (busy || stage !== 'wireless' || !awaitingConnectPort) return;
    setBusy(true);
    setError(null);
    connectAndEnterFlow(true)
      .catch(failure => {
        setError(failure instanceof Error ? failure.message : '自动连接失败，请手动输入 5 位端口。');
        setNotice(null);
      })
      .finally(() => setBusy(false));
  };

  useEffect(() => {
    if (stage === 'wireless' && awaitingConnectPort && discovery && discovery.connectPort > 0 && !busy) {
      autoConnectRef.current();
    }
  }, [stage, awaitingConnectPort, discovery, busy]);

  async function handlePairAndConnect(codeOverride?: string) {
    if (!NativeAdb?.pairAuto || busy) return;
    const code = (codeOverride ?? autoPairCode).trim();
    if (!/^[0-9]{6}$/.test(code)) {
      setError('请输入 6 位数字配对码。');
      return;
    }
    setBusy(true);
    setError(null);
    setNotice('正在配对并开启手机分身…');
    try {
      let latest = (await NativeAdb.getDiscoveryStatus?.().catch(() => null)) ?? discovery;
      for (let attempt = 0; attempt < 5 && (!latest || latest.pairingPort <= 0); attempt++) {
        await new Promise<void>(resolve => setTimeout(resolve, 400));
        latest = (await NativeAdb.getDiscoveryStatus?.().catch(() => null)) ?? latest;
      }
      if (latest) setDiscovery(latest);
      if (!latest || latest.pairingPort <= 0) {
        setError('未检测到配对弹窗，请先在下方点「使用配对码配对设备」。');
        setNotice(null);
        return;
      }
      await NativeAdb.pairAuto(code);
      setAutoPairCode('');
      await pollDiscovery();
      await connectAndEnterFlow(true);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '配对失败，请确认 6 位码正确且弹窗未关闭。');
      setNotice(null);
    } finally {
      setBusy(false);
    }
  }

  async function handleManualPair() {
    if (!NativeAdb || busy) return;
    const p = Number.parseInt(pairPort.trim(), 10);
    if (!Number.isInteger(p) || p < 1 || p > 65535 || !/^[0-9]{6}$/.test(pairCode.trim())) {
      setError('请输入有效配对端口和 6 位数字配对码。');
      return;
    }
    setBusy(true);
    setError(null);
    setNotice('正在配对…');
    try {
      await NativeAdb.pair(p, pairCode.trim());
      setPairCode('');
      await pollDiscovery();
      await connectAndEnterFlow(true);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '配对失败，请核对端口与配对码。');
      setNotice(null);
    } finally {
      setBusy(false);
    }
  }

  async function handleConnectAndEnter() {
    if (readiness?.displayReady) {
      onFinish();
      return;
    }
    if (!NativeAdb || busy) return;
    setBusy(true);
    setError(null);
    try {
      await connectAndEnterFlow();
    } catch (failure) {
      setError(
        failure instanceof Error
          ? failure.message
          : '开启失败。首次使用请先在上方输入 6 位配对码。',
      );
      setNotice(null);
    } finally {
      setBusy(false);
    }
  }

  const stageAnimStyle = {
    opacity: stageFade,
    transform: [{ translateY: stageY }],
  };

  if (stage === 'welcome') {
    return (
      <View
        style={[
          styles.screen,
          {
            backgroundColor: colors.background,
            paddingTop: topInset,
            paddingBottom: bottomInset,
          },
        ]}
      >
        <WelcomeAtmosphere dark={Boolean(colors.dark)} />
        <View style={styles.topRow}>
          <View style={styles.spacer} />
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="跳过新手引导"
            onPress={onFinish}
            style={styles.skipBtn}
          >
            <Text style={[styles.skipText, { color: colors.muted }]}>跳过</Text>
          </Pressable>
        </View>

        <Animated.View style={[styles.welcomeBody, stageAnimStyle]}>
          <PocketRunLogo size={84} dark={Boolean(colors.dark)} />
          <Text style={[styles.heroTitle, { color: colors.text }]}>你好，PocketRun</Text>
          <Text style={[styles.heroSub, { color: colors.muted }]}>
            装进口袋的个人 AI 助手
          </Text>

          <View style={styles.featureList}>
            <View style={[styles.featureRow, { backgroundColor: colors.surface }]}>
              <View style={[styles.featureIconWrap, { backgroundColor: colors.accentSoft }]}>
                <PhoneScreenIcon size={18} color={colors.accent} />
              </View>
              <View style={styles.featureMeta}>
                <Text style={[styles.featureTitle, { color: colors.text }]}>后台手机分身</Text>
                <Text style={[styles.featureDesc, { color: colors.muted }]}>
                  在独立后台画面操作手机应用，不打扰你正常刷手机
                </Text>
              </View>
            </View>

            <View style={[styles.featureRow, { backgroundColor: colors.surface }]}>
              <View style={[styles.featureIconWrap, { backgroundColor: colors.accentSoft }]}>
                <SparkleIcon size={18} color={colors.accent} />
              </View>
              <View style={styles.featureMeta}>
                <Text style={[styles.featureTitle, { color: colors.text }]}>整理笔记与日常任务</Text>
                <Text style={[styles.featureDesc, { color: colors.muted }]}>
                  查信息、写总结、管理待办与文档，一句话帮你办妥
                </Text>
              </View>
            </View>

            <View style={[styles.featureRow, { backgroundColor: colors.surface }]}>
              <View style={[styles.featureIconWrap, { backgroundColor: colors.accentSoft }]}>
                <ShieldIcon size={18} color={colors.accent} />
              </View>
              <View style={styles.featureMeta}>
                <Text style={[styles.featureTitle, { color: colors.text }]}>隐私存本机，随时接管</Text>
                <Text style={[styles.featureDesc, { color: colors.muted }]}>
                  聊天与凭据仅存本机，执行权限与画面随时由你掌控
                </Text>
              </View>
            </View>
          </View>
        </Animated.View>

        <View style={styles.footerArea}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="开始新手配置"
            onPress={() => transitionTo('model')}
            style={[styles.primaryCta, { backgroundColor: colors.accent }]}
          >
            <Text style={styles.primaryCtaLightText}>开始使用</Text>
          </Pressable>
        </View>
      </View>
    );
  }

  if (stage === 'model') {
    const activePreset = MODEL_PRESETS.find(p => p.id === selectedPresetId) ?? MODEL_PRESETS[0];
    return (
      <View
        style={[
          styles.screen,
          {
            backgroundColor: groupedBg,
            paddingTop: topInset,
            paddingBottom: bottomInset,
          },
        ]}
      >
        <View style={styles.topRow}>
          <View style={styles.topSlotLeft}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="返回欢迎页"
              onPress={() => transitionTo('welcome')}
              style={[styles.backCircle, { backgroundColor: colors.surface }]}
            >
              <BackArrowIcon size={18} color={colors.text} />
            </Pressable>
          </View>
          <View style={[styles.stepPill, { backgroundColor: colors.surface }]}>
            <Text style={[styles.stepPillText, { color: colors.muted }]}>第 1 / 2 步</Text>
          </View>
          <View style={styles.topSlotRight}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="跳过模型配置"
              onPress={() => transitionTo('wireless')}
              style={styles.skipBtn}
            >
              <Text style={[styles.skipText, { color: colors.muted }]}>跳过</Text>
            </Pressable>
          </View>
        </View>

        <Animated.View style={[styles.scroll, stageAnimStyle]}>
          <ScrollView
            style={styles.scroll}
            contentContainerStyle={styles.stepContent}
            keyboardShouldPersistTaps="handled"
          >
            <Text style={[styles.stepTitle, { color: colors.text }]}>选择你的 AI 大脑</Text>
            <Text style={[styles.stepLead, { color: colors.muted }]}>
              {activePreset.hint}
            </Text>

            {error ? (
              <View
                accessibilityRole="alert"
                style={[styles.banner, { backgroundColor: colors.dangerSoft ?? colors.surfaceAlt }]}
              >
                <Text style={[styles.bannerText, { color: colors.danger }]}>{error}</Text>
              </View>
            ) : null}

            <View style={[styles.card, { backgroundColor: colors.surface }]}>
              <ScrollView
                horizontal
                showsHorizontalScrollIndicator={false}
                contentContainerStyle={styles.presetRow}
              >
                {MODEL_PRESETS.map(preset => {
                  const selected = preset.id === selectedPresetId;
                  return (
                    <Pressable
                      key={preset.id}
                      accessibilityRole="button"
                      accessibilityLabel={`引导预设 ${preset.label}`}
                      onPress={() => {
                        setSelectedPresetId(preset.id);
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

              <View style={[styles.inputBox, { backgroundColor: colors.surfaceAlt }]}>
                <Text style={[styles.inputLabel, { color: colors.muted }]}>
                  {config?.hasCredential ? 'API Key · 已安全保存' : 'API Key'}
                </Text>
                <TextInput
                  accessibilityLabel="引导模型 API Key"
                  value={apiKey}
                  onChangeText={setApiKey}
                  autoCapitalize="none"
                  autoCorrect={false}
                  secureTextEntry
                  placeholder={config?.hasCredential ? '已保存，可直接点下一步' : '粘贴你的 API Key'}
                  placeholderTextColor={colors.muted}
                  style={[styles.inputField, { color: colors.text }]}
                />
              </View>

              <Pressable
                accessibilityRole="button"
                accessibilityLabel="展开或收起高级接口设置"
                onPress={() => setShowAdvancedModel(v => !v)}
                style={styles.advancedToggle}
              >
                <Text style={[styles.advancedToggleText, { color: colors.muted }]}>
                  高级接口设置（{model}）
                </Text>
                <ChevronIcon
                  size={11}
                  color={colors.muted}
                  direction={showAdvancedModel ? 'up' : 'down'}
                />
              </Pressable>

              {showAdvancedModel ? (
                <View style={styles.advancedPanel}>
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
                          onPress={() => setProtocol(key)}
                          style={[
                            styles.segmentedItem,
                            active && { backgroundColor: colors.surface },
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

                  <View style={[styles.inputBox, { backgroundColor: colors.surfaceAlt }]}>
                    <Text style={[styles.inputLabel, { color: colors.muted }]}>接口地址</Text>
                    <TextInput
                      accessibilityLabel="引导模型地址"
                      value={endpoint}
                      onChangeText={setEndpoint}
                      autoCapitalize="none"
                      autoCorrect={false}
                      placeholder="https://open.bigmodel.cn/api/paas/v4"
                      placeholderTextColor={colors.muted}
                      style={[styles.inputField, { color: colors.text }]}
                    />
                  </View>

                  <View style={[styles.inputBox, { backgroundColor: colors.surfaceAlt }]}>
                    <Text style={[styles.inputLabel, { color: colors.muted }]}>模型名称</Text>
                    <TextInput
                      accessibilityLabel="引导模型名称"
                      value={model}
                      onChangeText={setModel}
                      autoCapitalize="none"
                      autoCorrect={false}
                      placeholder="glm-4-flash-250414"
                      placeholderTextColor={colors.muted}
                      style={[styles.inputField, { color: colors.text }]}
                    />
                  </View>
                </View>
              ) : null}
            </View>
          </ScrollView>
        </Animated.View>

        <View style={[styles.footerArea, { backgroundColor: groupedBg }]}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="引导保存模型并继续"
            disabled={busy}
            onPress={handleSaveModelAndContinue}
            style={[styles.primaryCta, { backgroundColor: colors.accent }]}
          >
            <Text style={styles.primaryCtaLightText}>
              {busy
                ? '正在保存…'
                : config?.hasCredential && !apiKey.trim()
                  ? '下一步'
                  : '保存并继续'}
            </Text>
          </Pressable>
        </View>
      </View>
    );
  }

  // Stage 2: Phone Twin setup
  const hasConnect = Boolean(discovery && discovery.connectPort > 0);
  const hasPairing = Boolean(discovery && discovery.pairingPort > 0);
  const wirelessDetected = hasConnect || hasPairing;
  const pairedNotice = discovery?.pairingState === 'paired' ? discovery.pairingMessage : null;
  const pairingErr = discovery?.pairingState === 'error' ? discovery.pairingMessage : null;

  return (
    <View
      style={[
        styles.screen,
        {
          backgroundColor: groupedBg,
          paddingTop: topInset,
          paddingBottom: bottomInset,
        },
      ]}
    >
      <View style={styles.topRow}>
        <View style={styles.topSlotLeft}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="返回模型配置"
            onPress={() => transitionTo('model')}
            style={[styles.backCircle, { backgroundColor: colors.surface }]}
          >
            <BackArrowIcon size={18} color={colors.text} />
          </Pressable>
        </View>
        <View style={[styles.stepPill, { backgroundColor: colors.surface }]}>
          <Text style={[styles.stepPillText, { color: colors.muted }]}>第 2 / 2 步</Text>
        </View>
        <View style={styles.topSlotRight}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="跳过无线调试进入应用"
            onPress={onFinish}
            style={styles.skipBtn}
          >
            <Text style={[styles.skipText, { color: colors.muted }]}>稍后再说</Text>
          </Pressable>
        </View>
      </View>

      <Animated.View style={[styles.scroll, stageAnimStyle]}>
        <ScrollView
          style={styles.scroll}
          contentContainerStyle={styles.stepContent}
          keyboardShouldPersistTaps="handled"
        >
          <Text style={[styles.stepTitle, { color: colors.text }]}>开启手机分身</Text>
          <Text style={[styles.stepLead, { color: colors.muted }]}>
            分屏开「无线调试」，填 6 位码即可连接。
          </Text>

          <View style={[styles.card, { backgroundColor: colors.surface }]}>
            <View style={styles.discoveryHeader}>
              <View
                style={[
                  styles.statusDot,
                  {
                    backgroundColor:
                      readiness?.displayReady || wirelessDetected ? onlineColor : colors.accent,
                  },
                ]}
              />
              <Text numberOfLines={1} style={[styles.discoveryTitle, { color: colors.text }]}>
                {readiness?.displayReady
                  ? '后台手机分身已就绪'
                  : hasPairing
                    ? '已检测到配对窗口'
                    : hasConnect
                      ? '系统「无线调试」已就绪'
                      : '先开启系统「无线调试」'}
              </Text>
              {!readiness?.displayReady ? (
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="引导打开无线调试设置"
                  onPress={handleOpenSettings}
                  style={[
                    styles.splitOpenPill,
                    { backgroundColor: wirelessDetected ? colors.surfaceAlt : colors.accent },
                  ]}
                >
                  <Text
                    style={[
                      styles.splitOpenText,
                      wirelessDetected ? { color: colors.accent } : styles.onAccentText,
                    ]}
                  >
                    {wirelessDetected ? '分屏设置' : '去开启'}
                  </Text>
                  <ChevronIcon
                    size={11}
                    color={wirelessDetected ? colors.accent : '#FFFFFF'}
                    direction="right"
                  />
                </Pressable>
              ) : null}
            </View>
          </View>

          {!readiness?.displayReady && awaitingConnectPort && !hasConnect ? (
            <View style={[styles.card, { backgroundColor: colors.accentSoft }]}>
              <View style={styles.discoveryHeader}>
                <View style={[styles.statusDot, { backgroundColor: onlineColor }]} />
                <Text style={[styles.cardTitle, { color: colors.text }]}>
                  配对已成功！再获取一次连接端口即可
                </Text>
              </View>
              <Text style={[styles.stepLead, { color: colors.muted }]}>
                将下方「无线调试」关掉再重开即可自动秒连；或直接填下方「IP 地址和端口」冒号后的 5 位数字：
              </Text>
              <View style={styles.autoPairRow}>
                <TextInput
                  accessibilityLabel="引导配对后输入连接端口"
                  value={connectPort}
                  onChangeText={t => setConnectPort(t.replace(/\D/g, '').slice(0, 5))}
                  keyboardType="number-pad"
                  returnKeyType="done"
                  onSubmitEditing={handleConnectAndEnter}
                  maxLength={5}
                  placeholder="5 位连接端口"
                  placeholderTextColor={colors.muted}
                  style={[
                    styles.autoPairInput,
                    { backgroundColor: colors.surface, color: colors.text },
                  ]}
                />
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="引导配对后立即连接"
                  disabled={busy}
                  onPress={handleConnectAndEnter}
                  style={[
                    styles.autoPairBtn,
                    { backgroundColor: colors.accent },
                    busy && styles.dimmed,
                  ]}
                >
                  <Text style={[styles.autoPairBtnText, styles.onAccentText]}>
                    {busy ? '连接中…' : '立即连接'}
                  </Text>
                </Pressable>
              </View>
            </View>
          ) : null}

          {!readiness?.displayReady ? (
            <View
              style={[
                styles.card,
                { backgroundColor: hasPairing ? colors.accentSoft : colors.surface },
              ]}
            >
              <View style={styles.discoveryHeader}>
                <View
                  style={[
                    styles.statusDot,
                    { backgroundColor: hasPairing ? onlineColor : colors.muted },
                  ]}
                />
                <Text style={[styles.cardTitle, { color: colors.text }]}>
                  {hasPairing
                    ? '输入下方弹窗中的 6 位配对码'
                    : '首次开启 · 点「使用配对码」后输入'}
                </Text>
              </View>
              <View style={styles.autoPairRow}>
                <TextInput
                  accessibilityLabel="引导自动配对码"
                  value={autoPairCode}
                  onChangeText={t => {
                    const digits = t.replace(/\D/g, '').slice(0, 6);
                    setAutoPairCode(digits);
                    if (digits.length === 6 && hasPairing && !busy) {
                      handlePairAndConnect(digits).catch(() => {});
                    }
                  }}
                  keyboardType="number-pad"
                  returnKeyType="done"
                  onSubmitEditing={() => handlePairAndConnect()}
                  maxLength={6}
                  placeholder="6 位配对码"
                  placeholderTextColor={colors.muted}
                  style={[
                    styles.autoPairInput,
                    {
                      backgroundColor: hasPairing ? colors.surface : colors.surfaceAlt,
                      color: colors.text,
                    },
                  ]}
                />
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="引导立即自动配对"
                  disabled={busy}
                  onPress={() => handlePairAndConnect()}
                  style={[
                    styles.autoPairBtn,
                    { backgroundColor: hasPairing ? colors.accent : colors.surfaceAlt },
                    busy && styles.dimmed,
                  ]}
                >
                  <Text
                    style={[
                      styles.autoPairBtnText,
                      hasPairing ? styles.onAccentText : { color: colors.accent },
                    ]}
                  >
                    {busy ? '连接中…' : '配对并开启'}
                  </Text>
                </Pressable>
              </View>
            </View>
          ) : null}

          {notice ? (
            <View style={[styles.banner, { backgroundColor: colors.accentSoft }]}>
              <Text style={[styles.bannerText, { color: colors.accent }]}>{notice}</Text>
            </View>
          ) : null}
          {pairedNotice && !notice ? (
            <View style={[styles.banner, { backgroundColor: colors.accentSoft }]}>
              <Text style={[styles.bannerText, { color: onlineColor }]}>{pairedNotice}</Text>
            </View>
          ) : null}
          {error || pairingErr ? (
            <View
              accessibilityRole="alert"
              style={[styles.banner, { backgroundColor: colors.dangerSoft ?? colors.surfaceAlt }]}
            >
              <Text style={[styles.bannerText, { color: colors.danger }]}>
                {error ?? pairingErr}
              </Text>
            </View>
          ) : null}

          {!readiness?.displayReady ? (
            <View style={styles.altRow}>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="引导切换手动端口"
                onPress={() => setShowManual(v => !v)}
                style={styles.altTrigger}
              >
                <Text style={[styles.altLink, { color: colors.muted }]}>
                  无法分屏或手动连接
                </Text>
                <ChevronIcon
                  size={10}
                  color={colors.muted}
                  direction={showManual ? 'up' : 'down'}
                />
              </Pressable>
            </View>
          ) : null}

          {showManual ? (
            <View style={[styles.card, { backgroundColor: colors.surface }]}>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="引导开启通知栏配对"
                disabled={busy}
                onPress={handleStartNotificationPairing}
                style={[styles.secondaryRowBtn, { backgroundColor: colors.surfaceAlt }]}
              >
                <Text style={[styles.secondaryRowBtnText, { color: colors.text }]}>
                  使用通知栏输入配对码
                </Text>
              </Pressable>
              <View style={styles.manualRow}>
                <TextInput
                  accessibilityLabel="引导连接端口"
                  value={connectPort}
                  onChangeText={setConnectPort}
                  keyboardType="number-pad"
                  placeholder={discovery?.connectPort ? String(discovery.connectPort) : '连接端口'}
                  placeholderTextColor={colors.muted}
                  style={[styles.portInput, { backgroundColor: colors.surfaceAlt, color: colors.text }]}
                />
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="引导使用手动端口连接"
                  disabled={busy}
                  onPress={handleConnectAndEnter}
                  style={[styles.manualBtn, { backgroundColor: colors.accentSoft }]}
                >
                  <Text style={[styles.manualBtnText, { color: colors.accent }]}>连接</Text>
                </Pressable>
              </View>
              <View style={styles.manualRow}>
                <TextInput
                  accessibilityLabel="引导配对端口"
                  value={pairPort}
                  onChangeText={setPairPort}
                  keyboardType="number-pad"
                  placeholder={discovery?.pairingPort ? String(discovery.pairingPort) : '配对端口'}
                  placeholderTextColor={colors.muted}
                  style={[styles.portInput, { backgroundColor: colors.surfaceAlt, color: colors.text }]}
                />
                <TextInput
                  accessibilityLabel="引导六位配对码"
                  value={pairCode}
                  onChangeText={setPairCode}
                  keyboardType="number-pad"
                  maxLength={6}
                  placeholder="6 位配对码"
                  placeholderTextColor={colors.muted}
                  style={[styles.portInput, { backgroundColor: colors.surfaceAlt, color: colors.text }]}
                />
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="引导执行手动配对"
                  disabled={busy}
                  onPress={handleManualPair}
                  style={[styles.manualBtn, { backgroundColor: colors.surfaceAlt }]}
                >
                  <Text style={[styles.manualBtnText, { color: colors.text }]}>配对</Text>
                </Pressable>
              </View>
            </View>
          ) : null}
        </ScrollView>
      </Animated.View>

      {readiness?.displayReady || hasConnect ? (
        <View style={[styles.footerArea, { backgroundColor: groupedBg }]}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="引导一键连接并进入应用"
            disabled={busy}
            onPress={handleConnectAndEnter}
            style={[
              styles.primaryCta,
              {
                backgroundColor:
                  readiness?.displayReady || !hasPairing ? colors.accent : colors.surface,
              },
              busy && styles.dimmed,
            ]}
          >
            <Text
              style={[
                styles.primaryCtaText,
                readiness?.displayReady || !hasPairing
                  ? styles.primaryCtaLightText
                  : { color: colors.text },
              ]}
            >
              {busy
                ? '正在开启…'
                : readiness?.displayReady
                  ? '进入 PocketRun'
                  : '已配对过？直接开启分身'}
            </Text>
          </Pressable>
        </View>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1 },
  topRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 18,
    paddingTop: 10,
    paddingBottom: 6,
  },
  topSlotLeft: { width: 80, alignItems: 'flex-start' },
  topSlotRight: { width: 80, alignItems: 'flex-end' },
  spacer: { width: 38 },
  backCircle: {
    width: 38,
    height: 38,
    borderRadius: 19,
    alignItems: 'center',
    justifyContent: 'center',
  },
  stepPill: {
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 5,
  },
  stepPillText: { fontSize: 12.5, fontWeight: '600' },
  skipBtn: { paddingHorizontal: 8, paddingVertical: 6 },
  skipText: { fontSize: 14, fontWeight: '500' },
  welcomeBody: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 22,
    gap: 12,
  },
  heroTitle: { fontSize: 28, fontWeight: '700', letterSpacing: -0.4, marginTop: 8 },
  heroSub: { fontSize: 15, textAlign: 'center', marginBottom: 14 },
  featureList: { width: '100%', gap: 10 },
  featureRow: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 20,
    paddingHorizontal: 16,
    paddingVertical: 15,
    gap: 14,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 10,
    shadowOffset: { width: 0, height: 2 },
    elevation: 1,
  },
  featureIconWrap: {
    width: 40,
    height: 40,
    borderRadius: 14,
    alignItems: 'center',
    justifyContent: 'center',
  },
  featureMeta: { flex: 1, gap: 3 },
  featureTitle: { fontSize: 15.5, fontWeight: '600' },
  featureDesc: { fontSize: 13, lineHeight: 19 },
  scroll: { flex: 1 },
  stepContent: { paddingHorizontal: 18, paddingTop: 6, paddingBottom: 24, gap: 12 },
  stepTitle: { fontSize: 23, fontWeight: '700', letterSpacing: -0.3 },
  stepLead: { fontSize: 14, lineHeight: 20 },
  card: {
    borderRadius: 22,
    padding: 16,
    gap: 12,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 12,
    shadowOffset: { width: 0, height: 3 },
    elevation: 2,
  },
  cardTitle: { flex: 1, fontSize: 14, fontWeight: '600' },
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
  segmentedText: { fontSize: 13.5, fontWeight: '600' },
  presetRow: { gap: 8, paddingVertical: 2 },
  presetChip: {
    borderRadius: 18,
    paddingHorizontal: 14,
    paddingVertical: 8,
  },
  presetChipText: { fontSize: 13, fontWeight: '600' },
  inputBox: {
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
    gap: 4,
  },
  inputLabel: { fontSize: 12, fontWeight: '500' },
  inputField: { fontSize: 14.5, padding: 0 },
  advancedToggle: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 5,
    paddingVertical: 4,
  },
  advancedToggleText: { fontSize: 12.5, fontWeight: '500' },
  advancedPanel: { gap: 10 },
  discoveryHeader: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  statusDot: { width: 8, height: 8, borderRadius: 4 },
  discoveryTitle: { flex: 1, fontSize: 14.5, fontWeight: '600' },
  splitOpenPill: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    paddingHorizontal: 12,
    paddingVertical: 7,
    gap: 3,
  },
  splitOpenText: { fontSize: 13, fontWeight: '600' },
  onAccentText: { color: '#FFFFFF', fontSize: 13.5, fontWeight: '600' },
  autoPairRow: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  autoPairInput: {
    flex: 1,
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 11,
    fontSize: 17,
    fontWeight: '600',
    letterSpacing: 3,
  },
  autoPairBtn: {
    borderRadius: 20,
    paddingHorizontal: 16,
    paddingVertical: 12,
  },
  autoPairBtnText: { fontSize: 14, fontWeight: '600' },
  altRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    paddingVertical: 4,
  },
  altTrigger: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    paddingVertical: 4,
    paddingHorizontal: 8,
  },
  altLink: { fontSize: 13, fontWeight: '500' },
  secondaryRowBtn: {
    minHeight: 42,
    borderRadius: 14,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 14,
  },
  secondaryRowBtnText: { fontSize: 13.5, fontWeight: '600' },
  manualRow: { flexDirection: 'row', gap: 8, alignItems: 'center' },
  portInput: {
    flex: 1,
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 10,
    fontSize: 14,
  },
  manualBtn: {
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
  },
  manualBtnText: { fontSize: 13.5, fontWeight: '600' },
  banner: {
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
  },
  bannerText: { fontSize: 13.5, lineHeight: 19, fontWeight: '500' },
  footerArea: {
    paddingHorizontal: 18,
    paddingTop: 8,
    paddingBottom: 18,
  },
  primaryCta: {
    minHeight: 50,
    borderRadius: 25,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 20,
  },
  primaryCtaText: { fontSize: 15.5, fontWeight: '600' },
  primaryCtaLightText: { color: '#FFFFFF', fontSize: 15.5, fontWeight: '600' },
  dimmed: { opacity: 0.45 },
});
