import { useState } from 'react';
import type { SyncMode, SyncRunSummary } from '../../../api';
import { useConfirm } from '../feedback/useFeedback';
import { describeProgress, describeRunLine, elapsedText, isOrphanedRun, SYNC_STATUS_TEXT, type SyncProgress } from '../../utils/syncRun';
import styles from './Settings.module.css';

/** A fetch-log row as both modules' /sync/status return it. */
export interface SyncLogRow {
  id: number;
  runId: string | null;
  source: string;
  mode: SyncMode;
  rangeFrom: string | null;
  rangeTo: string | null;
  startedAt: string;
  finishedAt: string | null;
  status: 'RUNNING' | 'SUCCESS' | 'PARTIAL' | 'FAILED' | 'SKIPPED';
  rowsUpserted: number;
  message: string | null;
}

export interface SyncPanelStatus {
  running: boolean;
  current: SyncProgress | null;
  lastLogs: SyncLogRow[];
  run: SyncRunSummary | null;
}

interface Props<S extends string> {
  status: SyncPanelStatus | undefined;
  sources: { value: S; label: string }[];
  sourceName: (source: string) => string;
  /** Shown while nothing runs, e.g. the automatic schedule. */
  idleText: string;
  /** Confirmation text for a FULL rebuild of {@code source} (null = every source). */
  fullRebuildMessage: (source: S | null) => string;
  onStartSync: (mode: SyncMode, source?: S) => void;
  maxRows?: number;
}

const INTERRUPTED = '同步已中断（应用重启或异常退出），未完成';

/** The "数据同步" block of both settings drawers (C2): source picker, incremental / FULL buttons, live progress, run summary and log. */
export function SyncPanel<S extends string>({ status, sources, sourceName, idleText, fullRebuildMessage, onStartSync, maxRows = 20 }: Props<S>) {
  const confirm = useConfirm();
  const running = status?.running ?? false;
  const current = status?.current ?? null;
  const run = status?.run ?? null;
  const [source, setSource] = useState<S | ''>('');
  const target = source || undefined;

  async function fullRebuild() {
    const ok = await confirm({ message: fullRebuildMessage(source || null), confirmText: '开始重建' });
    if (ok) onStartSync('FULL', target);
  }

  const failed = run?.sources.filter(s => s.status === 'FAILED') ?? [];
  const logs = (status?.lastLogs ?? []).slice(0, maxRows);

  return (
    <section className={styles.section}>
      <h3 className={styles.sectionTitle}>数据同步</h3>
      <div className={styles.btnRow}>
        <select className={styles.input} value={source} onChange={e => setSource(e.target.value as S | '')}
                disabled={running} aria-label="同步数据源">
          <option value="">全部数据源</option>
          {sources.map(s => <option key={s.value} value={s.value}>{s.label}</option>)}
        </select>
        <button type="button" className="confirm-btn" onClick={() => onStartSync('INCREMENTAL', target)} disabled={running}>增量同步</button>
        <button type="button" className="cancel-btn" onClick={() => void fullRebuild()} disabled={running}>全量重建历史</button>
        <span className={styles.muted} role="status">
          {running
            ? `同步进行中：${current ? `${describeProgress(current)}（已运行 ${elapsedText(current.startedAt, null)}）` : '准备中…'}`
            : idleText}
        </span>
      </div>
      {run && (
        <div className={styles.runSummary} data-testid="run-summary">
          <strong>{describeRunLine(run)}</strong>
          {failed.length > 0 && (
            <span className={styles.runFailed}>
              {' '}· 失败：{failed.map(s => `${sourceName(s.source)}${s.message ? `（${s.message.slice(0, 60)}）` : ''}`).join('；')}
            </span>
          )}
        </div>
      )}
      <div className={styles.tableScroll}>
        <table className={styles.table}>
          <thead>
            <tr><th>数据源</th><th>模式</th><th>区间</th><th>状态</th><th className={styles.num}>行数</th><th>耗时</th><th>信息</th></tr>
          </thead>
          <tbody>
            {logs.map(l => {
              const orphaned = isOrphanedRun(l, running);
              const message = orphaned ? INTERRUPTED : l.message;
              return (
                <tr key={l.id} data-current-run={run != null && l.runId === run.runId}>
                  <td>{l.source}</td>
                  <td>{l.mode === 'FULL' ? '全量' : '增量'}</td>
                  <td>{l.rangeFrom ?? '—'} ~ {l.rangeTo ?? '—'}</td>
                  <td data-log-status={orphaned ? 'INTERRUPTED' : l.status}>{orphaned ? '已中断' : SYNC_STATUS_TEXT[l.status]}</td>
                  <td className={styles.num}>{l.rowsUpserted}</td>
                  <td>{orphaned ? '—' : elapsedText(l.startedAt, l.finishedAt)}</td>
                  <td className={styles.logMessage} title={message ?? undefined}>{message ?? ''}</td>
                </tr>
              );
            })}
            {status && status.lastLogs.length === 0 && <tr><td colSpan={7} className={styles.muted}>暂无同步记录</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}
