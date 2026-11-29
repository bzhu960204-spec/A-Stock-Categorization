import { useCallback, useEffect, useRef } from 'react';
import { useQueryClient, type QueryKey } from '@tanstack/react-query';
import type { SyncRunSummary } from '../../api';
import { useToast } from '../ui/feedback/useFeedback';
import {
  describeSyncRun,
  INITIAL_SYNC_WATCH,
  markSyncStarted,
  stepSyncWatch,
  type FinishedRun,
  type SyncWatchState,
} from '../utils/syncRun';

interface Options {
  /** {@code run} from /sync/status; undefined while it is loading. */
  run: SyncRunSummary | null | undefined;
  /** Everything under this key is reloaded when any run finishes (a sync changes all of the module's data); pass a constant. */
  dataKey: QueryKey;
  /** A module-level function (it is an effect dependency). */
  sourceName: (source: string) => string;
}

/**
 * Shared sync follow-up for the macro modules (C2 / C3, replaces the per-page wasRunning / lastRunSize state machine): reloads the
 * module's queries whenever a run finishes, and toasts the outcome of runs this page started or watched in progress.
 * Call {@code markStarted} with the runId returned by POST /sync.
 */
export function useSyncWatcher({ run, dataKey, sourceName }: Options) {
  const toast = useToast();
  const queryClient = useQueryClient();
  const state = useRef<SyncWatchState>(INITIAL_SYNC_WATCH);
  const lastFinished = useRef<SyncRunSummary | null>(null);
  const announced = useRef<Set<string>>(new Set());

  const announce = useCallback(
    (finished: FinishedRun) => {
      if (announced.current.has(finished.run.runId)) return;
      announced.current.add(finished.run.runId);
      const msg = describeSyncRun(finished.run, sourceName, !finished.mine);
      if (msg.tone === 'error') toast.error(msg.text);
      else toast.success(msg.text);
    },
    [toast, sourceName],
  );

  useEffect(() => {
    const step = stepSyncWatch(state.current, run);
    state.current = step.state;
    if (!step.finished) return;
    lastFinished.current = step.finished.run;
    void queryClient.invalidateQueries({ queryKey: dataKey });
    if (step.finished.mine || step.finished.observed) announce(step.finished);
  }, [run, queryClient, announce, dataKey]);

  /** A run can finish before its POST returns to us; then the summary is already here and is announced right away. */
  const markStarted = useCallback(
    (runId: string) => {
      if (lastFinished.current?.runId === runId) {
        announce({ run: lastFinished.current, mine: true, observed: false });
        return;
      }
      state.current = markSyncStarted(state.current, runId);
    },
    [announce],
  );

  return { markStarted };
}
