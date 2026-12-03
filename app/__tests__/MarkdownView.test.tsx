import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import MarkdownView, { StreamingMarkdown } from '../MarkdownView';
import type { ThemeColors } from '../ChatScreen';

const colors: ThemeColors = {
  background: '#ffffff',
  surface: '#ffffff',
  surfaceAlt: '#f3f5f9',
  border: 'rgba(15, 23, 42, 0.06)',
  text: '#1a1c1e',
  muted: '#747b86',
  accent: '#1967d2',
  accentSoft: '#e4effd',
  danger: '#dc2626',
  warningBg: '#fffdf5',
  warningBorder: '#d97706',
};

test('renders headings, lists, quotes, fenced code blocks with copy, and borderless GFM tables', async () => {
  const sample = [
    '# 标题',
    '',
    '这是 **加粗**、`inline_code` 和 **`/etc/resolv.conf`** 示例。',
    '',
    '| 文件 | 大小 |',
    '| --- | --- |',
    '| `items.csv` | 31 B |',
    '| `summary.md` | 212 B |',
    '',
    '- 第一项',
    '1. 第二项',
    '> 引用提示',
    '',
    '```sh',
    'cat /etc/alpine-release',
    '```',
  ].join('\n');

  const onCopy = jest.fn();
  let tree!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    tree = ReactTestRenderer.create(
      <MarkdownView text={sample} colors={colors} onCopyCode={onCopy} />,
    );
  });
  const json = JSON.stringify(tree.toJSON());
  expect(json).toContain('标题');
  expect(json).toContain('加粗');
  expect(json).toContain('inline_code');
  expect(json).toContain('/etc/resolv.conf');
  expect(json).not.toContain('`/etc/resolv.conf`');
  expect(json).toContain('items.csv');
  expect(json).toContain('212 B');
  expect(json).toContain('第一项');
  expect(json).toContain('引用提示');
  expect(json).toContain('cat /etc/alpine-release');

  const copyBtn = tree.root.find(node => node.props.accessibilityLabel === '复制 sh 代码');
  await ReactTestRenderer.act(async () => {
    copyBtn.props.onPress();
  });
  expect(onCopy).toHaveBeenCalledWith('cat /etc/alpine-release');

  await ReactTestRenderer.act(async () => tree.unmount());
});

test('gracefully renders an unclosed code fence during live streaming', async () => {
  let tree!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    tree = ReactTestRenderer.create(
      <MarkdownView text={'```kotlin\nval x = 42'} colors={colors} />,
    );
  });
  const json = JSON.stringify(tree.toJSON());
  expect(json).toContain('kotlin');
  expect(json).toContain('val x = 42');
  await ReactTestRenderer.act(async () => tree.unmount());
});

test('renders deeper heading levels (h4-h6) without raw hash prefixes', async () => {
  let tree!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    tree = ReactTestRenderer.create(
      <MarkdownView text={'#### 四级小节\n###### 六级小节'} colors={colors} />,
    );
  });
  const json = JSON.stringify(tree.toJSON());
  expect(json).toContain('四级小节');
  expect(json).toContain('六级小节');
  expect(json).not.toContain('####');
  expect(json).not.toContain('######');
  await ReactTestRenderer.act(async () => tree.unmount());
});

test('renders GFM task checkboxes (- [ ] and - [x]) cleanly without raw bracket prefixes', async () => {
  const sample = ['- [ ] 09:00 晨间梳理与邮件', '- [x] 14:30 完成方案评审'].join('\n');
  let tree!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    tree = ReactTestRenderer.create(<MarkdownView text={sample} colors={colors} />);
  });
  const json = JSON.stringify(tree.toJSON());
  expect(json).toContain('09:00 晨间梳理与邮件');
  expect(json).toContain('14:30 完成方案评审');
  expect(json).not.toContain('[ ]');
  expect(json).not.toContain('[x]');
  const boxes = tree.root.findAll(
    node => typeof node.type === 'string' && node.props.accessibilityRole === 'checkbox',
  );
  expect(boxes).toHaveLength(2);
  expect(boxes[0].props.accessibilityState).toEqual({ checked: false });
  expect(boxes[1].props.accessibilityState).toEqual({ checked: true });
  await ReactTestRenderer.act(async () => tree.unmount());
});

test('StreamingMarkdown renders smoothly and snaps cleanly on round reset', async () => {
  let tree!: ReactTestRenderer.ReactTestRenderer;
  await ReactTestRenderer.act(async () => {
    tree = ReactTestRenderer.create(
      <StreamingMarkdown text="你好，正在规划" colors={colors} />,
    );
  });
  expect(JSON.stringify(tree.toJSON())).toContain('你好，正在规划');
  await ReactTestRenderer.act(async () => {
    tree.update(<StreamingMarkdown text="新回合" colors={colors} />);
  });
  expect(JSON.stringify(tree.toJSON())).toContain('新回合');
  expect(JSON.stringify(tree.toJSON())).not.toContain('你好，正在规划');
  await ReactTestRenderer.act(async () => tree.unmount());
});
