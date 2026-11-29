import { ThemePicker } from './ThemePicker';
import type { ArchiveKind } from './app/modules';
import styles from './Home.module.css';

interface ArchiveModuleProps {
  onGoHome: () => void;
  onSelect: (kind: ArchiveKind) => void;
}

const KINDS: Array<{ id: ArchiveKind; icon: string; label: string; labelEn: string; description: string }> = [
  { id: 'stocks', icon: '📈', label: '个股', labelEn: 'STOCK INFO', description: '查看、恢复或彻底删除已归档的个股' },
  { id: 'reports', icon: '📋', label: '研报', labelEn: 'SECTOR RESEARCH', description: '查看、恢复或彻底删除已归档的行业研报' },
  { id: 'ideas', icon: '💡', label: '赚钱 Idea', labelEn: 'IDEA VAULT', description: '查看、恢复或彻底删除已归档的赚钱 Idea' },
];

export default function ArchiveModule({ onGoHome, onSelect }: ArchiveModuleProps) {
  return (
    <div className="app-container">
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome} title="返回主页">⌂</button>
          <h1 className="app-title">Archive Center</h1>
        </div>
        <div className="header-right">
          <ThemePicker />
        </div>
      </header>

      <main className={styles.main}>
        <div className={styles.nav}>
          <div className={styles.navGroup}>
            <div className={styles.navGroupHeader}>
              <span className={styles.navGroupLabelEn}>ARCHIVE</span>
              <span className={styles.navGroupLabel}>📦 归档中心 · 选择要查看的类型</span>
              <div className={styles.navGroupLine} />
            </div>
            <div className={styles.navRows}>
              {KINDS.map(k => (
                <button
                  key={k.id}
                  className={styles.navRow}
                  onClick={() => onSelect(k.id)}
                >
                  <span className={styles.navIcon}>{k.icon}</span>
                  <span className={styles.navLabel}>{k.label}</span>
                  <span className={styles.navLabelEn}>{k.labelEn}</span>
                  <span className={styles.navDesc}>{k.description}</span>
                  <span className={styles.navArrow}>→</span>
                </button>
              ))}
            </div>
          </div>
        </div>
      </main>
    </div>
  );
}
