// Desktop (browser) notifications for the macro monitors: opt-in per browser, only for the alert kinds the user picked.

export interface NotifyPrefs {
  /** QE radar stage changes (not likelihood or text hits). */
  liquidityStage: boolean;
  /** Valuation threshold / level alerts. */
  valuation: boolean;
}

export const NOTIFY_PREFS_KEY = 'macro:desktop-notify';
/** The newest alert id already notified, per source; alerts at or below it are never shown again. */
export const NOTIFIED_KEY = 'macro:desktop-notified';
export const NOTIFY_PREFS_EVENT = 'macro:desktop-notify-changed';
const DEFAULT_PREFS: NotifyPrefs = { liquidityStage: false, valuation: false };

export type NotifySource = 'qe' | 'mv';

function readJson<T extends object>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? { ...fallback, ...(JSON.parse(raw) as T) } : fallback;
  } catch {
    return fallback;
  }
}

export const readNotifyPrefs = (): NotifyPrefs => readJson(NOTIFY_PREFS_KEY, DEFAULT_PREFS);

export function saveNotifyPrefs(prefs: NotifyPrefs): void {
  localStorage.setItem(NOTIFY_PREFS_KEY, JSON.stringify(prefs));
  window.dispatchEvent(new Event(NOTIFY_PREFS_EVENT));
}

export const readNotified = (): Partial<Record<NotifySource, number>> =>
  readJson<Partial<Record<NotifySource, number>>>(NOTIFIED_KEY, {});

export function saveNotified(source: NotifySource, id: number): void {
  localStorage.setItem(NOTIFIED_KEY, JSON.stringify({ ...readNotified(), [source]: id }));
}

/** Switching a kind on starts afresh, so alerts raised while it was off are not replayed. */
export function forgetNotified(source: NotifySource): void {
  const next = { ...readNotified() };
  delete next[source];
  localStorage.setItem(NOTIFIED_KEY, JSON.stringify(next));
}

export const SOURCE_OF: Record<keyof NotifyPrefs, NotifySource> = { liquidityStage: 'qe', valuation: 'mv' };

export const notificationsSupported = () => typeof window !== 'undefined' && 'Notification' in window;

interface AlertLike {
  id: number;
  alertType: string;
  acknowledged: boolean;
}

/**
 * The unread alerts to show now, oldest first, and the id to remember. Without a remembered id (first run, or notifications just
 * switched on) nothing is shown: only alerts raised from now on are notified, never the backlog.
 */
export function pickNew<A extends AlertLike>(
  alerts: A[],
  lastId: number | undefined,
  wanted: (a: A) => boolean,
): { show: A[]; lastId: number } {
  const maxId = alerts.reduce((m, a) => Math.max(m, a.id), lastId ?? 0);
  if (lastId == null) return { show: [], lastId: maxId };
  const show = alerts.filter(a => a.id > lastId && !a.acknowledged && wanted(a)).sort((a, b) => a.id - b.id);
  return { show, lastId: maxId };
}
