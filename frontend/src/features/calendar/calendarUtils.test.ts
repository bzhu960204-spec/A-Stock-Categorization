import { describe, expect, it } from 'vitest';
import type { MarketEvent } from '../../api';
import { groupByDay, monthGrid, parseImportEvents, shiftMonth } from './calendarUtils';

describe('monthGrid', () => {
  it('starts weeks on Monday and pads to whole weeks', () => {
    // 2026-06-01 is a Monday, 30 days → no leading blanks, 5 weeks.
    expect(monthGrid(2026, 6)).toEqual({ offset: 0, days: 30, cells: 35 });
    // 2026-02-01 is a Sunday → 6 leading blanks, 28 days → 5 weeks.
    expect(monthGrid(2026, 2)).toEqual({ offset: 6, days: 28, cells: 35 });
  });
});

describe('shiftMonth', () => {
  it('wraps across year boundaries', () => {
    expect(shiftMonth(2026, 1, -1)).toEqual({ year: 2025, month: 12 });
    expect(shiftMonth(2026, 12, 1)).toEqual({ year: 2027, month: 1 });
  });
});

describe('groupByDay', () => {
  it('groups events by day of month', () => {
    const ev = (id: number, eventDate: string): MarketEvent => ({
      id,
      title: `e${id}`,
      eventDate,
      description: null,
      category: null,
      importance: null,
      createdAt: '2026-06-01T00:00:00',
      updatedAt: '2026-06-01T00:00:00',
    });
    const byDay = groupByDay([ev(1, '2026-06-03'), ev(2, '2026-06-18'), ev(3, '2026-06-03')]);
    expect(byDay.get(3)?.map(e => e.id)).toEqual([1, 3]);
    expect(byDay.get(18)?.map(e => e.id)).toEqual([2]);
  });
});

describe('parseImportEvents', () => {
  it('normalizes valid items and reports every skipped one', () => {
    const { valid, skipped } = parseImportEvents(
      JSON.stringify({
        events: [
          { title: ' FOMC ', date: '2026-06-18', importance: 'HIGH' },
          { title: 'CPI', date: '2026-06-10', importance: 'BOGUS', category: '' },
          { title: 'no date' },
          { title: 'bad date', date: '2026/06/01' },
        ],
      }),
    );
    expect(valid).toEqual([
      { title: 'FOMC', eventDate: '2026-06-18', description: '', category: '其他', importance: 'HIGH' },
      { title: 'CPI', eventDate: '2026-06-10', description: '', category: '其他', importance: 'MEDIUM' },
    ]);
    expect(skipped).toHaveLength(2);
    expect(skipped[1]).toContain('2026/06/01');
  });

  it('rejects a root that is neither an array nor { events: [] }', () => {
    expect(() => parseImportEvents('{"items": []}')).toThrow('根节点');
    expect(() => parseImportEvents('null')).toThrow('根节点');
    expect(() => parseImportEvents('not json')).toThrow();
  });
});
