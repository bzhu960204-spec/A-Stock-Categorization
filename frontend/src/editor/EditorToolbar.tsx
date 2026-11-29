import type { ReactNode } from 'react';
import type { Editor } from '@tiptap/react';
import { PASTE_MODES, type PasteMode } from './pasteMode';
import type { PasteHint } from './usePasteOffers';
import styles from './Editor.module.css';

function ToolButton({
  label,
  title,
  active = false,
  onRun,
}: Readonly<{
  label: string;
  title: string;
  active?: boolean;
  onRun: () => void;
}>) {
  return (
    <button
      type="button"
      className={`${styles.tbBtn}${active ? ' active' : ''}`}
      // mousedown (not click) so the editor keeps its selection.
      onMouseDown={e => {
        e.preventDefault();
        onRun();
      }}
      title={title}
    >
      {label}
    </button>
  );
}

/** Formatting buttons; table row / column buttons appear while the cursor is in a table. `right` is the right-aligned slot. */
export function EditorToolbar({ editor, right }: Readonly<{ editor: Editor; right: ReactNode }>) {
  const chain = () => editor.chain().focus();
  return (
    <div className={styles.tiptapToolbar}>
      <ToolButton
        label="B"
        title="加粗 Ctrl+B"
        active={editor.isActive('bold')}
        onRun={() => chain().toggleBold().run()}
      />
      <ToolButton
        label="I"
        title="斜体 Ctrl+I"
        active={editor.isActive('italic')}
        onRun={() => chain().toggleItalic().run()}
      />
      <ToolButton
        label="S"
        title="删除线"
        active={editor.isActive('strike')}
        onRun={() => chain().toggleStrike().run()}
      />
      <span className={styles.tbSep} />
      <ToolButton
        label="H1"
        title="大标题"
        active={editor.isActive('heading', { level: 1 })}
        onRun={() => chain().toggleHeading({ level: 1 }).run()}
      />
      <ToolButton
        label="H2"
        title="小标题"
        active={editor.isActive('heading', { level: 2 })}
        onRun={() => chain().toggleHeading({ level: 2 }).run()}
      />
      <ToolButton
        label="H3"
        title="三级标题"
        active={editor.isActive('heading', { level: 3 })}
        onRun={() => chain().toggleHeading({ level: 3 }).run()}
      />
      <span className={styles.tbSep} />
      <ToolButton
        label="•"
        title="无序列表"
        active={editor.isActive('bulletList')}
        onRun={() => chain().toggleBulletList().run()}
      />
      <ToolButton
        label="1."
        title="有序列表"
        active={editor.isActive('orderedList')}
        onRun={() => chain().toggleOrderedList().run()}
      />
      <ToolButton
        label="❝"
        title="引用"
        active={editor.isActive('blockquote')}
        onRun={() => chain().toggleBlockquote().run()}
      />
      <ToolButton
        label="`"
        title="行内代码"
        active={editor.isActive('code')}
        onRun={() => chain().toggleCode().run()}
      />
      <ToolButton label="—" title="分割线" onRun={() => chain().setHorizontalRule().run()} />
      <span className={styles.tbSep} />
      <ToolButton
        label="∑"
        title="插入行内数学公式 (输入后双击可编辑；或直接在文中输入 $$公式$$ 回车触发)"
        onRun={() => chain().insertInlineMath({ latex: '' }).run()}
      />
      <ToolButton
        label="⊞"
        title="插入表格"
        onRun={() => chain().insertTable({ rows: 3, cols: 3, withHeaderRow: true }).run()}
      />
      {editor.isActive('table') && (
        <>
          <span className={styles.tbSep} />
          <ToolButton label="行+" title="在下方插入行" onRun={() => chain().addRowAfter().run()} />
          <ToolButton label="行−" title="删除当前行" onRun={() => chain().deleteRow().run()} />
          <ToolButton label="列+" title="在右侧插入列" onRun={() => chain().addColumnAfter().run()} />
          <ToolButton label="列−" title="删除当前列" onRun={() => chain().deleteColumn().run()} />
          <ToolButton label="🗑表格" title="删除整个表格" onRun={() => chain().deleteTable().run()} />
        </>
      )}
      <div className={styles.tbRight}>{right}</div>
    </div>
  );
}

export function PasteModeSwitch({
  mode,
  onChange,
}: Readonly<{ mode: PasteMode; onChange: (mode: PasteMode) => void }>) {
  return (
    <>
      <span className={styles.pasteLabel}>粘贴为</span>
      <div className={styles.pasteModes} role="group" aria-label="粘贴方式">
        {PASTE_MODES.map(m => (
          <button
            key={m.value}
            type="button"
            className={`${styles.pasteMode}${mode === m.value ? ' active' : ''}`}
            aria-pressed={mode === m.value}
            title={m.title}
            onMouseDown={e => e.preventDefault()}
            onClick={() => onChange(m.value)}
          >
            {m.label}
          </button>
        ))}
      </div>
    </>
  );
}

/** "多出空行？/格式丢了？" bar offering to re-parse the just-pasted block the other way. */
export function PasteHintBar({
  hint,
  onReparse,
  onDismiss,
}: Readonly<{
  hint: PasteHint;
  onReparse: () => void;
  onDismiss: () => void;
}>) {
  const toMarkdown = hint.toMode === 'markdown';
  return (
    <div className={styles.pasteHint} role="status">
      <span className={styles.pasteHintText}>{toMarkdown ? '多出空行？' : '格式丢了？'}</span>
      <button type="button" className={styles.pasteHintBtn} onClick={onReparse}>
        重新解析为{toMarkdown ? ' Markdown' : '富文本'}
      </button>
      <button type="button" className={styles.pasteHintClose} title="关闭" onClick={onDismiss}>
        ×
      </button>
    </div>
  );
}
