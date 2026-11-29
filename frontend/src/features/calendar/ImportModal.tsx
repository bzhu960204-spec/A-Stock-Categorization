import { useState, type FormEvent } from 'react';
import { useConfirmDiscard } from '../../shared/ui/feedback/useFeedback';
import styles from './Calendar.module.css';

const IMPORT_PLACEHOLDER = `[
  {
    "title": "美联储议息会议",
    "date": "2026-06-18",
    "category": "央行",
    "importance": "HIGH",
    "description": "关注是否降息及点阵图变化"
  },
  {
    "title": "中国5月CPI数据公布",
    "date": "2026-06-10",
    "category": "经济数据",
    "importance": "MEDIUM"
  }
]`;

export type ImportMode = 'append' | 'replace';

interface ImportModalProps {
  onImport: (text: string, mode: ImportMode) => void;
  onCancel: () => void;
  importing: boolean;
  error: string;
}

/** Paste-JSON import of market events, appending or replacing the events on the imported dates. */
export function ImportModal({ onImport, onCancel, importing, error }: Readonly<ImportModalProps>) {
  const confirmDiscard = useConfirmDiscard(onCancel);
  const [text, setText] = useState('');
  const [mode, setMode] = useState<ImportMode>('append');

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (text.trim()) onImport(text, mode);
  };

  return (
    <div className={styles.modalOverlay} onClick={confirmDiscard}>
      <div className={`${styles.modal} ${styles.modalWide}`} onClick={e => e.stopPropagation()}>
        <div className={styles.modalHeader}>
          <span>导入 JSON 事件</span>
          <button className="cal-modal-close" onClick={onCancel}>
            ✕
          </button>
        </div>
        <form className={styles.modalForm} onSubmit={handleSubmit}>
          <label>
            <span>将 JSON 粘贴到下方</span>
            <textarea
              className={styles.importTextarea}
              value={text}
              onChange={e => setText(e.target.value)}
              placeholder={IMPORT_PLACEHOLDER}
              rows={8}
              spellCheck={false}
              autoFocus
            />
          </label>
          {error && <div className="cal-import-modal-err">{error}</div>}
          <div className={styles.importModeRow}>
            <span className={styles.importModeLabel}>导入方式</span>
            <label className={`${styles.importModeOpt}${mode === 'append' ? ' active' : ''}`}>
              <input
                type="radio"
                name="importMode"
                value="append"
                checked={mode === 'append'}
                onChange={() => setMode('append')}
              />
              <strong>新增</strong>
              <span>追加到已有事件之上，不删除任何现有数据</span>
            </label>
            <label className={`${styles.importModeOpt}${mode === 'replace' ? ' active' : ''}`}>
              <input
                type="radio"
                name="importMode"
                value="replace"
                checked={mode === 'replace'}
                onChange={() => setMode('replace')}
              />
              <strong>更新</strong>
              <span>先删除 JSON 中涉及日期的现有事件，再导入新数据</span>
            </label>
          </div>
          <div className={styles.importHint}>
            根节点为数组，每条必填 <code>title</code>、<code>date</code>（YYYY-MM-DD）。 category：政策 / 财报 /
            经济数据 / 央行 / 其他 &nbsp;| importance： HIGH / MEDIUM / LOW
          </div>
          <div className={styles.modalActions}>
            <button type="button" className="cal-btn cal-btn-ghost" onClick={onCancel}>
              取消
            </button>
            <button type="submit" className="cal-btn cal-btn-primary" disabled={importing || !text.trim()}>
              {importing ? '导入中…' : '确认导入'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
