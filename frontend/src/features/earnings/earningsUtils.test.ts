import { describe, expect, it } from 'vitest';
import type { EarningsEntry } from '../../api';
import { epsResult, filterBySector, monthSectors, nearestUpcomingDate, shiftMonth } from './earningsUtils';

const entry = (p: Partial<EarningsEntry>): EarningsEntry => ({
  id: 1,
  ticker: 'AAPL',
  name: 'Apple',
  entryDate: '2026-11-20',
  reportTime: '盘后',
  marketCap: '~3T',
  marketCapRaw: 3e12,
  sp500: true,
  sector: 'Tech',
  epsForecast: '',
  epsActual: '',
  surprise: '',
  numEstimates: 30,
  confirmed: true,
  reported: false,
  createdAt: '2026-11-01T00:00:00',
  ...p,
});

describe('shiftMonth (0-based)', () => {
  it('wraps across year boundaries', () => {
    expect(shiftMonth(2026, 0, -1)).toEqual({ year: 2025, month: 11 });
    expect(shiftMonth(2026, 11, 1)).toEqual({ year: 2027, month: 0 });
  });
});

describe('monthSectors / filterBySector', () => {
  const calendar = {
    '2026-11-03': [entry({ sector: 'Tech' }), entry({ id: 2, sector: '—' })],
    '2026-11-20': [entry({ id: 3, sector: 'Energy' })],
    '2026-12-01': [entry({ id: 4, sector: 'Retail' })],
  };

  it('lists sorted sectors of the month only, without the "—" placeholder', () => {
    expect(monthSectors(calendar, 2026, 10)).toEqual(['Energy', 'Tech']);
  });

  it('keeps everything when no sector is selected', () => {
    expect(filterBySector(calendar['2026-11-03'], new Set())).toHaveLength(2);
    expect(filterBySector(calendar['2026-11-03'], new Set(['Tech'])).map(e => e.id)).toEqual([1]);
  });
});

describe('nearestUpcomingDate', () => {
  const calendar = { '2026-11-02': [entry({})], '2026-11-25': [entry({})], '2026-12-03': [entry({})] };

  it('picks the first date on or after today within the current month', () => {
    expect(nearestUpcomingDate(calendar, new Date(2026, 10, 20))).toBe('2026-11-25');
    expect(nearestUpcomingDate(calendar, new Date(2026, 10, 25))).toBe('2026-11-25');
  });

  it('returns null when the next date is in a later month', () => {
    expect(nearestUpcomingDate(calendar, new Date(2026, 10, 26))).toBeNull();
  });
});

describe('epsResult', () => {
  const now = new Date(2026, 10, 28);

  it('compares numeric EPS figures', () => {
    expect(epsResult(entry({ reported: true, epsForecast: '$1.00', epsActual: '$1.20' }), now)).toEqual({
      kind: 'beat',
    });
    expect(epsResult(entry({ reported: true, epsForecast: '$1.00', epsActual: '$0.90' }), now)).toEqual({
      kind: 'miss',
    });
  });

  it('falls back to "reported" when figures are missing, and shows nothing for future dates', () => {
    expect(epsResult(entry({ reported: true, epsActual: '$1.20' }), now)).toEqual({
      kind: 'reported',
      actual: '$1.20',
    });
    expect(epsResult(entry({ reported: false, entryDate: '2026-11-20' }), now)).toEqual({ kind: 'reported' });
    expect(epsResult(entry({ reported: false, entryDate: '2026-12-20' }), now)).toEqual({ kind: 'none' });
  });
});
