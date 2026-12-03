import { Fragment, memo, useEffect, useMemo, useRef, useState } from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import type { ThemeColors } from './ChatScreen';
import { CheckIcon } from './PocketRunIcons';

type Block =
  | { type: 'code'; language: string; content: string }
  | { type: 'table'; headers: string[]; rows: string[][] }
  | { type: 'heading'; level: 1 | 2 | 3; text: string }
  | { type: 'quote'; text: string }
  | { type: 'task'; checked: boolean; text: string }
  | { type: 'list'; marker: string; text: string }
  | { type: 'divider' }
  | { type: 'paragraph'; text: string };

type InlineToken =
  | { kind: 'text'; text: string }
  | { kind: 'bold'; text: string }
  | { kind: 'code'; text: string };

function splitTableRow(line: string): string[] {
  const trimmed = line.trim().replace(/^\|/, '').replace(/\|$/, '');
  return trimmed.split('|').map(cell => cell.trim());
}

function isTableSeparator(line: string): boolean {
  const trimmed = line.trim();
  if (!trimmed.includes('|') || !trimmed.includes('-')) return false;
  const cells = splitTableRow(trimmed);
  return cells.length > 0 && cells.every(cell => /^:?-{2,}:?$/.test(cell));
}

function parseBlocks(source: string): Block[] {
  const lines = source.replace(/\r\n/g, '\n').split('\n');
  const blocks: Block[] = [];
  let inCode = false;
  let codeLang = '';
  let codeLines: string[] = [];
  let paraLines: string[] = [];

  function flushParagraph() {
    if (paraLines.length === 0) return;
    blocks.push({ type: 'paragraph', text: paraLines.join('\n') });
    paraLines = [];
  }

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const trimmed = line.trim();
    if (trimmed.startsWith('```')) {
      if (inCode) {
        blocks.push({ type: 'code', language: codeLang, content: codeLines.join('\n') });
        inCode = false;
        codeLang = '';
        codeLines = [];
      } else {
        flushParagraph();
        inCode = true;
        codeLang = trimmed.slice(3).trim();
        codeLines = [];
      }
      continue;
    }
    if (inCode) {
      codeLines.push(line);
      continue;
    }
    if (trimmed === '') {
      flushParagraph();
      continue;
    }
    if (/^(-{3,}|\*{3,})$/.test(trimmed)) {
      flushParagraph();
      blocks.push({ type: 'divider' });
      continue;
    }
    if (trimmed.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
      flushParagraph();
      const headers = splitTableRow(trimmed);
      const rows: string[][] = [];
      i += 2;
      while (i < lines.length) {
        const rowLine = lines[i].trim();
        if (!rowLine || !rowLine.includes('|')) {
          i -= 1;
          break;
        }
        const cells = splitTableRow(rowLine);
        while (cells.length < headers.length) cells.push('');
        rows.push(cells.slice(0, headers.length));
        i += 1;
      }
      blocks.push({ type: 'table', headers, rows });
      continue;
    }
    const headingMatch = /^(#{1,6})\s+(.+)$/.exec(trimmed);
    if (headingMatch) {
      flushParagraph();
      const clampedLevel = Math.min(3, headingMatch[1].length) as 1 | 2 | 3;
      blocks.push({
        type: 'heading',
        level: clampedLevel,
        text: headingMatch[2],
      });
      continue;
    }
    if (trimmed.startsWith('> ')) {
      flushParagraph();
      blocks.push({ type: 'quote', text: trimmed.slice(2) });
      continue;
    }
    const taskMatch = /^[-*]\s+\[([ xX])\]\s+(.+)$/.exec(trimmed);
    if (taskMatch) {
      flushParagraph();
      blocks.push({
        type: 'task',
        checked: taskMatch[1].toLowerCase() === 'x',
        text: taskMatch[2],
      });
      continue;
    }
    const bulletMatch = /^([-*]|\d+\.)\s+(.+)$/.exec(trimmed);
    if (bulletMatch) {
      flushParagraph();
      blocks.push({
        type: 'list',
        marker: bulletMatch[1] === '-' || bulletMatch[1] === '*' ? '•' : bulletMatch[1],
        text: bulletMatch[2],
      });
      continue;
    }
    paraLines.push(line);
  }

  if (inCode) {
    blocks.push({ type: 'code', language: codeLang, content: codeLines.join('\n') });
  } else {
    flushParagraph();
  }
  return blocks;
}

function tokenizeInline(text: string): InlineToken[] {
  const tokens: InlineToken[] = [];
  const pattern = /(\*\*`[^`]+`\*\*|`[^`]+`|\*\*[^*]+\*\*)/g;
  let lastIndex = 0;
  let match: RegExpExecArray | null = pattern.exec(text);
  while (match !== null) {
    if (match.index > lastIndex) {
      tokens.push({ kind: 'text', text: text.slice(lastIndex, match.index) });
    }
    const raw = match[0];
    if (raw.startsWith('**`') && raw.endsWith('`**')) {
      tokens.push({ kind: 'code', text: raw.slice(3, -3) });
    } else if (raw.startsWith('`') && raw.endsWith('`')) {
      tokens.push({ kind: 'code', text: raw.slice(1, -1) });
    } else if (raw.startsWith('**') && raw.endsWith('**')) {
      tokens.push({ kind: 'bold', text: raw.slice(2, -2) });
    }
    lastIndex = match.index + raw.length;
    match = pattern.exec(text);
  }
  if (lastIndex < text.length) {
    tokens.push({ kind: 'text', text: text.slice(lastIndex) });
  }
  return tokens;
}

function InlineText({
  text,
  colors,
  style,
}: {
  text: string;
  colors: ThemeColors;
  style: object;
}) {
  const tokens = tokenizeInline(text);
  return (
    <Text selectable style={[style, { color: colors.text }]}>
      {tokens.map((token, idx) => {
        if (token.kind === 'bold') {
          return (
            <Text key={idx} style={styles.bold}>
              {token.text}
            </Text>
          );
        }
        if (token.kind === 'code') {
          return (
            <Text
              key={idx}
              style={[
                styles.inlineCode,
                { backgroundColor: colors.surfaceAlt, color: colors.text },
              ]}
            >
              {`\u2009${token.text}\u2009`}
            </Text>
          );
        }
        return <Fragment key={idx}>{token.text}</Fragment>;
      })}
    </Text>
  );
}

function CodeBlock({
  language,
  content,
  colors,
  onCopy,
}: {
  language: string;
  content: string;
  colors: ThemeColors;
  onCopy?: (value: string) => void;
}) {
  const [copied, setCopied] = useState(false);
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  useEffect(() => {
    return () => {
      if (timerRef.current) clearTimeout(timerRef.current);
    };
  }, []);

  function handleCopy() {
    if (!onCopy) return;
    onCopy(content);
    setCopied(true);
    if (timerRef.current) clearTimeout(timerRef.current);
    timerRef.current = setTimeout(() => setCopied(false), 1500);
  }

  return (
    <View style={[styles.codeCard, { backgroundColor: colors.surfaceAlt }]}>
      <View style={[styles.codeHeader, { borderBottomColor: colors.border }]}>
        <Text style={[styles.codeLang, { color: colors.muted }]}>
          {language || 'code'}
        </Text>
        {onCopy ? (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={`复制 ${language || 'code'} 代码`}
            onPress={handleCopy}
            style={styles.copyBtn}
          >
            <Text style={[styles.copyBtnText, { color: copied ? colors.accent : colors.muted }]}>
              {copied ? '已复制 ✓' : '复制'}
            </Text>
          </Pressable>
        ) : null}
      </View>
      <ScrollView horizontal nestedScrollEnabled showsHorizontalScrollIndicator={false}>
        <Text selectable style={[styles.codeBody, { color: colors.text }]}>
          {content}
        </Text>
      </ScrollView>
    </View>
  );
}

function MarkdownView({
  text,
  colors,
  onCopyCode,
}: {
  text: string;
  colors: ThemeColors;
  onCopyCode?: (code: string) => void;
}) {
  const blocks = useMemo(() => parseBlocks(text), [text]);
  return (
    <View style={styles.root}>
      {blocks.map((block, index) => {
        if (block.type === 'code') {
          return (
            <CodeBlock
              key={index}
              language={block.language}
              content={block.content}
              colors={colors}
              onCopy={onCopyCode}
            />
          );
        }
        if (block.type === 'table') {
          return (
            <ScrollView
              key={index}
              horizontal
              nestedScrollEnabled
              showsHorizontalScrollIndicator={false}
              style={styles.tableWrap}
            >
              <View>
                <View style={[styles.tableHeaderRow, { borderBottomColor: colors.border }]}>
                  {block.headers.map((header, cIdx) => (
                    <View key={`h-${cIdx}`} style={styles.tableCell}>
                      <Text style={[styles.tableHeaderText, { color: colors.muted }]}>
                        {header}
                      </Text>
                    </View>
                  ))}
                </View>
                {block.rows.map((row, rIdx) => (
                  <View
                    key={`r-${rIdx}`}
                    style={[
                      styles.tableRow,
                      rIdx < block.rows.length - 1 && { borderBottomColor: colors.border },
                      rIdx === block.rows.length - 1 && styles.tableLastRow,
                    ]}
                  >
                    {row.map((cell, cIdx) => (
                      <View key={`c-${rIdx}-${cIdx}`} style={styles.tableCell}>
                        <InlineText text={cell} colors={colors} style={styles.tableCellText} />
                      </View>
                    ))}
                  </View>
                ))}
              </View>
            </ScrollView>
          );
        }
        if (block.type === 'divider') {
          return (
            <View
              key={index}
              style={[styles.divider, { backgroundColor: colors.border }]}
            />
          );
        }
        if (block.type === 'heading') {
          const headingStyle =
            block.level === 1
              ? styles.h1
              : block.level === 2
                ? styles.h2
                : styles.h3;
          return <InlineText key={index} text={block.text} colors={colors} style={headingStyle} />;
        }
        if (block.type === 'quote') {
          return (
            <View
              key={index}
              style={[styles.quote, { borderLeftColor: colors.border }]}
            >
              <InlineText text={block.text} colors={colors} style={styles.quoteText} />
            </View>
          );
        }
        if (block.type === 'task') {
          return (
            <View key={index} style={styles.taskRow}>
              <View
                accessibilityRole="checkbox"
                accessibilityState={{ checked: block.checked }}
                style={[
                  styles.taskBox,
                  block.checked
                    ? { backgroundColor: colors.accent, borderColor: colors.accent }
                    : { borderColor: colors.muted },
                ]}
              >
                {block.checked ? <CheckIcon size={10} color="#FFFFFF" /> : null}
              </View>
              <View style={styles.listBody}>
                <InlineText
                  text={block.text}
                  colors={colors}
                  style={block.checked ? styles.taskTextDone : styles.paragraph}
                />
              </View>
            </View>
          );
        }
        if (block.type === 'list') {
          return (
            <View key={index} style={styles.listRow}>
              <Text style={[styles.listMarker, { color: colors.muted }]}>{block.marker}</Text>
              <View style={styles.listBody}>
                <InlineText text={block.text} colors={colors} style={styles.paragraph} />
              </View>
            </View>
          );
        }
        return <InlineText key={index} text={block.text} colors={colors} style={styles.paragraph} />;
      })}
    </View>
  );
}

const MemoMarkdownView = memo(MarkdownView);

/**
 * Silky 60fps character-paced streaming wrapper (ChatGPT / Gemini mobile style):
 * Smooths bursty SSE chunks via requestAnimationFrame inside an isolated subtree so
 * ChatScreen and historical messages never re-render during typewriter animation.
 */
function StreamingMarkdownInner({
  text,
  colors,
  onCopyCode,
}: {
  text: string;
  colors: ThemeColors;
  onCopyCode?: (code: string) => void;
}) {
  const [shownLen, setShownLen] = useState(text.length);
  const shownRef = useRef(text.length);
  const targetRef = useRef(text);
  const rafRef = useRef<number | null>(null);

  targetRef.current = text;

  useEffect(() => {
    // New round / shorter reset: snap immediately.
    if (text.length < shownRef.current) {
      shownRef.current = text.length;
      setShownLen(text.length);
      return;
    }
    if (text.length === shownRef.current) return;
    if (typeof requestAnimationFrame !== 'function') {
      shownRef.current = text.length;
      setShownLen(text.length);
      return;
    }
    if (rafRef.current !== null) return;

    const tick = () => {
      rafRef.current = null;
      const target = targetRef.current;
      const cur = shownRef.current;
      if (cur >= target.length) return;
      const remaining = target.length - cur;
      const step = Math.max(1, Math.min(remaining, Math.ceil(remaining / 6)));
      let next = Math.min(target.length, cur + step);
      // Never split a UTF-16 surrogate pair (e.g., emojis) mid-codepoint.
      if (next < target.length) {
        const prevUnit = target.charCodeAt(next - 1);
        if (prevUnit >= 0xd800 && prevUnit <= 0xdbff) {
          next += 1;
        }
      }
      shownRef.current = next;
      setShownLen(next);
      if (next < target.length) {
        rafRef.current = requestAnimationFrame(tick);
      }
    };

    rafRef.current = requestAnimationFrame(tick);
  }, [text]);

  useEffect(() => {
    return () => {
      if (rafRef.current !== null && typeof cancelAnimationFrame === 'function') {
        cancelAnimationFrame(rafRef.current);
        rafRef.current = null;
      }
    };
  }, []);

  const visibleText = shownLen >= text.length ? text : text.slice(0, shownLen);
  return <MemoMarkdownView text={visibleText} colors={colors} onCopyCode={onCopyCode} />;
}

export const StreamingMarkdown = memo(StreamingMarkdownInner);

export default MemoMarkdownView;

const styles = StyleSheet.create({
  root: { gap: 12 },
  paragraph: { fontSize: 15.5, lineHeight: 26 },
  h1: { fontSize: 20, lineHeight: 28, fontWeight: '700', marginTop: 6 },
  h2: { fontSize: 17.5, lineHeight: 26, fontWeight: '700', marginTop: 6 },
  h3: { fontSize: 16, lineHeight: 24, fontWeight: '600', marginTop: 4 },
  bold: { fontWeight: '600' },
  inlineCode: {
    fontFamily: 'monospace',
    fontSize: 13.5,
  },
  divider: { height: StyleSheet.hairlineWidth, marginVertical: 4 },
  quote: {
    borderLeftWidth: 2,
    paddingLeft: 12,
    paddingVertical: 2,
  },
  quoteText: { fontSize: 14.5, lineHeight: 23 },
  listRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 8, paddingLeft: 2 },
  listMarker: { fontSize: 15, lineHeight: 26, fontWeight: '500', minWidth: 18 },
  listBody: { flex: 1 },
  taskRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 10, paddingLeft: 2 },
  taskBox: {
    width: 17,
    height: 17,
    marginTop: 4.5,
    borderRadius: 5,
    borderWidth: 1.5,
    alignItems: 'center',
    justifyContent: 'center',
  },
  taskTextDone: { fontSize: 15.5, lineHeight: 26, opacity: 0.62, textDecorationLine: 'line-through' },
  codeCard: {
    borderRadius: 14,
    overflow: 'hidden',
    marginVertical: 2,
  },
  codeHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    borderBottomWidth: StyleSheet.hairlineWidth,
    paddingHorizontal: 14,
    paddingVertical: 8,
  },
  codeLang: { fontSize: 12, fontWeight: '500', textTransform: 'lowercase' },
  copyBtn: { paddingHorizontal: 6, paddingVertical: 2 },
  copyBtnText: { fontSize: 12, fontWeight: '500' },
  codeBody: {
    fontFamily: 'monospace',
    fontSize: 13,
    lineHeight: 20,
    padding: 14,
  },
  tableWrap: { marginVertical: 4 },
  tableHeaderRow: {
    flexDirection: 'row',
    borderBottomWidth: 1,
    paddingBottom: 8,
  },
  tableRow: {
    flexDirection: 'row',
    borderBottomWidth: StyleSheet.hairlineWidth,
    paddingVertical: 9,
  },
  tableLastRow: { borderBottomWidth: 0 },
  tableCell: {
    minWidth: 96,
    maxWidth: 210,
    paddingRight: 16,
  },
  tableHeaderText: { fontSize: 13, lineHeight: 19, fontWeight: '500' },
  tableCellText: { fontSize: 14.5, lineHeight: 22 },
});
