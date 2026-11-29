import { useEffect, useMemo, useState } from 'react';
import type { LiquidityDashboard, QeRadarView } from '../../api';
import { diffSinceVisit, takeSnapshot, type VisitSnapshot } from './sinceVisit';

/** The latest snapshot the user saw (updated on every view). */
const LAST_VISIT_KEY = 'liq:last-visit';
/** The snapshot this browser session compares against: the previous session's last view, fixed for the whole session. */
const BASELINE_KEY = 'liq:visit-baseline';
const NONE = 'none';

function read(storage: Storage, key: string): VisitSnapshot | null | undefined {
  try {
    const raw = storage.getItem(key);
    if (raw == null) return undefined;
    return raw === NONE ? null : (JSON.parse(raw) as VisitSnapshot);
  } catch {
    return undefined;
  }
}

/** The previous visit's snapshot, fixed for this session; null on the very first visit. */
function loadBaseline(): VisitSnapshot | null {
  const fixed = read(sessionStorage, BASELINE_KEY);
  if (fixed !== undefined) return fixed;
  const previous = read(localStorage, LAST_VISIT_KEY) ?? null;
  sessionStorage.setItem(BASELINE_KEY, previous ? JSON.stringify(previous) : NONE);
  return previous;
}

/**
 * "Since your last visit": compares what the overview shows now with what the user saw in the previous browser session. The
 * comparison point stays fixed while the session lasts (refreshes and tab switches keep the summary) until marked as read.
 */
export function useSinceLastVisit(
  d: LiquidityDashboard | undefined,
  radar: Pick<QeRadarView, 'stage' | 'likelihood'> | undefined,
) {
  const [baseline, setBaseline] = useState<VisitSnapshot | null>(loadBaseline);
  const current = useMemo(() => (d ? takeSnapshot(d, radar, new Date().toISOString()) : null), [d, radar]);

  useEffect(() => {
    if (!current) return;
    // While the radar is still loading, keep the radar part of the previous snapshot rather than forgetting it.
    const previous = radar ? null : read(localStorage, LAST_VISIT_KEY);
    const next = previous ? { ...current, stage: previous.stage, likelihood: previous.likelihood } : current;
    localStorage.setItem(LAST_VISIT_KEY, JSON.stringify(next));
  }, [current, radar]);

  const items = useMemo(() => (baseline && d ? diffSinceVisit(baseline, d, radar) : []), [baseline, d, radar]);

  function markRead() {
    if (!current) return;
    sessionStorage.setItem(BASELINE_KEY, JSON.stringify(current));
    setBaseline(current);
  }

  return { since: baseline?.at ?? null, items, markRead };
}
