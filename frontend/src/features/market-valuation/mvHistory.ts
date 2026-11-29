// Temperature history (V-U3): chart data, the forward-return table cells and the CSV rows.

import type { MvForwardStats, MvTemperaturePoint } from '../../api';
import type { CsvCell } from '../../shared/utils/csv';
import { DASH, formatSignedPercent } from './mvFormat';

export type HistoryDatum = [string, number | null];

/**
 * Two line series over the same dates: conclusive readings, and reference values (too few components). The reference line also
 * takes the conclusive points next to it, so the two lines join instead of leaving a gap.
 */
export function splitHistory(points: MvTemperaturePoint[]): { conclusive: HistoryDatum[]; reference: HistoryDatum[] } {
  const conclusive: HistoryDatum[] = [];
  const reference: HistoryDatum[] = [];
  points.forEach((p, i) => {
    const besideReference = points[i - 1]?.conclusive === false || points[i + 1]?.conclusive === false;
    conclusive.push([p.date, p.conclusive ? p.value : null]);
    reference.push([p.date, !p.conclusive || besideReference ? p.value : null]);
  });
  return { conclusive, reference };
}

/** "+7.5%" with the details in the tooltip, or a dash when no month has the full horizon yet. */
export function forwardCell(s: MvForwardStats | undefined): { text: string; title: string } {
  if (!s || s.n === 0 || s.mean == null) return { text: DASH, title: '还没有满足该期限的样本' };
  return {
    text: formatSignedPercent(s.mean),
    title:
      `均值 ${formatSignedPercent(s.mean)} · 中位数 ${formatSignedPercent(s.median)} · 最低 ${formatSignedPercent(s.min)}` +
      ` · 最高 ${formatSignedPercent(s.max)} · ${s.n} 个月`,
  };
}

export function historyCsvRows(points: MvTemperaturePoint[]): CsvCell[][] {
  return [
    ['date', 'temperature', 'components_used', 'conclusive'],
    ...points.map(p => [p.date, p.value, p.used, p.conclusive]),
  ];
}
