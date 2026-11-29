import { describe, expect, it } from 'vitest';
import type { MvTemperaturePoint } from '../../api';
import { forwardCell, splitHistory } from './mvHistory';

const pt = (date: string, value: number, conclusive: boolean): MvTemperaturePoint => ({
  date,
  value,
  used: conclusive ? 3 : 2,
  conclusive,
});

describe('splitHistory', () => {
  it('puts reference values on their own line and joins it to the neighbouring conclusive point', () => {
    const { conclusive, reference } = splitHistory([
      pt('2004-07-31', 70, false),
      pt('2004-08-31', 72, false),
      pt('2004-09-30', 75, true),
      pt('2004-10-31', 76, true),
    ]);
    expect(conclusive.map(d => d[1])).toEqual([null, null, 75, 76]);
    expect(reference.map(d => d[1])).toEqual([70, 72, 75, null]);
  });
});

describe('forwardCell', () => {
  it('shows the mean and lists the details, or a dash without samples', () => {
    const cell = forwardCell({ years: 10, n: 5, mean: 5.3, median: 5.2, min: 4.9, max: 6.1 });
    expect(cell.text).toBe('+5.3%');
    expect(cell.title).toContain('5 个月');
    expect(forwardCell({ years: 10, n: 0, mean: null, median: null, min: null, max: null }).text).toBe('—');
  });
});
