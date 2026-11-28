import type { ReactNode } from 'react';
import { ThemePicker } from '../../../ThemePicker';
import { syncPillText, type SyncProgress } from './macroUtils';
import styles from './Macro.module.css';

interface HeaderProps {
  title: string;
  titleEn: string;
  onGoHome: () => void;
  onOpenSettings: () => void;
  running: boolean;
  progress: SyncProgress | null | undefined;
  /** Maps a raw source id (FRED, FACTSET…) to its display name. */
  sourceName: (source: string) => string;
  asOf: string | null | undefined;
  /** Re-reads the cached data from the backend; never contacts the upstream sources. */
  onReload: () => void;
  /** Starts an incremental sync of every source. */
  onSync: () => void;
  /** Extra controls on the right of the second row (window switch, AI export…). */
  children?: ReactNode;
}

/** Two-row header of the macro monitors: identity + settings on top, data actions below (C5 / C6). */
export function MacroHeader({
  title, titleEn, onGoHome, onOpenSettings, running, progress, sourceName, asOf, onReload, onSync, children,
}: HeaderProps) {
  return (
    <>
      <header className="glass-header">
        <div className={`header-left ${styles.headerLeft}`}>
          <button className="icon-btn" onClick={onGoHome} title="返回主页">⌂</button>
          <h1 className={`app-title ${styles.title}`}>{title}</h1>
          <span className={styles.titleEn}>{titleEn}</span>
        </div>
        <div className="header-right">
          <ThemePicker />
          <button className="icon-btn" onClick={onOpenSettings} title="设置：同步日志、阈值、手动序列" aria-label="设置">⚙</button>
        </div>
      </header>
      <div className={styles.subHeader}>
        <div className={styles.subGroup}>
          <span className={styles.syncPill} data-running={running} aria-live="polite">
            {syncPillText(running, progress, sourceName, asOf)}
          </span>
          <button type="button" className="icon-btn" onClick={onReload} aria-label="重新加载"
                  title="重新加载：重新读取后端已缓存的数据（不访问外部数据源）">⟳</button>
          <button type="button" className="cancel-btn" onClick={onSync} disabled={running}
                  title="立即同步：从各数据源增量拉取最新数据，进度显示在左侧">
            {running ? '同步中…' : '立即同步'}
          </button>
        </div>
        {children && <div className={styles.subGroup}>{children}</div>}
      </div>
    </>
  );
}

interface TabBarProps<T extends string> {
  tabs: { id: T; label: string }[];
  active: T;
  onSelect: (id: T) => void;
}

export function MacroTabBar<T extends string>({ tabs, active, onSelect }: TabBarProps<T>) {
  return (
    <nav className={styles.tabBar} role="tablist">
      {tabs.map(t => (
        <button key={t.id} type="button" role="tab" aria-selected={active === t.id} className={styles.tab}
                data-active={active === t.id} onClick={() => onSelect(t.id)}>
          {t.label}
        </button>
      ))}
    </nav>
  );
}
