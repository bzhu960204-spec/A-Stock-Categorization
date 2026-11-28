import type { ReactNode } from 'react';
import { useEscapeKey } from '../../../useEscapeKey';
import styles from './Macro.module.css';

interface Props {
  open: boolean;
  title: string;
  onClose: () => void;
  children: ReactNode;
}

/** Right-hand drawer opened from the header ⚙; its content is only mounted while open. */
export function SettingsDrawer({ open, title, onClose, children }: Props) {
  useEscapeKey(onClose, open);
  if (!open) return null;
  return (
    <>
      <div className={styles.drawerOverlay} onClick={onClose} />
      <aside className={styles.drawer} role="dialog" aria-modal="true" aria-label={title}>
        <div className={styles.drawerHead}>
          <h2 className={styles.drawerTitle}>{title}</h2>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="关闭" title="关闭（Esc）">✕</button>
        </div>
        <div className={styles.drawerBody}>{children}</div>
      </aside>
    </>
  );
}
