import { describe, expect, it } from 'vitest';
import { parseList, patchParams, pickEnum } from './useQueryParams';
import { syncPillText } from '../ui/macro/macroUtils';

describe('query params', () => {
  it('patches keys and drops empty values, keeping the rest', () => {
    const next = patchParams(new URLSearchParams('tab=qe&view=alerts&x=1'), {
      tab: 'trends',
      view: null,
      panel: '',
      custom: 'A,B',
    });
    expect(next.toString()).toBe('tab=trends&x=1&custom=A%2CB');
  });

  it('falls back on unknown enum values and parses comma lists', () => {
    expect(pickEnum('scatter', ['overview', 'qe'] as const, 'overview')).toBe('overview');
    expect(parseList(' A, ,B ')).toEqual(['A', 'B']);
  });
});

describe('syncPillText', () => {
  const names = (s: string) => ({ FACTSET: 'FactSet 周报' })[s] ?? s;

  it('shows the display name and step while running, the data date otherwise', () => {
    expect(syncPillText(true, { source: 'FACTSET', step: 12, steps: 60 }, names, '2026-11-27')).toBe(
      '⟳ 同步中 · FactSet 周报 12/60',
    );
    expect(syncPillText(false, null, names, '2026-11-27')).toBe('数据截至 2026-11-27');
  });
});
