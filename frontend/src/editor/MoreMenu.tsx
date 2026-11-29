import { useEffect, useRef, useState } from 'react';
import type { MenuAction } from './moreMenuActions';
import styles from './Editor.module.css';

/**
 * The editor's ⋯ menu. `getActions` is called each time the menu opens, so
 * labels / enabled states reflect the document at that moment. Clicks keep
 * the editor's focus and selection (mousedown is prevented).
 */
export function MoreMenu({ getActions }: Readonly<{ getActions: () => MenuAction[] }>) {
  const [actions, setActions] = useState<MenuAction[] | null>(null);
  const ref = useRef<HTMLDivElement>(null);
  const open = actions !== null;

  useEffect(() => {
    if (!open) return;
    const onDown = (e: MouseEvent) => {
      if (!ref.current?.contains(e.target as Node)) setActions(null);
    };
    document.addEventListener('mousedown', onDown);
    return () => document.removeEventListener('mousedown', onDown);
  }, [open]);

  return (
    <div className={styles.more} ref={ref}>
      <button
        type="button"
        className={`${styles.tbBtn}${open ? ' active' : ''}`}
        title="更多操作"
        aria-haspopup="menu"
        aria-expanded={open}
        onMouseDown={e => e.preventDefault()}
        onClick={() => setActions(open ? null : getActions())}
      >
        ⋯
      </button>
      {open && (
        <div className={styles.moreMenu} role="menu">
          {actions.map(a => (
            <button
              key={a.id}
              type="button"
              role="menuitem"
              data-action={a.id}
              className={styles.moreItem}
              disabled={!a.enabled}
              title={a.title}
              onMouseDown={e => e.preventDefault()}
              onClick={() => {
                setActions(null);
                a.run();
              }}
            >
              {a.label}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}
