import { useCallback, useEffect, useRef, useState } from 'react';
import { useEscapeKey } from '../../../useEscapeKey';
import styles from './Macro.module.css';

interface Props {
  label: string;
  title?: string;
  disabled?: boolean;
  onClick: () => void;
  /** Secondary actions in the ▾ menu. */
  items: { label: string; title?: string; onClick: () => void }[];
}

/** Primary action plus a ▾ menu of related ones (e.g. "复制给 AI" / "下载 .md"). */
export function SplitButton({ label, title, disabled, onClick, items }: Props) {
  const [open, setOpen] = useState(false);
  const ref = useRef<HTMLDivElement>(null);
  const close = useCallback(() => setOpen(false), []);
  useEscapeKey(close, open);

  useEffect(() => {
    if (!open) return;
    const onDown = (e: MouseEvent) => {
      if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', onDown);
    return () => document.removeEventListener('mousedown', onDown);
  }, [open]);

  return (
    <div className={styles.split} ref={ref}>
      <button type="button" className={`cancel-btn ${styles.splitMain}`} onClick={onClick} disabled={disabled} title={title}>
        {label}
      </button>
      <button type="button" className={`cancel-btn ${styles.splitToggle}`} disabled={disabled} aria-haspopup="menu"
              aria-expanded={open} aria-label="更多导出方式" onClick={() => setOpen(v => !v)}>▾</button>
      {open && (
        <div className={styles.splitMenu} role="menu">
          {items.map(item => (
            <button key={item.label} type="button" role="menuitem" className={styles.splitItem} title={item.title}
                    onClick={() => { setOpen(false); item.onClick(); }}>
              {item.label}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
