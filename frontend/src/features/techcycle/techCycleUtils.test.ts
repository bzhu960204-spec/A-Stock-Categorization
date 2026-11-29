import { describe, expect, it } from 'vitest';
import type { TechCyclePhase } from '../../api';
import { emptyPhaseForm, phaseFormError, timelineLayout, toPayload } from './techCycleUtils';

const phase = (id: number, p: Partial<TechCyclePhase>): TechCyclePhase => ({
  id,
  techCycleId: 1,
  title: `p${id}`,
  phaseType: null,
  startYear: 2020,
  startQuarter: null,
  endYear: 2020,
  endQuarter: null,
  notes: null,
  sortOrder: 0,
  createdAt: '2026-01-01T00:00:00',
  ...p,
});

describe('timelineLayout', () => {
  it('positions bars in quarters, treating missing quarters as whole years', () => {
    // 2020 (Q1–Q4) and 2021 Q3 – 2022 Q2 → timeline spans 2020Q1..2022Q2 = 10 quarters.
    const { bars, yearMarks } = timelineLayout(
      [
        phase(1, { startYear: 2020, endYear: 2020 }),
        phase(2, { startYear: 2021, startQuarter: 3, endYear: 2022, endQuarter: 2 }),
      ],
      new Date(2030, 0, 1),
    );
    expect(bars.map(b => [b.left, b.width])).toEqual([
      [0, 40],
      [60, 40],
    ]);
    expect(yearMarks.map(m => [m.year, m.left])).toEqual([
      [2020, 0],
      [2021, 40],
      [2022, 80],
    ]);
  });

  it('shows the today line only inside the span and thins out long rulers', () => {
    const phases = [phase(1, { startYear: 1990, endYear: 2030 })];
    const inside = timelineLayout(phases, new Date(2010, 6, 1));
    expect(inside.todayLeft).not.toBeNull();
    expect(inside.yearMarks.map(m => m.year)).toEqual([1990, 1995, 2000, 2005, 2010, 2015, 2020, 2025, 2030]);
    expect(timelineLayout(phases, new Date(2040, 0, 1)).todayLeft).toBeNull();
  });
});

describe('phaseFormError', () => {
  it('rejects a missing title and an end before the start (including within the same year)', () => {
    expect(phaseFormError({ ...emptyPhaseForm(2026), title: ' ' })).toBe('请填写阶段名称');
    expect(phaseFormError({ ...emptyPhaseForm(2026), title: 'x', startYear: 2027, endYear: 2026 })).toContain('早于');
    expect(
      phaseFormError({ ...emptyPhaseForm(2026), title: 'x', endYear: 2026, startQuarter: 3, endQuarter: 1 }),
    ).toContain('早于');
    expect(phaseFormError({ ...emptyPhaseForm(2026), title: 'x', endYear: 2026, startQuarter: 3 })).toBeNull();
  });
});

describe('toPayload', () => {
  it('trims text and maps "不限" quarters to undefined', () => {
    expect(toPayload({ ...emptyPhaseForm(2026), title: ' 成长 ', notes: ' n ', endQuarter: 2 })).toEqual({
      title: '成长',
      phaseType: 'GROWTH',
      startYear: 2026,
      startQuarter: undefined,
      endYear: 2027,
      endQuarter: 2,
      notes: 'n',
      sortOrder: 0,
    });
  });
});
