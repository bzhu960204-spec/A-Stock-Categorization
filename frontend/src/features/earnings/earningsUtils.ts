import type { EarningsCalendarData, EarningsEntry } from '../../api';

export const WEEKDAYS_CN = ['日', '一', '二', '三', '四', '五', '六'];
export const MONTHS_CN = ['1月', '2月', '3月', '4月', '5月', '6月', '7月', '8月', '9月', '10月', '11月', '12月'];

const pad = (n: number) => String(n).padStart(2, '0');

/** `month` is 0-based (like `Date#getMonth`). */
export function toDateStr(year: number, month: number, day: number): string {
  return `${year}-${pad(month + 1)}-${pad(day)}`;
}

export function formatDateCN(dateStr: string): string {
  const d = new Date(dateStr + 'T00:00:00');
  return `${d.getMonth() + 1}月${d.getDate()}日 (周${WEEKDAYS_CN[d.getDay()]})`;
}

/** The backend may omit empty sections. */
export function normalizeCalendar(data: Partial<EarningsCalendarData> | undefined): EarningsCalendarData {
  return {
    calendar: data?.calendar || {},
    monthsFetched: data?.monthsFetched || {},
    watchlist: data?.watchlist || [],
  };
}

/** `month` is 0-based. Shifts by `delta` months, wrapping across years. */
export function shiftMonth(year: number, month: number, delta: number) {
  const index = year * 12 + month + delta;
  return { year: Math.floor(index / 12), month: ((index % 12) + 12) % 12 };
}

/** Sorted distinct sectors reported in the given month (placeholder "—" excluded). */
export function monthSectors(calendar: EarningsCalendarData['calendar'], year: number, month: number): string[] {
  const prefix = `${year}-${pad(month + 1)}-`;
  const sectors = new Set<string>();
  for (const [date, entries] of Object.entries(calendar)) {
    if (!date.startsWith(prefix)) continue;
    for (const e of entries) if (e.sector && e.sector !== '—') sectors.add(e.sector);
  }
  return [...sectors].sort();
}

export function filterBySector(entries: readonly EarningsEntry[], sectors: ReadonlySet<string>): EarningsEntry[] {
  return sectors.size === 0 ? [...entries] : entries.filter(e => sectors.has(e.sector));
}

/** Earliest date on or after `today` that has entries, if it falls in today's month. */
export function nearestUpcomingDate(calendar: EarningsCalendarData['calendar'], today: Date): string | null {
  const todayStr = toDateStr(today.getFullYear(), today.getMonth(), today.getDate());
  const nearest = Object.keys(calendar)
    .filter(d => d >= todayStr)
    .sort()[0];
  return nearest && nearest.slice(0, 7) === todayStr.slice(0, 7) ? nearest : null;
}

export const isPastDate = (dateStr: string, now: Date) => new Date(dateStr + 'T00:00:00') < now;

export type EpsResult = { kind: 'none' } | { kind: 'reported'; actual?: string } | { kind: 'beat' } | { kind: 'miss' };

/** Result badge: beat / miss when both EPS figures are numeric, otherwise just "reported" for past or reported dates. */
export function epsResult(item: EarningsEntry, now: Date): EpsResult {
  if (!item.reported) return isPastDate(item.entryDate, now) ? { kind: 'reported' } : { kind: 'none' };
  const forecast = Number.parseFloat((item.epsForecast || '').replace('$', ''));
  const actual = Number.parseFloat((item.epsActual || '').replace('$', ''));
  if (Number.isNaN(actual)) return { kind: 'reported' };
  if (Number.isNaN(forecast)) return { kind: 'reported', actual: item.epsActual };
  return actual >= forecast ? { kind: 'beat' } : { kind: 'miss' };
}
