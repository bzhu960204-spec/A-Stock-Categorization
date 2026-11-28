import { useRef, type ReactNode } from 'react';
import { useInViewOnce } from '../../hooks/useInViewOnce';
import { SkeletonBlock } from './States';
import { panelDomId } from './usePanelLayout';
import styles from './Macro.module.css';

/** Mounts its children (and so their data queries) only once scrolled near the viewport (C8). */
export function LazyMount({ height = 300, children }: { height?: number; children: ReactNode }) {
  const ref = useRef<HTMLDivElement>(null);
  const seen = useInViewOnce(ref);
  return <div ref={ref} className={styles.panelBody}>{seen ? children : <SkeletonBlock height={height} />}</div>;
}

interface PanelProps {
  id: string;
  title: string;
  note?: string;
  collapsed: boolean;
  onToggle: (id: string) => void;
  /** Defer mounting the body until it is near the viewport (default true). */
  lazy?: boolean;
  /** Placeholder height while the body is not mounted yet. */
  height?: number;
  /** Shown at the right end of the title line while expanded (e.g. "导出 CSV"). */
  action?: ReactNode;
  children: ReactNode;
}

export function CollapsiblePanel({ id, title, note, collapsed, onToggle, lazy = true, height, action, children }: PanelProps) {
  const showAction = action != null && !collapsed;
  return (
    <section id={panelDomId(id)} className={styles.panel} data-collapsed={collapsed}>
      <h3 className={styles.panelTitle} data-has-action={showAction || undefined}>
        <button type="button" className={styles.panelHead} aria-expanded={!collapsed} onClick={() => onToggle(id)}
                title={collapsed ? '展开' : '折叠'}>
          <span className={styles.panelChevron} aria-hidden="true">{collapsed ? '▸' : '▾'}</span>
          {title}
        </button>
        {showAction && <span className={styles.panelAction}>{action}</span>}
      </h3>
      {!collapsed && (
        <>
          {note && <p className={styles.panelNote}>{note}</p>}
          {lazy ? <LazyMount height={height}>{children}</LazyMount> : <div className={styles.panelBody}>{children}</div>}
        </>
      )}
    </section>
  );
}

interface TocProps {
  items: { id: string; title: string }[];
  activeId: string | null;
  isCollapsed: (id: string) => boolean;
  onSelect: (id: string) => void;
  onExpandAll: () => void;
  onCollapseAll: () => void;
}

/** Sticky list of the page's panels: jump to one, or fold / unfold them all. */
export function PanelToc({ items, activeId, isCollapsed, onSelect, onExpandAll, onCollapseAll }: TocProps) {
  return (
    <nav className={styles.toc} aria-label="面板目录">
      <span className={styles.tocLabel}>目录</span>
      {items.map(item => (
        <button key={item.id} type="button" className={styles.tocItem} data-active={activeId === item.id}
                data-collapsed={isCollapsed(item.id)} onClick={() => onSelect(item.id)}>
          {item.title}
        </button>
      ))}
      <button type="button" className={styles.tocAction} onClick={onExpandAll}>全部展开</button>
      <button type="button" className={styles.tocAction} onClick={onCollapseAll}>全部折叠</button>
    </nav>
  );
}
