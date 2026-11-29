// FactSet bookkeeping helpers (V-U6): which weeks can take a manual forward PE, and the back-fill's remaining time.

import type { MvFactsetReport, MvSyncProgress } from '../../api';

/** A week without a parsed forward PE: not found, unreadable, or parsed without that one field. */
export function needsManualPe(r: Pick<MvFactsetReport, 'status' | 'missingFields'>): boolean {
  if (r.status === 'NOT_FOUND' || r.status === 'PARSE_FAILED') return true;
  return r.status === 'PARSED' && (r.missingFields ?? '').split(',').includes('FS_FWD_PE');
}

/**
 * The FactSet step of a running sync as a fraction and an estimate of the time left, from the average time per finished week
 * (a step is announced when its week starts, so step − 1 weeks are done); null when FactSet is not the source being synced.
 */
export function factsetEta(
  progress: MvSyncProgress | null | undefined,
  now: number,
): { pct: number; remaining: string | null } | null {
  if (!progress || progress.source !== 'FACTSET' || progress.steps <= 0) return null;
  const done = Math.max(0, progress.step - 1);
  const pct = Math.min(100, Math.round((done / progress.steps) * 100));
  const elapsed = (now - new Date(progress.startedAt).getTime()) / 1000;
  if (done === 0 || !Number.isFinite(elapsed) || elapsed <= 0) return { pct, remaining: null };
  const seconds = Math.round((elapsed / done) * (progress.steps - done));
  const remaining = seconds < 60 ? `约 ${seconds} 秒` : `约 ${Math.round(seconds / 60)} 分钟`;
  return { pct, remaining };
}
