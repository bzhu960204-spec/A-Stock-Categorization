import { useState } from 'react';
import { DocEditor } from '../../DocEditor';
import { getErrorMessage } from '../../api';
import { useEscapeKey } from '../../useEscapeKey';
import { useToast } from '../../shared/ui/feedback/useFeedback';
import { useEarningsNote, useSaveEarningsNote } from './earningsQueries';
import { openHtmlPreview } from './htmlPreview';
import styles from './Earnings.module.css';

interface NoteModalProps {
  ticker: string;
  date: string;
  onClose: () => void;
}

/** Rich-text note for one company's earnings date. */
export function NoteModal({ ticker, date, onClose }: Readonly<NoteModalProps>) {
  const { content, loading } = useEarningsNote(ticker, date);
  const [full, setFull] = useState(false);
  useEscapeKey(() => {
    if (!full) onClose();
  });

  const title = `${ticker} · ${date} 财报笔记`;

  return (
    <div
      className={`${styles.modalOverlay}${full ? ` ${styles.modalOverlayFull}` : ''}`}
      onClick={() => {
        if (!full) onClose();
      }}
    >
      <div className={`${styles.modal}${full ? ` ${styles.modalFull}` : ''}`} onClick={e => e.stopPropagation()}>
        {loading || content === undefined ? (
          <>
            <NoteHeader title={title} full={full} onToggleFull={() => setFull(f => !f)} onClose={onClose} />
            <div className={styles.modalBody}>
              <div className={styles.noteLoading}>加载中…</div>
            </div>
          </>
        ) : (
          <NoteEditor
            ticker={ticker}
            date={date}
            title={title}
            initial={content}
            full={full}
            onToggleFull={() => setFull(f => !f)}
            onClose={onClose}
          />
        )}
      </div>
    </div>
  );
}

interface NoteHeaderProps {
  title: string;
  full: boolean;
  onToggleFull: () => void;
  onClose: () => void;
  onPreview?: () => void;
}

function NoteHeader({ title, full, onToggleFull, onClose, onPreview }: Readonly<NoteHeaderProps>) {
  return (
    <div className={styles.modalHeader}>
      <span>{title}</span>
      <div className={styles.modalHeaderActions}>
        {onPreview && (
          <button className="cal-btn cal-btn-ghost cal-btn-sm" onClick={onPreview} title="在新标签页以 HTML 预览">
            🔗 新页面预览
          </button>
        )}
        <button
          className="cal-btn cal-btn-ghost cal-btn-sm"
          onClick={onToggleFull}
          title={full ? '退出全屏' : '全屏编辑'}
        >
          {full ? '⤡ 退出全屏' : '⤢ 全屏'}
        </button>
        <button className="cal-modal-close" onClick={onClose}>
          ✕
        </button>
      </div>
    </div>
  );
}

interface NoteEditorProps extends Omit<NoteHeaderProps, 'onPreview'> {
  ticker: string;
  date: string;
  /** Loaded note; the editor owns the draft from here on. */
  initial: string;
}

function NoteEditor({ ticker, date, title, initial, full, onToggleFull, onClose }: Readonly<NoteEditorProps>) {
  const toast = useToast();
  const save = useSaveEarningsNote();
  const [content, setContent] = useState(initial);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  const handleSave = async () => {
    setSaving(true);
    setError('');
    try {
      await save(ticker, date, content);
      onClose();
    } catch (err) {
      setError(getErrorMessage(err, '保存失败'));
    } finally {
      setSaving(false);
    }
  };

  const preview = () => {
    if (!openHtmlPreview(title, content)) toast.error('浏览器拦截了新窗口，请允许本站的弹出窗口后重试');
  };

  return (
    <>
      <NoteHeader title={title} full={full} onToggleFull={onToggleFull} onClose={onClose} onPreview={preview} />
      <div className={styles.modalBody}>
        <div className={styles.noteEditorWrap}>
          <DocEditor value={content} onChange={setContent} />
        </div>
      </div>
      {error && <div className={styles.modalErr}>{error}</div>}
      <div className={styles.modalActions}>
        <button className="cal-btn cal-btn-ghost" onClick={onClose}>
          取消
        </button>
        <button className="cal-btn cal-btn-primary" onClick={handleSave} disabled={saving}>
          {saving ? '保存中…' : '保存'}
        </button>
      </div>
    </>
  );
}
