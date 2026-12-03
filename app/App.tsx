import { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Animated,
  BackHandler,
  Easing,
  Pressable,
  ScrollView,
  StatusBar,
  StyleSheet,
  Text,
  useColorScheme,
  View,
} from 'react-native';
import {
  SafeAreaProvider,
  useSafeAreaInsets,
} from 'react-native-safe-area-context';
import AdbPanel from './AdbPanel';
import BackendPanel from './BackendPanel';
import DisplayPanel from './DisplayPanel';
import WorkspacePanel from './WorkspacePanel';
import LinuxPanel from './LinuxPanel';
import PtyPanel from './PtyPanel';
import TaskHostPanel from './TaskHostPanel';
import SingleTaskPanel from './SingleTaskPanel';
import AgentLoopPanel from './AgentLoopPanel';
import MemoryPanel from './MemoryPanel';
import CompleteTaskPanel from './CompleteTaskPanel';
import ChatScreen, { type ThemeColors } from './ChatScreen';
import OnboardingScreen from './OnboardingScreen';
import { BackArrowIcon } from './PocketRunIcons';
import WorkspaceFilesScreen from './WorkspaceFilesScreen';
import SettingsScreen from './SettingsScreen';
import NativePocketRunDevice, {
  type DeviceInfo,
} from './specs/NativePocketRunDevice';
import NativeTaskHost from './specs/NativePocketRunTaskHost';

type ScreenKey = 'onboarding' | 'chat' | 'files' | 'settings' | 'lab';

export default function App() {
  return (
    <SafeAreaProvider>
      <PocketRunShell />
    </SafeAreaProvider>
  );
}

function PocketRunShell() {
  const insets = useSafeAreaInsets();
  const dark = useColorScheme() === 'dark';
  const colors: ThemeColors = dark
    ? {
        dark: true,
        background: '#121316',
        groupedBackground: '#121316',
        surface: '#1C1D22',
        surfaceAlt: '#25272E',
        border: 'rgba(255, 255, 255, 0.08)',
        text: '#F3F4F6',
        muted: '#9CA3AF',
        accent: '#93C5FD',
        accentSoft: '#1E3352',
        online: '#4ADE80',
        danger: '#F87171',
        dangerSoft: '#3B1D1D',
        warningBg: '#272013',
        warningBorder: '#D97706',
      }
    : {
        dark: false,
        background: '#FFFFFF',
        groupedBackground: '#F7F9FC',
        surface: '#FFFFFF',
        surfaceAlt: '#F3F5F9',
        border: 'rgba(15, 23, 42, 0.06)',
        text: '#1A1C1E',
        muted: '#747B86',
        accent: '#1967D2',
        accentSoft: '#E4EFFD',
        online: '#16A34A',
        danger: '#DC2626',
        dangerSoft: '#FEF2F2',
        warningBg: '#FFFDF5',
        warningBorder: '#D97706',
      };

  const [bootReady, setBootReady] = useState(!NativeTaskHost?.getModelConfiguration);
  const [screen, setScreen] = useState<ScreenKey>('chat');
  const [developerMode, setDeveloperMode] = useState(false);
  const [onboardingStage, setOnboardingStage] = useState<'welcome' | 'model' | 'wireless'>('welcome');
  const [queuedPrompt, setQueuedPrompt] = useState<string | null>(null);
  const [wirelessSignal, setWirelessSignal] = useState(0);
  const chatRevealOpacity = useRef(new Animated.Value(1)).current;
  const chatRevealY = useRef(new Animated.Value(0)).current;
  const subpageAnim = useRef(new Animated.Value(0)).current;

  function openSubpage(target: 'files' | 'settings' | 'lab') {
    subpageAnim.setValue(0);
    setScreen(target);
    Animated.timing(subpageAnim, {
      toValue: 1,
      duration: 210,
      easing: Easing.out(Easing.cubic),
      useNativeDriver: true,
    }).start();
  }

  function handleFinishOnboarding() {
    chatRevealOpacity.setValue(0);
    chatRevealY.setValue(22);
    setScreen('chat');
    Animated.parallel([
      Animated.timing(chatRevealOpacity, {
        toValue: 1,
        duration: 340,
        easing: Easing.out(Easing.cubic),
        useNativeDriver: true,
      }),
      Animated.timing(chatRevealY, {
        toValue: 0,
        duration: 340,
        easing: Easing.out(Easing.cubic),
        useNativeDriver: true,
      }),
    ]).start();
  }

  // Launch true full-screen OOBE onboarding automatically on first run when no model credential is saved.
  useEffect(() => {
    if (!NativeTaskHost?.getModelConfiguration) return;
    let active = true;
    Promise.all([
      NativeTaskHost.getModelConfiguration().catch(() => null),
      NativeTaskHost.getDeveloperMode?.().catch(() => false) ?? Promise.resolve(false),
    ])
      .then(([cfg, dev]) => {
        if (!active) return;
        setDeveloperMode(Boolean(dev));
        if (cfg && !cfg.hasCredential) {
          setOnboardingStage('welcome');
          setScreen('onboarding');
        }
      })
      .finally(() => {
        if (active) setBootReady(true);
      });
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    const sub = BackHandler?.addEventListener?.('hardwareBackPress', () => {
      if (screen === 'files' || screen === 'settings' || screen === 'lab') {
        setScreen('chat');
        return true;
      }
      return false;
    });
    return () => sub?.remove?.();
  }, [screen]);

  const subpageTitle =
    screen === 'files'
      ? '我的文件'
      : screen === 'settings'
        ? '设置'
        : '开发者实验室';

  const outerBg =
    screen === 'chat' || screen === 'onboarding'
      ? colors.background
      : colors.groupedBackground ?? colors.background;

  if (!bootReady) {
    return (
      <View style={[styles.screen, { backgroundColor: colors.background }]}>
        <StatusBar barStyle={dark ? 'light-content' : 'dark-content'} />
      </View>
    );
  }

  const isFullScreenOnboarding = screen === 'onboarding';
  const topPad = isFullScreenOnboarding ? 0 : insets.top;
  const bottomPad = isFullScreenOnboarding ? 0 : insets.bottom;

  return (
    <View
      style={[
        styles.screen,
        {
          backgroundColor: outerBg,
          paddingTop: topPad,
          paddingBottom: bottomPad,
        },
      ]}
    >
      <StatusBar barStyle={dark ? 'light-content' : 'dark-content'} />

      {screen !== 'chat' && !isFullScreenOnboarding ? (
        <View style={styles.subHeader}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="返回对话"
            onPress={() => setScreen('chat')}
            style={[styles.backCircle, { backgroundColor: colors.surface }]}
          >
            <BackArrowIcon size={18} color={colors.text} />
          </Pressable>
          <Text style={[styles.subTitle, { color: colors.text }]}>{subpageTitle}</Text>
          <View style={styles.headerSpacer} />
        </View>
      ) : null}

      <View style={styles.body}>
        <Animated.View
          style={[
            styles.body,
            screen !== 'chat' && styles.hiddenScreen,
            screen === 'chat' && {
              opacity: chatRevealOpacity,
              transform: [{ translateY: chatRevealY }],
            },
          ]}
        >
          <ChatScreen
            colors={colors}
            isVisible={screen === 'chat'}
            developerMode={developerMode}
            openWirelessSignal={wirelessSignal}
            onOpenSettings={() => openSubpage('settings')}
            onOpenFiles={() => openSubpage('files')}
            onOpenLab={developerMode ? () => openSubpage('lab') : undefined}
            onOpenOnboarding={stage => {
              setOnboardingStage(stage ?? 'welcome');
              setScreen('onboarding');
            }}
            initialPrompt={queuedPrompt}
            onConsumeInitialPrompt={() => setQueuedPrompt(null)}
          />
        </Animated.View>
        {isFullScreenOnboarding ? (
          <OnboardingScreen
            colors={colors}
            initialStage={onboardingStage}
            topInset={insets.top}
            bottomInset={insets.bottom}
            onFinish={handleFinishOnboarding}
          />
        ) : screen === 'files' || screen === 'settings' || screen === 'lab' ? (
          <Animated.View
            style={[
              styles.body,
              {
                opacity: subpageAnim,
                transform: [
                  {
                    translateX: subpageAnim.interpolate({
                      inputRange: [0, 1],
                      outputRange: [24, 0],
                    }),
                  },
                ],
              },
            ]}
          >
            {screen === 'files' ? (
              <WorkspaceFilesScreen
                colors={colors}
                developerMode={developerMode}
                onAskInChat={prompt => {
                  setQueuedPrompt(prompt);
                  setScreen('chat');
                }}
              />
            ) : screen === 'settings' ? (
              <SettingsScreen
                colors={colors}
                developerMode={developerMode}
                onDeveloperModeChange={setDeveloperMode}
                onOpenLab={() => openSubpage('lab')}
                onOpenFiles={() => openSubpage('files')}
                onOpenOnboarding={() => {
                  setOnboardingStage('welcome');
                  setScreen('onboarding');
                }}
                onOpenWireless={() => {
                  setScreen('chat');
                  setWirelessSignal(v => v + 1);
                }}
              />
            ) : (
              <LabScreen colors={colors} />
            )}
          </Animated.View>
        ) : null}
      </View>
    </View>
  );
}

export function LabScreen({
  colors,
}: {
  colors: ThemeColors;
}) {
  const [info, setInfo] = useState<DeviceInfo | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  async function readDeviceInfo() {
    if (loading) {
      return;
    }
    setLoading(true);
    setError(null);
    try {
      if (!NativePocketRunDevice) {
        throw new Error('原生模块未注册，请重新执行 Android 构建。');
      }
      setInfo(await NativePocketRunDevice.getDeviceInfo());
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '读取设备信息失败。');
    } finally {
      setLoading(false);
    }
  }

  return (
    <ScrollView contentContainerStyle={styles.labContent}>
      <Text style={[styles.eyebrow, { color: colors.muted }]}>
        PocketRun · 教学实验室（第 1—13 章）
      </Text>
      <Text style={[styles.title, { color: colors.text }]}>读取设备信息</Text>
      <Text style={[styles.lead, { color: colors.muted }]}>
        点击按钮，让 TypeScript 调用 Kotlin，再把结果显示回来。
      </Text>

      <Pressable
        accessibilityRole="button"
        accessibilityLabel="检查设备"
        disabled={loading}
        onPress={readDeviceInfo}
        style={({ pressed }) => [
          styles.button,
          pressed && styles.buttonPressed,
          loading && styles.buttonDisabled,
        ]}
      >
        <Text style={styles.buttonText}>
          {loading ? '读取中…' : '检查设备'}
        </Text>
      </Pressable>

      {loading && <ActivityIndicator accessibilityLabel="正在读取设备信息" />}

      {error && (
        <View style={styles.card}>
          <Text style={styles.errorTitle}>读取失败</Text>
          <Text style={styles.errorText}>{error}</Text>
        </View>
      )}

      {info && (
        <View style={styles.card}>
          <InfoRow label="Android 版本" value={info.androidVersion} />
          <InfoRow label="API Level" value={String(info.apiLevel)} />
          <InfoRow label="ABI" value={info.supportedAbis.join(', ')} />
          <InfoRow label="当前 App UID" value={String(info.appUid)} />
        </View>
      )}

      {!info && !error && !loading && (
        <Text style={[styles.hint, { color: colors.muted }]}>
          尚未读取设备信息。
        </Text>
      )}

      <Text style={[styles.footer, { color: colors.muted }]}>
        UID 是当前应用进程的身份。原生桥接不会让应用获得 shell 或 root 权限。
      </Text>

      <AdbPanel colors={colors} />
      <BackendPanel colors={colors} />
      <DisplayPanel colors={colors} />
      <WorkspacePanel colors={colors} />
      <LinuxPanel colors={colors} />
      <PtyPanel colors={colors} />
      <TaskHostPanel colors={colors} />
      <SingleTaskPanel colors={colors} />
      <AgentLoopPanel colors={colors} />
      <MemoryPanel colors={colors} />
      <CompleteTaskPanel colors={colors} />
    </ScrollView>
  );
}

function InfoRow({ label, value }: { label: string; value: string }) {
  return (
    <View style={styles.row}>
      <Text style={styles.rowLabel}>{label}</Text>
      <Text style={styles.rowValue}>{value}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1 },
  subHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 14,
    paddingTop: 8,
    paddingBottom: 6,
  },
  backCircle: {
    width: 38,
    height: 38,
    borderRadius: 19,
    alignItems: 'center',
    justifyContent: 'center',
    shadowColor: '#0F172A',
    shadowOpacity: 0.06,
    shadowRadius: 8,
    shadowOffset: { width: 0, height: 2 },
    elevation: 2,
  },
  backGlyph: { fontSize: 18, fontWeight: '500' },
  subTitle: { fontSize: 16.5, fontWeight: '700' },
  headerSpacer: { width: 38 },
  body: { flex: 1 },
  hiddenScreen: { display: 'none' },
  labContent: { padding: 24, gap: 16 },
  eyebrow: { fontSize: 14, fontWeight: '600' },
  title: { fontSize: 28, fontWeight: '700' },
  lead: { fontSize: 16, lineHeight: 24 },
  button: {
    minHeight: 48,
    borderRadius: 12,
    paddingHorizontal: 20,
    paddingVertical: 14,
    backgroundColor: '#1967d2',
    alignItems: 'center',
    justifyContent: 'center',
  },
  buttonPressed: { opacity: 0.85 },
  buttonDisabled: { opacity: 0.6 },
  buttonText: { color: '#ffffff', fontSize: 16, fontWeight: '600' },
  card: {
    borderRadius: 16,
    padding: 16,
    backgroundColor: '#f3f5f9',
    gap: 12,
  },
  row: { gap: 4 },
  rowLabel: { fontSize: 13, color: '#6b7280' },
  rowValue: { fontSize: 16, fontWeight: '600', color: '#111827' },
  errorTitle: { fontSize: 16, fontWeight: '700', color: '#b91c1c' },
  errorText: { fontSize: 15, color: '#7f1d1d', lineHeight: 22 },
  hint: { fontSize: 15 },
  footer: { fontSize: 14, lineHeight: 21 },
});
