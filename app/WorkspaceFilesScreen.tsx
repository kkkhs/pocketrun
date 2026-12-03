import { useCallback, useEffect, useRef, useState } from 'react';
import {
  Alert,
  BackHandler,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import type { ThemeColors } from './ChatScreen';
import MarkdownView from './MarkdownView';
import { BackArrowIcon, ChevronIcon, FolderIcon, PlusIcon } from './PocketRunIcons';
import NativeTaskHost from './specs/NativePocketRunTaskHost';
import NativeWorkspace from './specs/NativePocketRunWorkspace';

type FileEntry = { path: string; bytes: number };

const MAX_UTF8_BYTES = 12 * 1024;

function utf8Bytes(value: string): number {
  let bytes = 0;
  for (let i = 0; i < value.length; i++) {
    const code = value.charCodeAt(i);
    if (code < 0x80) bytes += 1;
    else if (code < 0x800) bytes += 2;
    else if (code >= 0xd800 && code <= 0xdbff && i + 1 < value.length) {
      bytes += 4;
      i += 1;
    } else bytes += 3;
  }
  return bytes;
}

function formatSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  return `${(bytes / 1024).toFixed(1)} KB`;
}

export default function WorkspaceFilesScreen({
  colors,
  developerMode = false,
  onAskInChat,
}: {
  colors: ThemeColors;
  developerMode?: boolean;
  onAskInChat: (prompt: string) => void;
}) {
  const [files, setFiles] = useState<FileEntry[]>([]);
  const [editingPath, setEditingPath] = useState<string | null>(null);
  const [isCreating, setIsCreating] = useState(false);
  const [newPathInput, setNewPathInput] = useState('');
  const [content, setContent] = useState('');
  const [viewMode, setViewMode] = useState<'edit' | 'preview'>('edit');
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const live = useRef(true);

  const groupedBg = colors.groupedBackground ?? colors.background;

  const refreshList = useCallback(async () => {
    if (!NativeTaskHost) return;
    try {
      const raw = await NativeTaskHost.listWorkspaceFiles();
      if (!live.current) return;
      const parsed: unknown = JSON.parse(raw);
      const list = Array.isArray(parsed) ? (parsed as FileEntry[]) : [];
      setFiles(developerMode ? list : list.filter(item => item.path !== 'items.csv'));
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '读取文件列表失败。');
      }
    }
  }, [developerMode]);

  useEffect(() => {
    live.current = true;
    refreshList();
    return () => {
      live.current = false;
    };
  }, [refreshList]);

  useEffect(() => {
    const sub = BackHandler?.addEventListener?.('hardwareBackPress', () => {
      if (editingPath !== null || isCreating) {
        setEditingPath(null);
        setIsCreating(false);
        setError(null);
        setNotice(null);
        return true;
      }
      return false;
    });
    return () => sub?.remove?.();
  }, [editingPath, isCreating]);

  async function openFile(path: string) {
    if (!NativeTaskHost || busy) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const file = await NativeTaskHost.readWorkspaceFileText(path);
      if (!live.current) return;
      setIsCreating(false);
      setEditingPath(file.path);
      setContent(file.content);
      setViewMode(file.path.endsWith('.md') ? 'preview' : 'edit');
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '打开文件失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  function startCreate() {
    setError(null);
    setNotice(null);
    setIsCreating(true);
    setEditingPath(null);
    setNewPathInput('notes/plan.md');
    setContent('# 计划\n\n');
    setViewMode('edit');
  }

  async function saveCurrent() {
    if (!NativeTaskHost || busy) return;
    const targetPath = (isCreating ? newPathInput : editingPath ?? '').trim();
    if (!targetPath) {
      setError('请输入文件名，例如 notes/plan.md。');
      return;
    }
    const size = utf8Bytes(content);
    if (size > MAX_UTF8_BYTES) {
      setError(`内容超过 12 KB 上限（当前 ${formatSize(size)}）。`);
      return;
    }
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const saved = await NativeTaskHost.writeWorkspaceFileText(targetPath, content);
      if (!live.current) return;
      setIsCreating(false);
      setEditingPath(saved.path);
      setContent(saved.content);
      setNotice(`已保存 ${saved.path}`);
      await refreshList();
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '保存文件失败，请检查文件名是否合法。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  function confirmDelete(path: string) {
    Alert.alert('删除文件', `确定删除 ${path} 吗？`, [
      { text: '取消', style: 'cancel' },
      {
        text: '删除',
        style: 'destructive',
        onPress: async () => {
          if (!NativeTaskHost) return;
          setBusy(true);
          setError(null);
          setNotice(null);
          try {
            const raw = await NativeTaskHost.deleteWorkspaceFile(path);
            if (!live.current) return;
            const parsed: unknown = JSON.parse(raw);
            const list = Array.isArray(parsed) ? (parsed as FileEntry[]) : [];
            setFiles(developerMode ? list : list.filter(item => item.path !== 'items.csv'));
            if (editingPath === path) {
              setEditingPath(null);
              setIsCreating(false);
              setContent('');
            }
            setNotice(`已删除 ${path}`);
          } catch (failure) {
            if (live.current) {
              setError(failure instanceof Error ? failure.message : '删除文件失败。');
            }
          } finally {
            if (live.current) setBusy(false);
          }
        },
      },
    ]);
  }

  async function initDemoCsv() {
    if (!NativeWorkspace || busy) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await NativeWorkspace.prepareWorkspace();
      await refreshList();
      if (live.current) setNotice('已准备演示文件 items.csv');
    } catch (failure) {
      if (live.current) {
        setError(failure instanceof Error ? failure.message : '初始化演示文件失败。');
      }
    } finally {
      if (live.current) setBusy(false);
    }
  }

  if (editingPath !== null || isCreating) {
    const activeName = isCreating ? newPathInput.trim() || '新建笔记' : editingPath ?? '';
    const currentBytes = utf8Bytes(content);
    return (
      <View style={[styles.container, { backgroundColor: colors.background }]}>
        <View style={styles.editorHeader}>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="返回文件列表"
            onPress={() => {
              setEditingPath(null);
              setIsCreating(false);
              setError(null);
              setNotice(null);
            }}
            style={[styles.softPillBtn, { backgroundColor: colors.surfaceAlt }]}
          >
            <BackArrowIcon size={14} color={colors.text} />
            <Text style={[styles.softPillText, { color: colors.text }]}>列表</Text>
          </Pressable>
          <Text numberOfLines={1} style={[styles.editorTitle, { color: colors.text }]}>
            {activeName}
          </Text>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="保存工作区文件"
            disabled={busy}
            onPress={saveCurrent}
            style={[styles.softPillBtn, { backgroundColor: colors.accentSoft }]}
          >
            <Text style={[styles.softPillText, { color: colors.accent }]}>保存</Text>
          </Pressable>
        </View>

        <ScrollView contentContainerStyle={styles.editorContent} keyboardShouldPersistTaps="handled">
          {isCreating ? (
            <View style={[styles.pathBox, { backgroundColor: colors.surfaceAlt }]}>
              <Text style={[styles.pathLabel, { color: colors.muted }]}>文件名</Text>
              <TextInput
                accessibilityLabel="新建文件相对路径"
                value={newPathInput}
                onChangeText={setNewPathInput}
                autoCapitalize="none"
                autoCorrect={false}
                placeholder="例如 notes/plan.md"
                placeholderTextColor={colors.muted}
                style={[styles.pathInput, { color: colors.text }]}
              />
            </View>
          ) : null}

          <View style={[styles.segmentedTrack, { backgroundColor: colors.surfaceAlt }]}>
            <Pressable
              accessibilityRole="button"
              onPress={() => setViewMode('preview')}
              style={[
                styles.segmentedItem,
                viewMode === 'preview' && { backgroundColor: colors.surface },
              ]}
            >
              <Text
                style={[
                  styles.segmentedText,
                  { color: viewMode === 'preview' ? colors.text : colors.muted },
                ]}
              >
                阅读视图
              </Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              onPress={() => setViewMode('edit')}
              style={[
                styles.segmentedItem,
                viewMode === 'edit' && { backgroundColor: colors.surface },
              ]}
            >
              <Text
                style={[
                  styles.segmentedText,
                  { color: viewMode === 'edit' ? colors.text : colors.muted },
                ]}
              >
                编辑内容
              </Text>
            </Pressable>
          </View>

          {notice ? (
            <View style={[styles.banner, { backgroundColor: colors.accentSoft }]}>
              <Text style={[styles.bannerText, { color: colors.accent }]}>{notice}</Text>
            </View>
          ) : null}
          {error ? (
            <View
              accessibilityRole="alert"
              style={[styles.banner, { backgroundColor: colors.dangerSoft ?? colors.surfaceAlt }]}
            >
              <Text style={[styles.bannerText, { color: colors.danger }]}>{error}</Text>
            </View>
          ) : null}

          {viewMode === 'preview' ? (
            <View style={[styles.previewCard, { backgroundColor: colors.surfaceAlt }]}>
              <MarkdownView text={content || '（空文件）'} colors={colors} />
            </View>
          ) : (
            <TextInput
              accessibilityLabel="工作区文件正文编辑器"
              value={content}
              onChangeText={setContent}
              multiline
              textAlignVertical="top"
              placeholder="输入文本或 Markdown 内容…"
              placeholderTextColor={colors.muted}
              style={[styles.editorArea, { backgroundColor: colors.surfaceAlt, color: colors.text }]}
            />
          )}

          <View style={styles.editorMetaRow}>
            <Text style={[styles.metaHint, { color: colors.muted }]}>
              大小 {formatSize(currentBytes)}
            </Text>
            {editingPath ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="在对话中引用该文件"
                onPress={() => onAskInChat(`帮我读取并整理 ${editingPath} 的核心内容`)}
                style={[styles.askBtn, { backgroundColor: colors.accentSoft }]}
              >
                <Text style={[styles.askBtnText, { color: colors.accent }]}>发给 AI 整理</Text>
                <ChevronIcon size={10} color={colors.accent} direction="right" />
              </Pressable>
            ) : null}
          </View>
        </ScrollView>
      </View>
    );
  }

  return (
    <ScrollView
      style={[styles.container, { backgroundColor: groupedBg }]}
      contentContainerStyle={styles.listContent}
    >
      <View style={styles.topActionRow}>
        <Text style={[styles.listSummary, { color: colors.muted }]}>
          本机存储 · 共 {files.length} 个文件
        </Text>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="新建工作区文件"
          onPress={startCreate}
          style={[styles.newFileBtn, { backgroundColor: colors.accentSoft }]}
        >
          <PlusIcon size={13} color={colors.accent} />
          <Text style={[styles.newFileText, { color: colors.accent }]}>新建笔记</Text>
        </Pressable>
      </View>

      {notice ? (
        <View style={[styles.banner, { backgroundColor: colors.accentSoft }]}>
          <Text style={[styles.bannerText, { color: colors.accent }]}>{notice}</Text>
        </View>
      ) : null}
      {error ? (
        <View
          accessibilityRole="alert"
          style={[styles.banner, { backgroundColor: colors.dangerSoft ?? colors.surfaceAlt }]}
        >
          <Text style={[styles.bannerText, { color: colors.danger }]}>{error}</Text>
        </View>
      ) : null}

      {files.length === 0 ? (
        <View style={[styles.emptyCard, { backgroundColor: colors.surface }]}>
          <FolderIcon size={28} color={colors.muted} />
          <Text style={[styles.emptyTitle, { color: colors.text }]}>还没有保存的文件</Text>
          <Text style={[styles.emptyDesc, { color: colors.muted }]}>
            点击右上角「新建笔记」，或在对话里让 AI 帮你整理文档并保存。
          </Text>
          {developerMode ? (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="初始化演示文件"
              onPress={initDemoCsv}
              style={[styles.emptyCta, { backgroundColor: colors.accentSoft }]}
            >
              <Text style={[styles.emptyCtaText, { color: colors.accent }]}>初始化演示文件</Text>
            </Pressable>
          ) : null}
        </View>
      ) : (
        <View style={[styles.insetCard, { backgroundColor: colors.surface }]}>
          {files.map((item, idx) => (
            <View
              key={item.path}
              style={[
                idx === files.length - 1 ? styles.fileRowLast : styles.fileRow,
                { borderBottomColor: colors.border },
              ]}
            >
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={`打开文件 ${item.path}`}
                onPress={() => openFile(item.path)}
                style={styles.fileMain}
              >
                <View style={[styles.fileIconCircle, { backgroundColor: colors.accentSoft }]}>
                  <FolderIcon size={15} color={colors.accent} />
                </View>
                <View style={styles.fileMeta}>
                  <Text numberOfLines={1} style={[styles.fileName, { color: colors.text }]}>
                    {item.path}
                  </Text>
                  <Text style={[styles.fileSize, { color: colors.muted }]}>
                    {formatSize(item.bytes)}
                  </Text>
                </View>
              </Pressable>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={`删除文件 ${item.path}`}
                onPress={() => confirmDelete(item.path)}
                style={styles.deleteBtn}
              >
                <Text style={[styles.deleteText, { color: colors.muted }]}>删除</Text>
              </Pressable>
            </View>
          ))}
        </View>
      )}
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1 },
  listContent: { paddingHorizontal: 18, paddingTop: 8, paddingBottom: 32, gap: 12 },
  topActionRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 4,
  },
  listSummary: { fontSize: 13 },
  newFileBtn: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    paddingHorizontal: 13,
    paddingVertical: 7,
    gap: 5,
  },
  newFileText: { fontSize: 13, fontWeight: '600' },
  banner: {
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
  },
  bannerText: { fontSize: 13.5, fontWeight: '500' },
  emptyCard: {
    borderRadius: 22,
    padding: 28,
    alignItems: 'center',
    gap: 10,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 12,
    shadowOffset: { width: 0, height: 4 },
    elevation: 2,
  },
  emptyTitle: { fontSize: 16, fontWeight: '700' },
  emptyDesc: { fontSize: 13.5, lineHeight: 20, textAlign: 'center' },
  emptyCta: {
    borderRadius: 18,
    paddingHorizontal: 16,
    paddingVertical: 9,
    marginTop: 4,
  },
  emptyCtaText: { fontSize: 13.5, fontWeight: '600' },
  insetCard: {
    borderRadius: 22,
    paddingHorizontal: 14,
    shadowColor: '#0F172A',
    shadowOpacity: 0.04,
    shadowRadius: 12,
    shadowOffset: { width: 0, height: 4 },
    elevation: 2,
  },
  fileRow: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingVertical: 12,
    borderBottomWidth: StyleSheet.hairlineWidth,
    gap: 10,
  },
  fileRowLast: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingVertical: 12,
    gap: 10,
  },
  fileMain: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: 12 },
  fileIconCircle: {
    width: 36,
    height: 36,
    borderRadius: 14,
    alignItems: 'center',
    justifyContent: 'center',
  },
  fileMeta: { flex: 1, gap: 2 },
  fileName: { fontSize: 14.5, fontWeight: '600' },
  fileSize: { fontSize: 12 },
  deleteBtn: { paddingHorizontal: 8, paddingVertical: 6 },
  deleteText: { fontSize: 12.5 },
  editorHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 16,
    paddingTop: 8,
    paddingBottom: 10,
    gap: 10,
  },
  softPillBtn: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 16,
    paddingHorizontal: 12,
    paddingVertical: 7,
    gap: 4,
  },
  softPillText: { fontSize: 13.5, fontWeight: '600' },
  editorTitle: { flex: 1, fontSize: 15, fontWeight: '600', textAlign: 'center' },
  editorContent: { paddingHorizontal: 18, paddingBottom: 32, gap: 12 },
  pathBox: {
    borderRadius: 14,
    paddingHorizontal: 14,
    paddingVertical: 10,
    gap: 4,
  },
  pathLabel: { fontSize: 12, fontWeight: '500' },
  pathInput: { fontSize: 14.5, padding: 0 },
  segmentedTrack: {
    flexDirection: 'row',
    borderRadius: 16,
    padding: 3,
    gap: 4,
  },
  segmentedItem: {
    flex: 1,
    borderRadius: 13,
    paddingVertical: 8,
    alignItems: 'center',
  },
  segmentedText: { fontSize: 13.5, fontWeight: '600' },
  previewCard: {
    borderRadius: 18,
    padding: 16,
    minHeight: 260,
  },
  editorArea: {
    borderRadius: 18,
    padding: 14,
    minHeight: 300,
    fontSize: 14,
    lineHeight: 21,
    fontFamily: 'monospace',
  },
  editorMetaRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 4,
  },
  metaHint: { fontSize: 12.5 },
  askBtn: {
    flexDirection: 'row',
    alignItems: 'center',
    borderRadius: 14,
    paddingHorizontal: 12,
    paddingVertical: 7,
    gap: 4,
  },
  askBtnText: { fontSize: 13, fontWeight: '600' },
});
