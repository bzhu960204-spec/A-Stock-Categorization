import { useState } from 'react';
import type { FreshnessRow, FreshnessStatus } from '../../../api';
import { InlineError, SkeletonBlock } from './States';
import styles from './Macro.module.css';

const FREQUENCY_TEXT: Record<string, string> = { DAILY: '日', WEEKLY: '周', MONTHLY: '月', QUARTERLY: '季', EVENT: '不定期' };
const STATUS_TEXT: Record<FreshnessStatus, string> = { OK: '正常', STALE: '滞后', NO_DATA: '无数据', IRREGULAR: '不定期' };
const STATUS_ORDER: Record<FreshnessStatus, number> = { STALE: 0, NO_DATA: 1, OK: 2, IRREGULAR: 3 };

interface Props {
  rows: FreshnessRow[] | undefined;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  sourceName: (source: string) => string;
}

/** Every stored series with its newest date and expected cadence (C4); overdue ones first. */
export function FreshnessTable({ rows, loading, error, onRetry, sourceName }: Props) {
  const [onlyIssues, setOnlyIssues] = useState(true);
  if (error) return <InlineError message={error} onRetry={onRetry} />;
  if (loading || !rows) return <SkeletonBlock height={160} />;

  const count = (s: FreshnessStatus) => rows.filter(r => r.status === s).length;
  const issues = count('STALE') + count('NO_DATA');
  const shown = [...rows]
    .filter(r => !onlyIssues || r.status === 'STALE' || r.status === 'NO_DATA')
    .sort((a, b) => STATUS_ORDER[a.status] - STATUS_ORDER[b.status] || (b.lagDays ?? 0) - (a.lagDays ?? 0));

  return (
    <div>
      <div className={styles.freshnessBar}>
        <span>
          共 {rows.length} 条序列：正常 {count('OK')}，<span data-tone={count('STALE') > 0 ? 'warn' : undefined}>滞后 {count('STALE')}</span>，
          无数据 {count('NO_DATA')}，不定期 {count('IRREGULAR')}
        </span>
        <label className={styles.freshnessToggle}>
          <input type="checkbox" checked={onlyIssues} onChange={e => setOnlyIssues(e.target.checked)} />
          只看异常
        </label>
      </div>
      {shown.length === 0 ? (
        <p className={styles.panelNote}>{issues === 0 ? '所有序列都在正常发布节奏内。' : '没有符合条件的序列。'}</p>
      ) : (
        <div className={styles.freshnessScroll}>
          <table className={styles.freshnessTable}>
            <thead>
              <tr><th>序列</th><th>来源</th><th>频率</th><th>最新日期</th><th className={styles.num}>滞后</th><th className={styles.num}>正常上限</th><th>状态</th></tr>
            </thead>
            <tbody>
              {shown.map(r => (
                <tr key={r.code}>
                  <td>{r.name} <span className={styles.metricMuted}>{r.code}</span></td>
                  <td>{sourceName(r.source)}</td>
                  <td>{r.frequency ? FREQUENCY_TEXT[r.frequency] ?? r.frequency : '手动'}</td>
                  <td>{r.latestDate ?? '—'}</td>
                  <td className={styles.num}>{r.lagDays == null ? '—' : `${r.lagDays} 天`}</td>
                  <td className={styles.num}>{r.maxLagDays == null ? '—' : `${r.maxLagDays} 天`}</td>
                  <td><span className={styles.freshnessStatus} data-status={r.status}>{STATUS_TEXT[r.status]}</span></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
