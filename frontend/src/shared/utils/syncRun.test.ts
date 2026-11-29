import { describe, expect, it } from 'vitest';
import type { SyncRunSource, SyncRunSummary } from '../../api';
import {
  describeRunLine,
  describeSyncRun,
  INITIAL_SYNC_WATCH,
  markSyncStarted,
  stepSyncWatch,
  type SyncWatchState,
} from './syncRun';

function source(name: string, status: SyncRunSource['status'], rows = 0, message: string | null = null): SyncRunSource {
  return {
    source: name,
    mode: 'INCREMENTAL',
    status,
    rows,
    message,
    startedAt: '2026-11-28T13:25:10',
    finishedAt: '2026-11-28T13:25:12',
  };
}

function run(runId: string, running: boolean, sources: SyncRunSource[] = []): SyncRunSummary {
  return {
    runId,
    mode: 'INCREMENTAL',
    trigger: 'MANUAL',
    startedAt: '2026-11-28T13:25:10',
    finishedAt: running ? null : '2026-11-28T13:25:12',
    running,
    sources,
    counts: {},
  };
}

function feed(state: SyncWatchState, ...answers: (SyncRunSummary | null | undefined)[]) {
  const finished = [];
  for (const a of answers) {
    const step = stepSyncWatch(state, a);
    state = step.state;
    if (step.finished) finished.push(step.finished);
  }
  return { state, finished };
}

describe('stepSyncWatch', () => {
  it('ignores the run that was already over when the page opened', () => {
    const { finished } = feed(INITIAL_SYNC_WATCH, undefined, run('old', false), run('old', false));
    expect(finished).toEqual([]);
  });

  it('reports a run started here exactly once, even if it finished between two polls', () => {
    let state = feed(INITIAL_SYNC_WATCH, run('old', false)).state;
    state = markSyncStarted(state, 'r1');
    const { finished, state: after } = feed(state, run('r1', false), run('r1', false));
    expect(finished).toHaveLength(1);
    expect(finished[0]).toMatchObject({ mine: true, observed: false });
    expect(after.mine).toEqual([]);
  });

  it('marks a background run that was seen in progress as observed, and one that came and went unseen as not', () => {
    const watched = feed(INITIAL_SYNC_WATCH, null, run('s1', true), run('s1', false));
    expect(watched.finished[0]).toMatchObject({ mine: false, observed: true });

    const unseen = feed(watched.state, run('s2', false));
    expect(unseen.finished[0]).toMatchObject({ mine: false, observed: false });
  });

  it('treats a run already running at page load as watched once it ends', () => {
    const { finished } = feed(INITIAL_SYNC_WATCH, run('r', true), run('r', false));
    expect(finished[0]).toMatchObject({ observed: true });
  });
});

describe('describeSyncRun', () => {
  const name = (s: string) => ({ NYFED: '纽约联储', FRED: 'FRED', TREASURY: '财政部' })[s] ?? s;

  it('leads with the failed sources and the first reason', () => {
    const msg = describeSyncRun(
      run('r', false, [
        source('NYFED', 'SUCCESS', 140),
        source('FRED', 'FAILED', 0, 'HTTP 503 from api.stlouisfed.org'),
      ]),
      name,
    );
    expect(msg.tone).toBe('error');
    expect(msg.text).toBe('同步完成，但 FRED 失败：HTTP 503 from api.stlouisfed.org（详见 ⚙ 设置中的日志）');
  });

  it('sums the rows and mentions partial and skipped sources', () => {
    const msg = describeSyncRun(
      run('r', false, [
        source('NYFED', 'SUCCESS', 1200),
        source('TREASURY', 'PARTIAL', 8),
        source('FRED', 'SKIPPED', 0, '未配置 FRED API Key'),
      ]),
      name,
      true,
    );
    expect(msg).toEqual({ tone: 'success', text: '后台同步完成（写入 1,208 行，财政部 部分失败，跳过 FRED）' });
  });
});

describe('describeRunLine', () => {
  it('summarises the trigger, the time and the per-status counts', () => {
    const summary = {
      ...run('r', false, [source('NYFED', 'SUCCESS', 140), source('FRED', 'FAILED')]),
      counts: { SUCCESS: 1, FAILED: 1 },
    };
    expect(describeRunLine(summary)).toBe('上一轮（手动 · 11-28 13:25）：成功 1 · 失败 1 · 写入 140 行');
    expect(describeRunLine({ ...summary, running: true, trigger: null })).toBe(
      '本轮（11-28 13:25）：成功 1 · 失败 1 · 写入 140 行',
    );
  });
});
