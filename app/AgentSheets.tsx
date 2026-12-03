import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Animated,
  AppState,
  Image,
  Keyboard,
  Modal,
  PanResponder,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  Vibration,
  View,
} from 'react-native';
import type { ThemeColors } from './ChatScreen';
import MarkdownView from './MarkdownView';
import {
  BackArrowIcon,
  ChevronIcon,
  CloseIcon,
  CopyIcon,
  HomeIcon,
  KeyboardIcon,
  RefreshIcon,
} from './PocketRunIcons';
import NativeAdb, { type AdbDiscoveryStatus } from './specs/NativePocketRunAdb';
import NativeTaskHost from './specs/NativePocketRunTaskHost';

const VIRTUAL_WIDTH = 720;
const VIRTUAL_HEIGHT = 1280;

function formatByteSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  return `${(bytes / 1024).toFixed(1)} KB`;
}

function clamp(val: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, val));
}

function useKeyboardHeight(active: boolean): number {
  const [height, setHeight] = useState(0);
  useEffect(() => {
    if (!active) {
      setHeight(0);
      return;
    }
    const showSub = Keyboard?.addListener?.('keyboardDidShow', event => {
      setHeight(event?.endCoordinates?.height ?? 0);
    });
    const hideSub = Keyboard?.addListener?.('keyboardDidHide', () => {
      setHeight(0);
    });
    return () => {
      showSub?.remove?.();
      hideSub?.remove?.();
      setHeight(0);
    };
  }, [active]);
  return height;
}

/**
 * Interactive live Virtual Phone Bottom Sheet (Ditto-inspired Takeover):
 * - Auto-streams fresh frames while visible (pauses cleanly when closed or during user input).
 * - Direct touch & swipe injection mapped 1:1 to 720x1280 virtual screen coordinates.
 * - Quick hardware-style nav dock: Back, Home, UTF-8 Text Input, Pause/Live, and Shutdown.
 */
export function VirtualDisplaySheet({
  visible,
  displayId,
  previewUri,
  agentActive = false,
  onStopAgent,
  colors,
  onClose,
  onPreviewUpdated,
  onReleased,
}: {
  visible: boolean;
  displayId: number | null;
  previewUri: string | null;
  agentActive?: boolean;
  onStopAgent?: () => void;
  colors: ThemeColors;
  onClose: () => void;
  onPreviewUpdated: (uri: string) => void;
  onReleased: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const [liveStreaming, setLiveStreaming] = useState(true);
  const [inputOpen, setInputOpen] = useState(false);
  const [textToSend, setTextToSend] = useState('');
  const [statusHint, setStatusHint] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [ripple, setRipple] = useState<{ x: number; y: number } | null>(null);
  const [baseUri, setBaseUri] = useState<string | null>(previewUri);
  const [incomingUri, setIncomingUri] = useState<string | null>(null);
  const baseUriRef = useRef<string | null>(previewUri);
  const rippleAnim = useRef(new Animated.Value(0)).current;
  const frameLayoutRef = useRef({ width: 0, height: 0 });
  const opInFlightRef = useRef(false);
  const userActionPendingRef = useRef(false);
  const liveRef = useRef(true);
  const keyboardHeight = useKeyboardHeight(visible && inputOpen);
  const onlineColor = colors.online ?? '#16A34A';
  const dangerSoft = colors.dangerSoft ?? '#FEF2F2';

  useEffect(() => {
    liveRef.current = true;
    return () => {
      liveRef.current = false;
    };
  }, []);

  const showTouchRipple = useCallback(
    (localX: number, localY: number) => {
      setRipple({ x: localX, y: localY });
      rippleAnim.setValue(0);
      Animated.timing(rippleAnim, {
        toValue: 1,
        duration: 380,
        useNativeDriver: true,
      }).start(() => {
        if (liveRef.current) setRipple(null);
      });
    },
    [rippleAnim],
  );

  const captureOnce = useCallback(
    async (silent = false) => {
      if (!NativeAdb || !displayId || opInFlightRef.current) return;
      opInFlightRef.current = true;
      if (!silent) {
        setBusy(true);
        setError(null);
      }
      try {
        const shot = await NativeAdb.captureScreenshot(displayId);
        if (liveRef.current && shot?.uri) {
          onPreviewUpdated(shot.uri);
        }
      } catch (failure) {
        if (!silent && liveRef.current) {
          setError(failure instanceof Error ? failure.message : '无法刷新画面。');
        }
      } finally {
        opInFlightRef.current = false;
        if (!silent && liveRef.current) setBusy(false);
      }
    },
    [displayId, onPreviewUpdated],
  );

  // Double-buffer frame promotions so Fresco never flashes blank while decoding a new JPEG.
  useEffect(() => {
    if (!previewUri) {
      baseUriRef.current = null;
      setBaseUri(null);
      setIncomingUri(null);
      return;
    }
    if (!baseUriRef.current) {
      baseUriRef.current = previewUri;
      setBaseUri(previewUri);
      setIncomingUri(null);
    } else if (baseUriRef.current !== previewUri) {
      setIncomingUri(previewUri);
    }
  }, [previewUri]);

  // Initial capture & smooth live polling while visible.
  useEffect(() => {
    if (!visible || !displayId) return;
    if (!previewUri) {
      captureOnce(false).catch(() => {});
    }
    if (!liveStreaming) return;
    const timer = setInterval(() => {
      if (liveRef.current && !opInFlightRef.current && !userActionPendingRef.current) {
        captureOnce(true).catch(() => {});
      }
    }, 800);
    return () => clearInterval(timer);
  }, [visible, displayId, previewUri, liveStreaming, captureOnce]);

  const runTakeoverAction = useCallback(
    async (label: string, action: () => Promise<unknown>, settleMs = 240) => {
      if (!displayId) return;
      userActionPendingRef.current = true;
      setError(null);
      setStatusHint(label);
      // Briefly yield if a background frame capture is mid-flight so we never hit E_ADB_BUSY.
      for (let i = 0; i < 12 && opInFlightRef.current; i++) {
        await new Promise<void>(resolve => setTimeout(resolve, 45));
      }
      if (!liveRef.current) return;
      opInFlightRef.current = true;
      try {
        await action();
        if (settleMs > 0) {
          await new Promise<void>(resolve => setTimeout(resolve, settleMs));
        }
      } catch (failure) {
        if (liveRef.current) {
          setError(failure instanceof Error ? failure.message : '接管操作失败，请稍后重试。');
        }
      } finally {
        opInFlightRef.current = false;
        userActionPendingRef.current = false;
        if (liveRef.current) {
          setStatusHint(null);
          captureOnce(true).catch(() => {});
        }
      }
    },
    [displayId, captureOnce],
  );

  const panResponder = useMemo(
    () =>
      PanResponder.create({
        onStartShouldSetPanResponder: () => Boolean(displayId && NativeAdb?.injectAppTap),
        onMoveShouldSetPanResponder: () => Boolean(displayId && NativeAdb?.injectAppSwipe),
        onPanResponderRelease: (evt, gesture) => {
          const { width, height } = frameLayoutRef.current;
          if (!displayId || width <= 0 || height <= 0) return;
          const endX = evt.nativeEvent.locationX;
          const endY = evt.nativeEvent.locationY;
          const startX = endX - gesture.dx;
          const startY = endY - gesture.dy;
          const dist = Math.hypot(gesture.dx, gesture.dy);

          const toVx = (x: number) => clamp(Math.round((x / width) * VIRTUAL_WIDTH), 0, VIRTUAL_WIDTH - 1);
          const toVy = (y: number) => clamp(Math.round((y / height) * VIRTUAL_HEIGHT), 0, VIRTUAL_HEIGHT - 1);

          if (dist < 18) {
            const vx = toVx(endX);
            const vy = toVy(endY);
            try {
              Vibration.vibrate(10);
            } catch {
              // Ignore in test renderer.
            }
            showTouchRipple(endX, endY);
            if (NativeAdb?.injectAppTap) {
              runTakeoverAction('已点击画面', () => NativeAdb!.injectAppTap(displayId, vx, vy), 220).catch(() => {});
            }
          } else if (NativeAdb?.injectAppSwipe) {
            const x1 = toVx(startX);
            const y1 = toVy(startY);
            const x2 = toVx(endX);
            const y2 = toVy(endY);
            runTakeoverAction(
              '已滑动画面',
              () => NativeAdb!.injectAppSwipe(displayId, x1, y1, x2, y2, 320),
              280,
            ).catch(() => {});
          }
        },
      }),
    [displayId, runTakeoverAction, showTouchRipple],
  );

  async function handlePressKey(key: 'BACK' | 'HOME' | 'ENTER') {
    if (!NativeAdb?.injectAppKey || !displayId) return;
    const label = key === 'BACK' ? '已按返回' : key === 'HOME' ? '已回桌面' : '已按回车';
    await runTakeoverAction(label, () => NativeAdb!.injectAppKey(displayId, key), 260);
  }

  async function handleSendText() {
    const clean = textToSend.trim();
    if (!clean || !NativeAdb?.injectAppText || !displayId) return;
    setTextToSend('');
    await runTakeoverAction('已输入文字', () => NativeAdb!.injectAppText(displayId, clean), 240);
  }

  async function handleRelease() {
    if (!NativeAdb || busy) return;
    setBusy(true);
    setError(null);
    userActionPendingRef.current = true;
    for (let i = 0; i < 12 && opInFlightRef.current; i++) {
      await new Promise<void>(resolve => setTimeout(resolve, 45));
    }
    try {
      await NativeAdb.releaseDisplay();
      onReleased();
      onClose();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '关闭分身失败。');
    } finally {
      userActionPendingRef.current = false;
      if (liveRef.current) setBusy(false);
    }
  }

  return (
    <Modal
      visible={visible}
      transparent
      statusBarTranslucent
      animationType="slide"
      onRequestClose={onClose}
    >
      <View style={[styles.backdrop, keyboardHeight > 0 && { paddingBottom: keyboardHeight }]}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="关闭虚拟屏预览遮罩"
          style={styles.backdropDismiss}
          onPress={onClose}
        />
        <View
          style={[
            styles.sheetTall,
            keyboardHeight > 0 && styles.sheetKeyboardOpen,
            { backgroundColor: colors.surface },
          ]}
        >
          <View style={[styles.handle, { backgroundColor: colors.border }]} />
          <View style={styles.sheetHeader}>
            <View style={styles.sheetTitleGroup}>
              <View style={styles.sheetTitleRow}>
                <View
                  style={[
                    styles.statusDot,
                    { backgroundColor: liveStreaming ? onlineColor : colors.muted },
                  ]}
                />
                <Text style={[styles.sheetTitle, { color: colors.text }]}>后台手机分身</Text>
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel={liveStreaming ? '暂停实时刷新' : '恢复实时刷新'}
                  onPress={() => setLiveStreaming(v => !v)}
                  style={[styles.liveBadge, { backgroundColor: colors.surfaceAlt }]}
                >
                  <Text
                    style={[
                      styles.liveBadgeText,
                      { color: liveStreaming ? onlineColor : colors.muted },
                    ]}
                  >
                    {statusHint ?? (liveStreaming ? '实时画面' : '已暂停')}
                  </Text>
                </Pressable>
              </View>
              <Text style={[styles.sheetSub, { color: colors.muted }]}>
                直接点击或滑动画面即可手动接管，不打扰主屏
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="关闭虚拟屏预览"
              onPress={onClose}
              style={[styles.circleClose, { backgroundColor: colors.surfaceAlt }]}
            >
              <CloseIcon size={13} color={colors.muted} />
            </Pressable>
          </View>

          {agentActive ? (
            <View
              style={[
                styles.agentActiveBanner,
                {
                  backgroundColor: colors.warningBg,
                  borderColor: colors.warningBorder,
                },
              ]}
            >
              <View style={styles.agentActiveLeft}>
                <View
                  style={[styles.statusDot, { backgroundColor: colors.warningBorder }]}
                />
                <Text
                  numberOfLines={1}
                  style={[styles.agentActiveText, { color: colors.text }]}
                >
                  AI 正在操作中 · 暂停后可手动接管
                </Text>
              </View>
              {onStopAgent ? (
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="暂停 AI 以便手动接管"
                  onPress={onStopAgent}
                  style={[styles.stopAgentPill, { backgroundColor: colors.surface }]}
                >
                  <Text style={[styles.stopAgentText, { color: colors.warningBorder }]}>
                    暂停 AI
                  </Text>
                </Pressable>
              ) : null}
            </View>
          ) : null}

          {error ? (
            <Text style={[styles.errorLine, { color: colors.danger }]}>{error}</Text>
          ) : null}

          <View style={styles.vdHeroArea}>
            {baseUri ? (
              <View
                accessibilityLabel="虚拟屏触控接管画布"
                onLayout={e => {
                  frameLayoutRef.current = {
                    width: e.nativeEvent.layout.width,
                    height: e.nativeEvent.layout.height,
                  };
                }}
                {...panResponder.panHandlers}
                style={[styles.vdPortraitFrame, { backgroundColor: colors.surfaceAlt }]}
              >
                <Image
                  accessibilityLabel="虚拟屏大屏实时画面"
                  source={{ uri: baseUri }}
                  fadeDuration={0}
                  resizeMode="stretch"
                  style={styles.vdPortraitImage}
                />
                {incomingUri && incomingUri !== baseUri ? (
                  <Image
                    source={{ uri: incomingUri }}
                    fadeDuration={0}
                    resizeMode="stretch"
                    onLoadEnd={() => {
                      if (!liveRef.current) return;
                      baseUriRef.current = incomingUri;
                      setBaseUri(incomingUri);
                      setIncomingUri(null);
                    }}
                    onError={() => {
                      if (liveRef.current) setIncomingUri(null);
                    }}
                    style={[styles.vdPortraitImage, styles.vdOverlayImage]}
                  />
                ) : null}
                {ripple ? (
                  <Animated.View
                    pointerEvents="none"
                    style={[
                      styles.touchRipple,
                      {
                        left: ripple.x - 18,
                        top: ripple.y - 18,
                        borderColor: colors.accent,
                        opacity: rippleAnim.interpolate({
                          inputRange: [0, 1],
                          outputRange: [0.95, 0],
                        }),
                        transform: [
                          {
                            scale: rippleAnim.interpolate({
                              inputRange: [0, 1],
                              outputRange: [0.4, 1.5],
                            }),
                          },
                        ],
                      },
                    ]}
                  />
                ) : null}
              </View>
            ) : (
              <View style={[styles.vdEmptyFrame, { backgroundColor: colors.surfaceAlt }]}>
                {busy ? (
                  <ActivityIndicator size="small" color={colors.accent} />
                ) : (
                  <Text style={[styles.vdEmptyText, { color: colors.muted }]}>
                    正在连接分身画面…
                  </Text>
                )}
              </View>
            )}
          </View>

          {inputOpen ? (
            <View style={[styles.takeoverInputRow, { backgroundColor: colors.surfaceAlt }]}>
              <TextInput
                accessibilityLabel="向手机分身输入文字"
                value={textToSend}
                onChangeText={setTextToSend}
                returnKeyType="send"
                onSubmitEditing={handleSendText}
                placeholder="输入要发送到分身输入框的文字…"
                placeholderTextColor={colors.muted}
                style={[styles.takeoverInput, { color: colors.text }]}
              />
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="发送文字到手机分身"
                disabled={!textToSend.trim()}
                onPress={handleSendText}
                style={[
                  styles.takeoverSendBtn,
                  { backgroundColor: colors.accent },
                  !textToSend.trim() && styles.dimmed,
                ]}
              >
                <Text style={styles.onAccentText}>发送</Text>
              </Pressable>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="在手机分身按下回车"
                onPress={() => handlePressKey('ENTER')}
                style={[styles.takeoverEnterBtn, { backgroundColor: colors.surface }]}
              >
                <Text style={[styles.takeoverEnterText, { color: colors.text }]}>回车</Text>
              </Pressable>
            </View>
          ) : null}

          <View style={styles.takeoverDock}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="手机分身返回"
              onPress={() => handlePressKey('BACK')}
              style={[styles.dockBtn, { backgroundColor: colors.surfaceAlt }]}
            >
              <BackArrowIcon size={15} color={colors.text} />
              <Text style={[styles.dockBtnText, { color: colors.text }]}>返回</Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="手机分身回主页"
              onPress={() => handlePressKey('HOME')}
              style={[styles.dockBtn, { backgroundColor: colors.surfaceAlt }]}
            >
              <HomeIcon size={15} color={colors.text} />
              <Text style={[styles.dockBtnText, { color: colors.text }]}>主页</Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="切换手机分身文字输入栏"
              onPress={() => setInputOpen(v => !v)}
              style={[
                styles.dockBtn,
                { backgroundColor: inputOpen ? colors.accentSoft : colors.surfaceAlt },
              ]}
            >
              <KeyboardIcon size={15} color={inputOpen ? colors.accent : colors.text} />
              <Text
                style={[styles.dockBtnText, { color: inputOpen ? colors.accent : colors.text }]}
              >
                输入
              </Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="刷新虚拟屏画面"
              disabled={busy}
              onPress={() => captureOnce(false)}
              style={[styles.dockBtn, { backgroundColor: colors.surfaceAlt }]}
            >
              <RefreshIcon size={14} color={colors.text} />
              <Text style={[styles.dockBtnText, { color: colors.text }]}>刷新</Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="释放虚拟屏"
              disabled={busy}
              onPress={handleRelease}
              style={[styles.dockBtnDanger, { backgroundColor: dangerSoft }]}
            >
              <Text style={[styles.dockBtnText, { color: colors.danger }]}>关闭</Text>
            </Pressable>
          </View>
        </View>
      </View>
    </Modal>
  );
}

/** 82%-height Bottom Sheet for previewing or editing a workspace file artifact right over Chat. */
export function ArtifactSheet({
  visible,
  filePath,
  colors,
  onClose,
  onCopy,
}: {
  visible: boolean;
  filePath: string | null;
  colors: ThemeColors;
  onClose: () => void;
  onCopy: (text: string) => void;
}) {
  const [content, setContent] = useState('');
  const [bytes, setBytes] = useState(0);
  const [mode, setMode] = useState<'preview' | 'edit'>('preview');
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const keyboardHeight = useKeyboardHeight(visible);

  useEffect(() => {
    if (!visible || !filePath || !NativeTaskHost) return;
    let active = true;
    setLoading(true);
    setError(null);
    setNotice(null);
    setMode(filePath.endsWith('.md') ? 'preview' : 'edit');
    NativeTaskHost.readWorkspaceFileText(filePath)
      .then(res => {
        if (!active) return;
        setContent(res.content);
        setBytes(res.bytes);
      })
      .catch(failure => {
        if (!active) return;
        setError(failure instanceof Error ? failure.message : '读取文件失败。');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [visible, filePath]);

  async function handleSave() {
    if (!NativeTaskHost || !filePath || saving) return;
    setSaving(true);
    setError(null);
    setNotice(null);
    try {
      const saved = await NativeTaskHost.writeWorkspaceFileText(filePath, content);
      setBytes(saved.bytes);
      setNotice('已保存');
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '保存失败。');
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal
      visible={visible}
      transparent
      statusBarTranslucent
      animationType="slide"
      onRequestClose={onClose}
    >
      <View style={[styles.backdrop, { paddingBottom: keyboardHeight }]}>
        <Pressable style={styles.backdropDismiss} onPress={onClose} />
        <View
          style={[
            styles.sheetTall,
            keyboardHeight > 0 && styles.sheetKeyboardOpen,
            { backgroundColor: colors.surface },
          ]}
        >
          <View style={[styles.handle, { backgroundColor: colors.border }]} />
          <View style={styles.sheetHeader}>
            <View style={styles.sheetTitleGroup}>
              <Text numberOfLines={1} style={[styles.sheetTitle, { color: colors.text }]}>
                {filePath ?? '我的文件'}
              </Text>
              <Text style={[styles.sheetSub, { color: colors.muted }]}>
                我的文件 · {formatByteSize(bytes)}
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="关闭产物预览"
              onPress={onClose}
              style={[styles.circleClose, { backgroundColor: colors.surfaceAlt }]}
            >
              <CloseIcon size={13} color={colors.muted} />
            </Pressable>
          </View>

          <View style={[styles.segmentedTrack, { backgroundColor: colors.surfaceAlt }]}>
            <Pressable
              accessibilityRole="button"
              onPress={() => setMode('preview')}
              style={[
                styles.segmentedItem,
                mode === 'preview' && { backgroundColor: colors.surface },
              ]}
            >
              <Text
                style={[
                  styles.segmentedLabel,
                  { color: mode === 'preview' ? colors.text : colors.muted },
                ]}
              >
                阅读视图
              </Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              onPress={() => setMode('edit')}
              style={[
                styles.segmentedItem,
                mode === 'edit' && { backgroundColor: colors.surface },
              ]}
            >
              <Text
                style={[
                  styles.segmentedLabel,
                  { color: mode === 'edit' ? colors.text : colors.muted },
                ]}
              >
                编辑内容
              </Text>
            </Pressable>
          </View>

          {error ? <Text style={[styles.errorLine, { color: colors.danger }]}>{error}</Text> : null}
          {notice ? <Text style={[styles.noticeLine, { color: colors.accent }]}>{notice}</Text> : null}

          <ScrollView
            style={styles.artifactBody}
            contentContainerStyle={styles.artifactBodyContent}
            keyboardShouldPersistTaps="handled"
          >
            {loading ? (
              <ActivityIndicator size="small" color={colors.accent} />
            ) : mode === 'preview' ? (
              <MarkdownView text={content} colors={colors} onCopyCode={onCopy} />
            ) : (
              <TextInput
                accessibilityLabel="产物源码编辑器"
                value={content}
                onChangeText={setContent}
                multiline
                textAlignVertical="top"
                style={[
                  styles.artifactEditor,
                  { backgroundColor: colors.surfaceAlt, color: colors.text },
                ]}
              />
            )}
          </ScrollView>

          <View style={styles.sheetFooterActions}>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="复制产物内容"
              onPress={() => {
                onCopy(content);
                setNotice('已复制到剪贴板');
              }}
              style={[styles.sheetPill, { backgroundColor: colors.surfaceAlt }]}
            >
              <CopyIcon size={14} color={colors.text} />
              <Text style={[styles.sheetPillText, { color: colors.text }]}>复制全文</Text>
            </Pressable>
            {mode === 'edit' ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="保存产物修改"
                disabled={saving}
                onPress={handleSave}
                style={[styles.sheetPill, { backgroundColor: colors.accentSoft }]}
              >
                <Text style={[styles.sheetPillText, { color: colors.accent }]}>
                  {saving ? '保存中…' : '保存'}
                </Text>
              </Pressable>
            ) : null}
          </View>
        </View>
      </View>
    </Modal>
  );
}

/**
 * Consumer-friendly guided Phone Twin (background virtual screen) setup sheet:
 * - Auto-discovers wireless debugging & pairing window via mDNS.
 * - Auto-submits as soon as the 6th digit is entered when pairing window is detected.
 */
export function WirelessSetupSheet({
  visible,
  colors,
  onClose,
  onReady,
  onOpenLab,
}: {
  visible: boolean;
  colors: ThemeColors;
  onClose: () => void;
  onReady: (displayId: number) => void;
  onOpenLab?: () => void;
}) {
  const [discovery, setDiscovery] = useState<AdbDiscoveryStatus | null>(null);
  const [autoPairCode, setAutoPairCode] = useState('');
  const [showAdvanced, setShowAdvanced] = useState(false);
  const [connectPort, setConnectPort] = useState('');
  const [pairPort, setPairPort] = useState('');
  const [pairCode, setPairCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [awaitingConnectPort, setAwaitingConnectPort] = useState(false);
  const [progress, setProgress] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const keyboardHeight = useKeyboardHeight(visible);
  const onlineColor = colors.online ?? '#16A34A';

  const pollDiscovery = useCallback(async () => {
    if (!NativeAdb?.getDiscoveryStatus) return;
    try {
      const snap = await NativeAdb.getDiscoveryStatus();
      setDiscovery(snap);
    } catch {
      // Ignore transient discovery poll errors.
    }
  }, []);

  useEffect(() => {
    if (!visible) return;
    let active = true;
    setError(null);
    setAwaitingConnectPort(false);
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
  }, [visible, pollDiscovery]);

  async function handleOpenSettings() {
    if (!NativeTaskHost) return;
    setError(null);
    try {
      await NativeTaskHost.openWirelessDebuggingSettings();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '无法打开系统设置。');
    }
  }

  async function handleStartNotificationPairing() {
    if (busy) return;
    setError(null);
    setProgress(null);
    try {
      const started = await NativeAdb?.startPairingNotification?.();
      await pollDiscovery();
      if (started === false) {
        setProgress('请先允许通知权限，再点一次即可在通知栏输入 6 位码。');
        return;
      }
      setProgress('已开启通知栏配对：进入「使用配对码配对设备」后下拉通知栏输入。');
      await NativeTaskHost?.openWirelessDebuggingSettings?.();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '启动通知栏配对失败。');
    }
  }

  async function connectAndStartDisplay(afterPair = false): Promise<boolean> {
    if (!NativeAdb) return false;
    const backend = await NativeAdb.getBackendStatus().catch(() => null);
    if (!backend?.running) {
      const adbStatus = await NativeAdb.getStatus().catch(() => null);
      if (!adbStatus?.connected) {
        const manualPort = Number.parseInt(connectPort.trim(), 10);
        const hasManualPort = Number.isInteger(manualPort) && manualPort >= 1 && manualPort <= 65535;
        let latest = (await NativeAdb.getDiscoveryStatus?.().catch(() => null)) ?? discovery;

        if (!hasManualPort && (!latest || latest.connectPort <= 0)) {
          // Give Android 13 mDNS up to 1.6s without resetting mdnsd.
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
              setProgress(round === 0 ? '正在连接本机权限…' : '等待系统生效，正在自动重连…');
              await NativeAdb.connect(manualPort);
              connected = true;
            } else if (NativeAdb.connectAuto) {
              // connectAuto uses discovered mDNS port OR remembered last_connect_port on native side.
              setProgress(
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
              // Android 13 mdnsd slept and dropped _adb-tls-connect._tcp; show instant recovery card.
              setAwaitingConnectPort(true);
              setProgress(null);
              setError(null);
              return false;
            }
            if (round + 1 < maxConnectAttempts) {
              setProgress('配对已生效，等待系统载入密钥后自动重试…');
              await new Promise<void>(resolve => setTimeout(resolve, 650 + round * 300));
              const refreshed = await NativeAdb.getDiscoveryStatus?.().catch(() => null);
              if (refreshed) setDiscovery(refreshed);
            }
          }
        }

        if (!connected) {
          if (afterPair && !hasManualPort) {
            setAwaitingConnectPort(true);
            setProgress(null);
            setError(null);
            return false;
          }
          throw lastConnectError instanceof Error
            ? lastConnectError
            : new Error('未能连上无线调试端口，请核对下方「IP 地址和端口」后的 5 位数字。');
        }
      }
      setProgress('正在启动后台服务…');
      await NativeAdb.startBackend();
    }
    setAwaitingConnectPort(false);
    setProgress('正在开启后台手机分身…');
    const display = await NativeAdb.createDemoDisplay();
    setProgress('手机分身已就绪');
    NativeTaskHost?.exitSplitScreenIfNeeded?.().catch(() => {});
    onReady(display.displayId);
    onClose();
    return true;
  }

  // If pairing succeeded while Android 13 mdnsd had dropped the connect broadcast, auto-connect
  // the instant the user toggles「无线调试」OFF -> ON and a fresh connectPort appears.
  const autoConnectRef = useRef<() => void>(() => {});
  autoConnectRef.current = () => {
    if (busy || !visible || !awaitingConnectPort) return;
    setBusy(true);
    setError(null);
    connectAndStartDisplay(true)
      .catch(failure => {
        setError(failure instanceof Error ? failure.message : '自动连接失败，请手动输入 5 位端口。');
        setProgress(null);
      })
      .finally(() => setBusy(false));
  };

  useEffect(() => {
    if (visible && awaitingConnectPort && discovery && discovery.connectPort > 0 && !busy) {
      autoConnectRef.current();
    }
  }, [visible, awaitingConnectPort, discovery, busy]);

  async function handlePairAndConnect(codeOverride?: string) {
    if (!NativeAdb?.pairAuto || busy) return;
    const code = (codeOverride ?? autoPairCode).trim();
    if (!/^[0-9]{6}$/.test(code)) {
      setError('请输入 6 位数字配对码。');
      return;
    }
    setBusy(true);
    setError(null);
    setProgress('正在配对并开启手机分身…');
    try {
      let latest = (await NativeAdb.getDiscoveryStatus?.().catch(() => null)) ?? discovery;
      for (let attempt = 0; attempt < 5 && (!latest || latest.pairingPort <= 0); attempt++) {
        await new Promise<void>(resolve => setTimeout(resolve, 400));
        latest = (await NativeAdb.getDiscoveryStatus?.().catch(() => null)) ?? latest;
      }
      if (latest) setDiscovery(latest);
      if (!latest || latest.pairingPort <= 0) {
        setError('未检测到配对弹窗，请先在下方点「使用配对码配对设备」。');
        setProgress(null);
        return;
      }
      await NativeAdb.pairAuto(code);
      setAutoPairCode('');
      await pollDiscovery();
      await connectAndStartDisplay(true);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '配对失败，请确认 6 位码正确且弹窗未关闭。');
      setProgress(null);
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
    setProgress('正在配对…');
    try {
      await NativeAdb.pair(p, pairCode.trim());
      setPairCode('');
      await pollDiscovery();
      setProgress('配对成功，正在开启…');
      await connectAndStartDisplay(true);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : '配对失败，请核对端口与配对码。');
      setProgress(null);
    } finally {
      setBusy(false);
    }
  }

  async function handleOneTapConnect() {
    if (!NativeAdb || busy) return;
    setBusy(true);
    setError(null);
    try {
      await connectAndStartDisplay();
    } catch (failure) {
      setError(
        failure instanceof Error
          ? failure.message
          : '开启失败。首次使用请先在上方输入 6 位配对码。',
      );
      setProgress(null);
    } finally {
      setBusy(false);
    }
  }

  const hasConnect = Boolean(discovery && discovery.connectPort > 0);
  const hasPairing = Boolean(discovery && discovery.pairingPort > 0);
  const wirelessDetected = hasConnect || hasPairing;
  const pairedNotice = discovery?.pairingState === 'paired' ? discovery.pairingMessage : null;
  const pairingErr = discovery?.pairingState === 'error' ? discovery.pairingMessage : null;

  return (
    <Modal
      visible={visible}
      transparent
      statusBarTranslucent
      animationType="slide"
      onRequestClose={onClose}
    >
      <View
        style={[
          styles.backdrop,
          keyboardHeight > 0 && styles.backdropKeyboardOpen,
          { paddingBottom: keyboardHeight },
        ]}
      >
        <Pressable style={styles.backdropDismiss} onPress={onClose} />
        <View
          style={[
            styles.sheetCompact,
            keyboardHeight > 0 && styles.sheetKeyboardOpen,
            { backgroundColor: colors.surface },
          ]}
        >
          <View style={[styles.handle, { backgroundColor: colors.border }]} />
          <View style={styles.sheetHeader}>
            <View style={styles.sheetTitleGroup}>
              <Text style={[styles.sheetTitle, { color: colors.text }]}>开启手机分身</Text>
              <Text style={[styles.sheetSub, { color: colors.muted }]}>
                分屏开「无线调试」，填 6 位码自动连
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="关闭虚拟屏连接向导"
              onPress={onClose}
              style={[styles.circleClose, { backgroundColor: colors.surfaceAlt }]}
            >
              <CloseIcon size={13} color={colors.muted} />
            </Pressable>
          </View>

          <ScrollView
            contentContainerStyle={styles.wizardBody}
            keyboardShouldPersistTaps="handled"
          >
            {/* Compact single-row status + split-screen Settings button */}
            <View style={[styles.discoveryCard, { backgroundColor: colors.surfaceAlt }]}>
              <View style={styles.discoveryHeader}>
                <View
                  style={[
                    styles.statusDot,
                    { backgroundColor: wirelessDetected ? onlineColor : colors.accent },
                  ]}
                />
                <Text numberOfLines={1} style={[styles.discoveryTitle, { color: colors.text }]}>
                  {hasPairing
                    ? '已检测到配对窗口'
                    : hasConnect
                      ? '系统「无线调试」已就绪'
                      : '先开启系统「无线调试」'}
                </Text>
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="打开系统无线调试设置"
                  onPress={handleOpenSettings}
                  style={[
                    styles.splitOpenPill,
                    { backgroundColor: wirelessDetected ? colors.surface : colors.accent },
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
              </View>
            </View>

            {/* Paired recovery card when Android 13 mdnsd slept and hid _adb-tls-connect._tcp */}
            {awaitingConnectPort && !hasConnect ? (
              <View style={[styles.autoPairBox, { backgroundColor: colors.accentSoft }]}>
                <View style={styles.discoveryHeader}>
                  <View style={[styles.statusDot, { backgroundColor: onlineColor }]} />
                  <Text style={[styles.autoPairTitle, { color: colors.text }]}>
                    配对已成功！再获取一次连接端口即可
                  </Text>
                </View>
                <Text style={[styles.splitHintText, { color: colors.muted }]}>
                  在下方将「无线调试」关掉再重开即可自动秒连；或直接填下方「IP 地址和端口」冒号后的 5 位数字：
                </Text>
                <View style={styles.autoPairRow}>
                  <TextInput
                    accessibilityLabel="配对后快速输入连接端口"
                    value={connectPort}
                    onChangeText={t => setConnectPort(t.replace(/\D/g, '').slice(0, 5))}
                    keyboardType="number-pad"
                    returnKeyType="done"
                    onSubmitEditing={handleOneTapConnect}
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
                    accessibilityLabel="配对后使用连接端口立即连接"
                    disabled={busy}
                    onPress={handleOneTapConnect}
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

            {/* In-app split-screen 6-digit pairing (auto-submits on 6th digit when pairing window is detected) */}
            <View
              style={[
                styles.autoPairBox,
                { backgroundColor: hasPairing ? colors.accentSoft : colors.surfaceAlt },
              ]}
            >
              <View style={styles.discoveryHeader}>
                <View
                  style={[
                    styles.statusDot,
                    { backgroundColor: hasPairing ? onlineColor : colors.muted },
                  ]}
                />
                <Text style={[styles.autoPairTitle, { color: colors.text }]}>
                  {hasPairing
                    ? '输入下方弹窗中的 6 位配对码'
                    : '首次开启 · 点「使用配对码」后输入'}
                </Text>
              </View>
              <View style={styles.autoPairRow}>
                <TextInput
                  accessibilityLabel="自动配对 6 位配对码"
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
                      backgroundColor: colors.surface,
                      color: colors.text,
                    },
                  ]}
                />
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="使用自动发现端口立即配对"
                  disabled={busy}
                  onPress={() => handlePairAndConnect()}
                  style={[
                    styles.autoPairBtn,
                    { backgroundColor: hasPairing ? colors.accent : colors.surface },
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

            {/* Returning users who already paired just tap once */}
            {hasConnect ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="一键连接并启动虚拟屏"
                disabled={busy}
                onPress={handleOneTapConnect}
                style={[
                  styles.primaryBtn,
                  { backgroundColor: hasPairing ? colors.surfaceAlt : colors.accentSoft },
                  busy && styles.dimmed,
                ]}
              >
                <Text
                  style={[
                    styles.primaryBtnText,
                    { color: hasPairing ? colors.text : colors.accent },
                  ]}
                >
                  {busy ? '正在开启…' : '已配对过？直接开启分身'}
                </Text>
              </Pressable>
            ) : null}

            {progress ? (
              <View style={styles.progressRow}>
                <ActivityIndicator size="small" color={colors.accent} />
                <Text style={[styles.progressText, { color: colors.accent }]}>{progress}</Text>
              </View>
            ) : null}
            {pairedNotice && !progress ? (
              <Text style={[styles.noticeLine, { color: onlineColor }]}>{pairedNotice}</Text>
            ) : null}
            {error || pairingErr ? (
              <Text style={[styles.errorLine, { color: colors.danger }]}>
                {error ?? pairingErr}
              </Text>
            ) : null}

            {/* Quiet fallback link */}
            <View style={styles.altRow}>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="展开或收起手动端口输入"
                onPress={() => setShowAdvanced(v => !v)}
                style={styles.altTrigger}
              >
                <Text style={[styles.wizardLinkText, { color: colors.muted }]}>
                  无法分屏或手动连接
                </Text>
                <ChevronIcon
                  size={10}
                  color={colors.muted}
                  direction={showAdvanced ? 'up' : 'down'}
                />
              </Pressable>
            </View>

            {showAdvanced ? (
              <View style={styles.manualBlock}>
                <Text style={[styles.splitHintText, { color: colors.muted }]}>
                  分屏提示：从最近任务长按 PocketRun 图标选分屏
                </Text>
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="开启通知栏配对并前往无线调试"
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
                    accessibilityLabel="无线调试连接端口"
                    value={connectPort}
                    onChangeText={setConnectPort}
                    keyboardType="number-pad"
                    placeholder={discovery?.connectPort ? String(discovery.connectPort) : '连接端口'}
                    placeholderTextColor={colors.muted}
                    style={[
                      styles.portInput,
                      { backgroundColor: colors.surfaceAlt, color: colors.text },
                    ]}
                  />
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel="使用手动端口连接虚拟屏"
                    disabled={busy}
                    onPress={handleOneTapConnect}
                    style={[styles.manualBtn, { backgroundColor: colors.accentSoft }]}
                  >
                    <Text style={[styles.manualBtnText, { color: colors.accent }]}>连接</Text>
                  </Pressable>
                </View>
                <View style={styles.manualRow}>
                  <TextInput
                    accessibilityLabel="首次配对端口"
                    value={pairPort}
                    onChangeText={setPairPort}
                    keyboardType="number-pad"
                    placeholder={discovery?.pairingPort ? String(discovery.pairingPort) : '配对端口'}
                    placeholderTextColor={colors.muted}
                    style={[
                      styles.portInput,
                      { backgroundColor: colors.surfaceAlt, color: colors.text },
                    ]}
                  />
                  <TextInput
                    accessibilityLabel="首次六位配对码"
                    value={pairCode}
                    onChangeText={setPairCode}
                    keyboardType="number-pad"
                    maxLength={6}
                    placeholder="6 位配对码"
                    placeholderTextColor={colors.muted}
                    style={[
                      styles.portInput,
                      { backgroundColor: colors.surfaceAlt, color: colors.text },
                    ]}
                  />
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel="执行无线配对"
                    disabled={busy}
                    onPress={handleManualPair}
                    style={[styles.manualBtn, { backgroundColor: colors.surfaceAlt }]}
                  >
                    <Text style={[styles.manualBtnText, { color: colors.text }]}>配对</Text>
                  </Pressable>
                </View>
                {onOpenLab ? (
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel="在向导中进入开发者实验室"
                    onPress={() => {
                      onClose();
                      onOpenLab();
                    }}
                    style={styles.labBacklink}
                  >
                    <Text style={[styles.wizardLinkText, { color: colors.muted }]}>
                      高级诊断面板 ›
                    </Text>
                  </Pressable>
                ) : null}
              </View>
            ) : null}
          </ScrollView>
        </View>
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
  backdrop: {
    flex: 1,
    justifyContent: 'flex-end',
    backgroundColor: 'rgba(15, 23, 42, 0.32)',
  },
  backdropKeyboardOpen: {
    justifyContent: 'flex-start',
    paddingTop: 28,
  },
  backdropDismiss: { flex: 1 },
  sheetTall: {
    height: '88%',
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    paddingHorizontal: 18,
    paddingTop: 10,
    paddingBottom: 46,
    gap: 12,
    shadowColor: '#0F172A',
    shadowOpacity: 0.14,
    shadowRadius: 24,
    shadowOffset: { width: 0, height: -6 },
    elevation: 14,
  },
  sheetCompact: {
    maxHeight: '88%',
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    paddingHorizontal: 20,
    paddingTop: 10,
    paddingBottom: 52,
    gap: 12,
    shadowColor: '#0F172A',
    shadowOpacity: 0.14,
    shadowRadius: 24,
    shadowOffset: { width: 0, height: -6 },
    elevation: 14,
  },
  sheetKeyboardOpen: {
    maxHeight: '96%',
    flexShrink: 1,
    paddingBottom: 14,
  },
  handle: {
    alignSelf: 'center',
    width: 38,
    height: 4,
    borderRadius: 2,
    marginBottom: 2,
  },
  sheetHeader: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    justifyContent: 'space-between',
    gap: 12,
  },
  sheetTitleGroup: { flex: 1, gap: 4 },
  sheetTitleRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  statusDot: { width: 8, height: 8, borderRadius: 4 },
  sheetTitle: { fontSize: 18, fontWeight: '700' },
  sheetSub: { fontSize: 13, lineHeight: 18 },
  liveBadge: {
    borderRadius: 10,
    paddingHorizontal: 8,
    paddingVertical: 3,
  },
  liveBadgeText: { fontSize: 11.5, fontWeight: '600' },
  agentActiveBanner: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
    borderRadius: 14,
    borderWidth: StyleSheet.hairlineWidth,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },
  agentActiveLeft: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  agentActiveText: { flex: 1, fontSize: 12.5, fontWeight: '600' },
  stopAgentPill: {
    borderRadius: 12,
    paddingHorizontal: 10,
    paddingVertical: 5,
  },
  stopAgentText: { fontSize: 12, fontWeight: '700' },
  splitHintText: { fontSize: 12, lineHeight: 17, paddingHorizontal: 4 },
  circleClose: {
    width: 34,
    height: 34,
    borderRadius: 17,
    alignItems: 'center',
    justifyContent: 'center',
  },
  vdHeroArea: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    paddingVertical: 2,
  },
  vdPortraitFrame: {
    height: '100%',
    aspectRatio: VIRTUAL_WIDTH / VIRTUAL_HEIGHT,
    maxWidth: '100%',
    borderRadius: 20,
    overflow: 'hidden',
    shadowColor: '#0F172A',
    shadowOpacity: 0.1,
    shadowRadius: 16,
    shadowOffset: { width: 0, height: 4 },
    elevation: 4,
  },
  vdPortraitImage: { width: '100%', height: '100%' },
  vdOverlayImage: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
  },
  touchRipple: {
    position: 'absolute',
    width: 36,
    height: 36,
    borderRadius: 18,
    borderWidth: 2.5,
  },
  vdEmptyFrame: {
    height: '100%',
    aspectRatio: VIRTUAL_WIDTH / VIRTUAL_HEIGHT,
    maxWidth: '100%',
    borderRadius: 20,
    alignItems: 'center',
    justifyContent: 'center',
    padding: 24,
  },
  vdEmptyText: { fontSize: 13.5, textAlign: 'center', lineHeight: 20 },
  takeoverInputRow: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    paddingLeft: 12,
    paddingRight: 6,
    paddingVertical: 5,
    gap: 6,
  },
  takeoverInput: {
    flex: 1,
    fontSize: 14,
    paddingVertical: 6,
  },
  takeoverSendBtn: {
    borderRadius: 12,
    paddingHorizontal: 12,
    paddingVertical: 8,
  },
  takeoverEnterBtn: {
    borderRadius: 12,
    paddingHorizontal: 10,
    paddingVertical: 8,
  },
  takeoverEnterText: { fontSize: 13, fontWeight: '600' },
  takeoverDock: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  dockBtn: {
    flex: 1,
    minHeight: 44,
    borderRadius: 16,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 5,
  },
  dockBtnDanger: {
    minHeight: 44,
    borderRadius: 16,
    paddingHorizontal: 12,
    alignItems: 'center',
    justifyContent: 'center',
  },
  dockBtnText: { fontSize: 12.5, fontWeight: '600' },
  sheetFooterActions: { flexDirection: 'row', gap: 10 },
  sheetPill: {
    flex: 1,
    minHeight: 46,
    borderRadius: 23,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  sheetPillText: { fontSize: 14.5, fontWeight: '600' },
  segmentedTrack: {
    flexDirection: 'row',
    borderRadius: 18,
    padding: 3,
    gap: 4,
  },
  segmentedItem: {
    flex: 1,
    borderRadius: 15,
    paddingVertical: 8,
    alignItems: 'center',
  },
  segmentedLabel: { fontSize: 13.5, fontWeight: '600' },
  artifactBody: { flex: 1 },
  artifactBodyContent: { paddingVertical: 4 },
  artifactEditor: {
    minHeight: 280,
    borderRadius: 16,
    padding: 14,
    fontSize: 13.5,
    lineHeight: 20,
    fontFamily: 'monospace',
  },
  wizardBody: { gap: 12, paddingBottom: 6 },
  discoveryCard: {
    borderRadius: 18,
    paddingHorizontal: 14,
    paddingVertical: 11,
  },
  discoveryHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  discoveryTitle: { flex: 1, fontSize: 14, fontWeight: '600' },
  splitOpenPill: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    paddingHorizontal: 12,
    paddingVertical: 7,
    gap: 3,
  },
  splitOpenText: { fontSize: 13, fontWeight: '600' },
  onAccentText: { color: '#FFFFFF', fontSize: 13, fontWeight: '600' },
  autoPairBox: {
    borderRadius: 18,
    padding: 14,
    gap: 10,
  },
  autoPairTitle: { flex: 1, fontSize: 13.5, fontWeight: '600' },
  autoPairRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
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
  primaryBtn: {
    minHeight: 46,
    borderRadius: 23,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 18,
  },
  primaryBtnText: { fontSize: 14.5, fontWeight: '600' },
  progressRow: { flexDirection: 'row', alignItems: 'center', gap: 8, paddingHorizontal: 4 },
  progressText: { fontSize: 13.5, fontWeight: '500' },
  noticeLine: { fontSize: 13, lineHeight: 19, paddingHorizontal: 4 },
  errorLine: { fontSize: 13, lineHeight: 19, paddingHorizontal: 4 },
  altRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    paddingTop: 2,
  },
  altTrigger: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    paddingVertical: 4,
    paddingHorizontal: 8,
  },
  wizardLinkText: { fontSize: 12.5, fontWeight: '500' },
  manualBlock: { gap: 10 },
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
  labBacklink: { alignSelf: 'center', paddingVertical: 4 },
  dimmed: { opacity: 0.45 },
});
