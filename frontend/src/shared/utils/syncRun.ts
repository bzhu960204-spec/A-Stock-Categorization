import type { SyncRunSource, SyncRunSummary } from '../../api';

/** What the worker is doing right now; both modules' /sync/status "current" have this shape. */
export interface SyncProgress {
  source: string;
  sourceIndex: number;
  sourceCount: number;
  step: number;
  steps: number;
  label: string | null;
  startedAt: string;
}

/**
 * Follows the backend's sync runs by id (C3) instead of guessing "this run" from the newest log rows: a run is reported once,
 * when its summary first appears finished. {@code mine} holds the ids this page started; {@code seenRunning} the run last
 * seen in progress, so a scheduled run the user watched also gets a toast while one that came and went unseen stays silent.
 */
export interface SyncWatchState {
  initialized: boolean;
  lastFinishedRunId: string | null;
  seenRunning: string | null;
  mine: string[];
}

export interface FinishedRun {
  run: SyncRunSummary;
  /** Started from this page (POST /sync returned its id). */
  mine: boolean;
  /** Seen in progress by this page. */
  observed: boolean;
}

export const INITIAL_SYNC_WATCH: SyncWatchState = {
  initialized: false,
  lastFinishedRunId: null,
  seenRunning: null,
  mine: [],
};

/** Folds one /sync/status answer into the state; {@code finished} is set exactly once per run. */
export function stepSyncWatch(
  state: SyncWatchState,
  run: SyncRunSummary | null | undefined,
): { state: SyncWatchState; finished?: FinishedRun } {
  if (run === undefined) return { state };
  if (run === null) return { state: { ...state, initialized: true } };
  if (run.running) return { state: { ...state, initialized: true, seenRunning: run.runId } };
  if (run.runId === state.lastFinishedRunId) return { state: { ...state, initialized: true } };

  const mine = state.mine.includes(run.runId);
  const next: SyncWatchState = {
    initialized: true,
    lastFinishedRunId: run.runId,
    seenRunning: null,
    mine: state.mine.filter(id => id !== run.runId),
  };
  // The run that was already over when the page opened is history, not news (unless this page started it).
  if (!state.initialized && !mine) return { state: next };
  return { state: next, finished: { run, mine, observed: state.seenRunning === run.runId } };
}

export function markSyncStarted(state: SyncWatchState, runId: string): SyncWatchState {
  return state.mine.includes(runId) ? state : { ...state, mine: [...state.mine, runId] };
}

export interface SyncRunMessage {
  tone: 'success' | 'error';
  text: string;
}

/** The toast for a finished run: failures first (with the first reason), then partial results and skipped sources. */
export function describeSyncRun(
  run: SyncRunSummary,
  sourceName: (source: string) => string,
  background = false,
): SyncRunMessage {
  const names = (status: string) => run.sources.filter(s => s.status === status).map(s => sourceName(s.source));
  const failed = run.sources.filter(s => s.status === 'FAILED');
  const prefix = background ? '后台同步完成' : '同步完成';
  if (failed.length > 0) {
    const reason = failed[0].message ? `：${failed[0].message.slice(0, 80)}` : '';
    return { tone: 'error', text: `${prefix}，但 ${names('FAILED').join('、')} 失败${reason}（详见 ⚙ 设置中的日志）` };
  }
  const rows = run.sources.reduce((sum, s) => sum + s.rows, 0);
  const notes = [`写入 ${rows.toLocaleString('en-US')} 行`];
  if (names('PARTIAL').length > 0) notes.push(`${names('PARTIAL').join('、')} 部分失败`);
  if (names('SKIPPED').length > 0) notes.push(`跳过 ${names('SKIPPED').join('、')}`);
  return { tone: 'success', text: `${prefix}（${notes.join('，')}）` };
}

/** "2分10秒" / "35秒"; a log without an end time is measured up to {@code nowMs} (still running). */
export function elapsedText(start: string, end: string | null, nowMs: number = Date.now()): string {
  const endMs = end ? new Date(end).getTime() : nowMs;
  const seconds = Math.max(0, Math.round((endMs - new Date(start).getTime()) / 1000));
  return seconds >= 60 ? `${Math.floor(seconds / 60)}分${seconds % 60}秒` : `${seconds}秒`;
}

/** "FRED（1/3） · 步骤 5/14 · UST2Y". */
export function describeProgress(p: SyncProgress): string {
  const parts = [`${p.source}（${p.sourceIndex}/${p.sourceCount}）`];
  if (p.steps > 0) parts.push(`步骤 ${p.step}/${p.steps}`);
  if (p.label) parts.push(p.label);
  return parts.join(' · ');
}

/** A RUNNING row while the backend reports idle is a leftover from a run that died (restart / crash). */
export function isOrphanedRun(log: { status: string }, running: boolean): boolean {
  return log.status === 'RUNNING' && !running;
}

export const SYNC_STATUS_TEXT: Record<SyncRunSource['status'], string> = {
  RUNNING: '运行中',
  SUCCESS: '成功',
  PARTIAL: '部分成功',
  FAILED: '失败',
  SKIPPED: '已跳过',
};
const TRIGGER_TEXT: Record<string, string> = { MANUAL: '手动', SCHEDULED: '定时', CATCH_UP: '自动补同步' };

/** "上一轮（手动 · 11-28 13:25）：成功 3 · 失败 1 · 写入 1,208 行" from the backend's run summary (C3). */
export function describeRunLine(run: SyncRunSummary): string {
  const when = run.startedAt.slice(5, 16).replace('T', ' ');
  const trigger = run.trigger ? `${TRIGGER_TEXT[run.trigger] ?? run.trigger} · ` : '';
  const counts = (Object.keys(SYNC_STATUS_TEXT) as SyncRunSource['status'][])
    .filter(s => (run.counts[s] ?? 0) > 0)
    .map(s => `${SYNC_STATUS_TEXT[s]} ${run.counts[s]}`);
  const rows = run.sources.reduce((sum, s) => sum + s.rows, 0);
  return `${run.running ? '本轮' : '上一轮'}（${trigger}${when}）：${[...counts, `写入 ${rows.toLocaleString('en-US')} 行`].join(' · ')}`;
}
