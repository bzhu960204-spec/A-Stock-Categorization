import type { MarketEvent } from '../../api';

export type Importance = 'HIGH' | 'MEDIUM' | 'LOW';

export interface EventFormData {
  title: string;
  eventDate: string;
  description: string;
  category: string;
  importance: Importance;
}

export const EMPTY_EVENT_FORM: EventFormData = {
  title: '',
  eventDate: '',
  description: '',
  category: '其他',
  importance: 'MEDIUM',
};

export function eventToForm(ev: MarketEvent): EventFormData {
  return {
    title: ev.title,
    eventDate: ev.eventDate,
    description: ev.description ?? '',
    category: ev.category ?? '其他',
    importance: ev.importance ?? 'MEDIUM',
  };
}

export const WEEKDAYS = ['一', '二', '三', '四', '五', '六', '日'];
export const MONTHS = ['1月', '2月', '3月', '4月', '5月', '6月', '7月', '8月', '9月', '10月', '11月', '12月'];
export const IMPORTANCE_LABELS: Record<Importance, string> = { HIGH: '重要', MEDIUM: '一般', LOW: '参考' };
export const IMPORTANCE_COLORS: Record<Importance, string> = {
  HIGH: 'var(--cal-high)',
  MEDIUM: 'var(--cal-medium)',
  LOW: 'var(--cal-low)',
};

const pad2 = (n: number) => String(n).padStart(2, '0');

/** `month` is 1-based. */
export function toDateStr(year: number, month: number, day: number) {
  return `${year}-${pad2(month)}-${pad2(day)}`;
}

/**
 * Layout of a month grid with Monday as the first column: the number of
 * leading blank cells, the day count, and the total cell count (whole weeks).
 */
export function monthGrid(year: number, month: number) {
  const days = new Date(year, month, 0).getDate();
  const offset = (new Date(year, month - 1, 1).getDay() + 6) % 7;
  return { offset, days, cells: Math.ceil((offset + days) / 7) * 7 };
}

export function shiftMonth(year: number, month: number, delta: number) {
  const index = year * 12 + (month - 1) + delta;
  return { year: Math.floor(index / 12), month: (index % 12) + 1 };
}

export function groupByDay(events: readonly MarketEvent[]): Map<number, MarketEvent[]> {
  const byDay = new Map<number, MarketEvent[]>();
  for (const ev of events) {
    const day = Number.parseInt(ev.eventDate.split('-')[2], 10);
    const list = byDay.get(day);
    if (list) list.push(ev);
    else byDay.set(day, [ev]);
  }
  return byDay;
}

/** Color of the day's dot: the most important event wins. */
export function dayDotColor(events: readonly MarketEvent[]): string {
  if (events.some(e => e.importance === 'HIGH')) return IMPORTANCE_COLORS.HIGH;
  if (events.some(e => e.importance === 'MEDIUM')) return IMPORTANCE_COLORS.MEDIUM;
  return IMPORTANCE_COLORS.LOW;
}

interface ImportEventItem {
  title?: string;
  date?: string;
  description?: string;
  category?: string;
  importance?: string;
}

const IMPORTANCES: readonly string[] = ['HIGH', 'MEDIUM', 'LOW'];

/**
 * Parses pasted import JSON (an array, or an object with an `events` array)
 * into valid events plus a human-readable reason for every skipped item.
 * Throws on malformed JSON or a wrong root shape.
 */
export function parseImportEvents(text: string): { valid: EventFormData[]; skipped: string[] } {
  const parsed: unknown = JSON.parse(text);
  const items = Array.isArray(parsed) ? parsed : (parsed as { events?: unknown } | null)?.events;
  if (!Array.isArray(items)) throw new Error('JSON 格式错误：根节点必须是数组或含 events 字段的对象');

  const valid: EventFormData[] = [];
  const skipped: string[] = [];
  for (const item of items as ImportEventItem[]) {
    if (!item?.title?.trim() || !item.date?.trim()) {
      skipped.push(`缺少 title/date: ${JSON.stringify(item).slice(0, 60)}`);
      continue;
    }
    if (!/^\d{4}-\d{2}-\d{2}$/.test(item.date)) {
      skipped.push(`日期格式错误 (需 YYYY-MM-DD): "${item.date}"`);
      continue;
    }
    valid.push({
      title: item.title.trim(),
      eventDate: item.date,
      description: item.description?.trim() ?? '',
      category: item.category?.trim() || '其他',
      importance: IMPORTANCES.includes(item.importance ?? '') ? (item.importance as Importance) : 'MEDIUM',
    });
  }
  return { valid, skipped };
}
