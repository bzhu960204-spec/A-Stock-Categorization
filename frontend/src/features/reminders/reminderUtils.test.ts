import { describe, expect, it } from 'vitest';
import type { EarningsCalendarData, EarningsEntry, MarketEvent, StockSummary } from '../../api';
import { buildReminders, dayLabel, monthLabel, reminderWindow } from './reminderUtils';

const TODAY = new Date(2026, 10, 27, 15, 30); // Fri 2026-11-27, afternoon

const event = (
  id: number,
  eventDate: string,
  importance: MarketEvent['importance'],
  title = `e${id}`,
): MarketEvent => ({
  id,
  title,
  eventDate,
  description: null,
  category: null,
  importance,
  createdAt: '',
  updatedAt: '',
});

const entry = (id: number, ticker: string, entryDate: string, reportTime = '盘后'): EarningsEntry => ({
  id,
  ticker,
  name: ticker,
  entryDate,
  reportTime,
  marketCap: '~1T',
  marketCapRaw: 1e12,
  sp500: true,
  sector: 'Tech',
  epsForecast: '',
  epsActual: '',
  surprise: '',
  numEstimates: 10,
  confirmed: true,
  reported: false,
  createdAt: '',
});

const stock = (id: number, code: string, market: string): StockSummary => ({
  id,
  code,
  name: `S${id}`,
  notes: null,
  market,
  researchValue: 0,
  recommender: null,
  archived: false,
  archivedAt: null,
  categories: [],
});

const calendar = (entries: EarningsEntry[], monthsFetched: Record<string, string>): EarningsCalendarData => {
  const byDate: EarningsCalendarData['calendar'] = {};
  for (const e of entries) (byDate[e.entryDate] ??= []).push(e);
  return { calendar: byDate, monthsFetched, watchlist: [] };
};

describe('reminderWindow', () => {
  it('covers today through today + 7 days and lists the months it touches', () => {
    expect(reminderWindow(TODAY)).toEqual({ from: '2026-11-27', to: '2026-12-04', months: ['2026-11', '2026-12'] });
    expect(reminderWindow(new Date(2026, 10, 3))).toEqual({
      from: '2026-11-03',
      to: '2026-11-10',
      months: ['2026-11'],
    });
    expect(reminderWindow(new Date(2026, 11, 30)).months).toEqual(['2026-12', '2027-01']);
  });
});

describe('buildReminders', () => {
  const window = reminderWindow(TODAY);

  it('keeps events inside the window, by date then importance', () => {
    const { events } = buildReminders(
      window,
      [
        event(1, '2026-11-26', 'HIGH'), // yesterday
        event(2, '2026-11-28', null),
        event(3, '2026-11-28', 'HIGH'),
        event(4, '2026-11-27', 'LOW'),
        event(5, '2026-12-04', 'MEDIUM'), // last day, inclusive
        event(6, '2026-12-05', 'HIGH'), // outside
      ],
      undefined,
      [],
    );
    expect(events.map(e => e.id)).toEqual([4, 3, 2, 5]);
  });

  it("matches earnings to the user's US stocks only, case-insensitively", () => {
    const cal = calendar(
      [
        entry(1, 'NVDA', '2026-12-02'),
        entry(2, 'AAPL', '2026-11-30', '盘后'),
        entry(3, 'MSFT', '2026-11-30', '盘前'),
        entry(4, 'TSLA', '2026-11-29'), // not mine
        entry(5, 'NVDA', '2026-12-10'), // outside
        entry(6, '600519', '2026-11-30'), // same code, but my stock is CN
      ],
      { '2026-11': 'x', '2026-12': 'y' },
    );
    const mine = [stock(1, 'nvda', 'US'), stock(2, 'AAPL ', 'us'), stock(3, 'MSFT', 'US'), stock(4, '600519', 'CN')];

    const r = buildReminders(window, [], cal, mine);

    expect(r.earnings.map(e => [e.entry.ticker, e.stock.id])).toEqual([
      ['MSFT', 3], // 盘前 before 盘后 on the same day
      ['AAPL', 2],
      ['NVDA', 1],
    ]);
    expect(r.allEarnings).toBe(5);
    expect(r.unfetchedMonths).toEqual([]);
  });

  it('reports window months whose earnings were never fetched', () => {
    expect(buildReminders(window, [], calendar([], { '2026-11': 'x' }), []).unfetchedMonths).toEqual(['2026-12']);
    expect(buildReminders(window, [], undefined, []).unfetchedMonths).toEqual([]);
  });
});

describe('labels', () => {
  it('names the next days and formats later ones with the weekday', () => {
    expect(dayLabel('2026-11-27', TODAY)).toBe('今天');
    expect(dayLabel('2026-11-28', TODAY)).toBe('明天');
    expect(dayLabel('2026-11-29', TODAY)).toBe('后天');
    expect(dayLabel('2026-12-02', TODAY)).toBe('周三 12-02');
    expect(monthLabel('2026-12')).toBe('12 月');
  });
});
