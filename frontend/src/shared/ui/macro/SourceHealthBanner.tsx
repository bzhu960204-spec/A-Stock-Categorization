import { FAILURE_BANNER_THRESHOLD, summarizeError } from './macroUtils';
import styles from './Macro.module.css';

export interface SourceHealthInfo {
  source: string;
  consecutiveFailures: number;
  lastError: string | null;
  lastSuccessAt: string | null;
}

interface Props {
  sources: SourceHealthInfo[];
  sourceName: (source: string) => string;
  /** Starts an incremental sync of that one source. */
  onRetry: (source: string) => void;
  running: boolean;
}

export function SourceHealthBanner({ sources, sourceName, onRetry, running }: Props) {
  const failing = sources.filter(s => s.consecutiveFailures >= FAILURE_BANNER_THRESHOLD);
  if (failing.length === 0) return null;
  return (
    <div className={styles.healthBanner} role="alert">
      {failing.map(s => (
        <div key={s.source} className={styles.healthRow}>
          <span className={styles.healthText}>
            ⚠ <strong>{sourceName(s.source)}</strong> 已连续 {s.consecutiveFailures} 次同步失败
            {s.lastSuccessAt ? `（上次成功 ${s.lastSuccessAt.replace('T', ' ').slice(0, 16)}）` : '（从未成功）'}：
            <span className={styles.healthReason}>{summarizeError(s.lastError)}</span>
          </span>
          <button type="button" className="cancel-btn" disabled={running} onClick={() => onRetry(s.source)}
                  title={running ? '同步进行中' : `只重新同步 ${sourceName(s.source)}`}>
            重试该源
          </button>
        </div>
      ))}
    </div>
  );
}
