import type { EarningsCalendarData, EarningsEntry, MarketEvent, StockSummary } from '../../api';

/** Same window as the earnings calendar's watchlist: today through today + 7 days. */
export const REMINDER_DAYS = 7;

const WEEKDAYS = ['日', '一', '二', '三', '四', '五', '六'];
const IMPORTANCE_ORDER: Record<string, number> = { HIGH: 0, MEDIUM: 1, LOW: 2 };
const REPORT_TIME_ORDER: Record<string, number> = { 盘前: 0, 盘后: 1 };

const pad = (n: number) => String(n).padStart(2, '0');
const isoDate = (d: Date) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;

export interface ReminderWindow {
  /** YYYY-MM-DD, inclusive. */
  from: string;
  to: string;
  /** YYYY-MM of every month the window touches. */
  months: string[];
}

export function reminderWindow(today: Date, days = REMINDER_DAYS): ReminderWindow {
  const start = new Date(today.getFullYear(), today.getMonth(), today.getDate());
  const end = new Date(start.getFullYear(), start.getMonth(), start.getDate() + days);
  const months = [isoDate(start).slice(0, 7)];
  if (isoDate(end).slice(0, 7) !== months[0]) months.push(isoDate(end).slice(0, 7));
  return { from: isoDate(start), to: isoDate(end), months };
}

export interface EarningsReminder {
  entry: EarningsEntry;
  stock: StockSummary;
}

export interface Reminders {
  events: MarketEvent[];
  /** Earnings of the user's own US stocks inside the window. */
  earnings: EarningsReminder[];
  /** All cached large-cap earnings inside the window. */
  allEarnings: number;
  /** Months in the window whose earnings were never fetched (YYYY-MM). */
  unfetchedMonths: string[];
}

export function buildReminders(
  window: ReminderWindow,
  events: readonly MarketEvent[],
  calendar: EarningsCalendarData | undefined,
  stocks: readonly StockSummary[],
): Reminders {
  const inWindow = (date: string) => date >= window.from && date <= window.to;

  const sortedEvents = events
    .filter(e => inWindow(e.eventDate))
    .sort(
      (a, b) =>
        a.eventDate.localeCompare(b.eventDate) ||
        (IMPORTANCE_ORDER[a.importance ?? ''] ?? 3) - (IMPORTANCE_ORDER[b.importance ?? ''] ?? 3) ||
        a.title.localeCompare(b.title),
    );

  const usStocks = new Map<string, StockSummary>();
  for (const s of stocks) {
    if (s.market.trim().toUpperCase() === 'US') usStocks.set(s.code.trim().toUpperCase(), s);
  }

  const earnings: EarningsReminder[] = [];
  let allEarnings = 0;
  for (const [date, entries] of Object.entries(calendar?.calendar ?? {})) {
    if (!inWindow(date)) continue;
    allEarnings += entries.length;
    for (const entry of entries) {
      const stock = usStocks.get(entry.ticker.toUpperCase());
      if (stock) earnings.push({ entry, stock });
    }
  }
  earnings.sort(
    (a, b) =>
      a.entry.entryDate.localeCompare(b.entry.entryDate) ||
      (REPORT_TIME_ORDER[a.entry.reportTime] ?? 2) - (REPORT_TIME_ORDER[b.entry.reportTime] ?? 2) ||
      a.entry.ticker.localeCompare(b.entry.ticker),
  );

  const fetched = calendar?.monthsFetched ?? {};
  const unfetchedMonths = calendar ? window.months.filter(m => !fetched[m]) : [];

  return { events: sortedEvents, earnings, allEarnings, unfetchedMonths };
}

/** "今天" / "明天" / "后天", otherwise "周三 12-03". */
export function dayLabel(date: string, today: Date): string {
  const [y, m, d] = date.split('-').map(Number);
  const day = new Date(y, m - 1, d);
  const start = new Date(today.getFullYear(), today.getMonth(), today.getDate());
  const diff = Math.round((day.getTime() - start.getTime()) / 86_400_000);
  if (diff === 0) return '今天';
  if (diff === 1) return '明天';
  if (diff === 2) return '后天';
  return `周${WEEKDAYS[day.getDay()]} ${pad(m)}-${pad(d)}`;
}

/** "2026-12" → "12 月". */
export const monthLabel = (month: string) => `${Number(month.slice(5, 7))} 月`;
