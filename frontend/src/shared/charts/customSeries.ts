import type { ChartSeries } from './TimeSeriesChart';

/** raw = original values on up to two unit axes; z = z-score over the shown range; pct = % change from the first point. */
export type CustomMode = 'raw' | 'z' | 'pct';

/** Panel id of the custom panel in the trend pages' table of contents and `?panel=`. */
export const CUSTOM_PANEL_ID = 'custom';

export const CUSTOM_MODES: { id: CustomMode; label: string; title: string }[] = [
  { id: 'raw', label: '原值', title: '按单位分配左右两个轴，最多两种单位' },
  { id: 'z', label: 'z-score', title: '(值 − 区间均值) / 区间标准差，任意单位可放在一起比较走势' },
  { id: 'pct', label: '变化率 %', title: '相对区间第一个值的百分比变化；起点 ≤ 0 的序列（如利差）无法计算，会被略过' },
];

/** Anything with a code, name and unit (both modules' catalog entries fit). */
export interface CustomCatalogEntry {
  code: string;
  name: string;
  unit: string;
}

type Points = [string, number][];

export function zScore(points: Points): Points | null {
  if (points.length < 2) return null;
  const values = points.map(p => p[1]);
  const mean = values.reduce((a, b) => a + b, 0) / values.length;
  const sd = Math.sqrt(values.reduce((a, v) => a + (v - mean) ** 2, 0) / (values.length - 1));
  if (sd === 0) return null;
  return points.map(([d, v]) => [d, Math.round(((v - mean) / sd) * 1000) / 1000]);
}

export function pctFromStart(points: Points): Points | null {
  const base = points[0]?.[1];
  if (base == null || base <= 0) return null;
  return points.map(([d, v]) => [d, Math.round((v / base - 1) * 100 * 100) / 100]);
}

/** In raw mode, true when ticking `unit` would need a third axis. */
export function wouldAddThirdUnit(unit: string, selectedUnits: string[]): boolean {
  const distinct = new Set(selectedUnits);
  return distinct.size >= 2 && !distinct.has(unit);
}

export interface CustomChart {
  series: ChartSeries[];
  /** Codes left out because they cannot be shown in this mode (no variance / non-positive start). */
  skipped: string[];
}

/** Returns null in raw mode when more than two units are selected (only reachable through a stale URL). */
export function buildCustomChart(
  codes: string[],
  data: Record<string, Points>,
  catalog: Map<string, CustomCatalogEntry>,
  mode: CustomMode,
): CustomChart | null {
  const unitOf = (code: string) => catalog.get(code)?.unit ?? '';
  const nameOf = (code: string) => catalog.get(code)?.name ?? code;
  const axes = mode === 'raw' ? assignAxes(codes.map(unitOf)) : null;
  if (mode === 'raw' && !axes) return null;

  const series: ChartSeries[] = [];
  const skipped: string[] = [];
  for (const code of codes) {
    const points = data[code];
    if (!points || points.length === 0) continue;
    if (mode === 'raw') {
      series.push({ key: code, name: nameOf(code), unit: unitOf(code), points, axis: axes?.[unitOf(code)] ?? 0 });
      continue;
    }
    const transformed = mode === 'z' ? zScore(points) : pctFromStart(points);
    if (!transformed) skipped.push(code);
    else series.push({ key: code, name: nameOf(code), unit: mode === 'z' ? 'σ' : '%', points: transformed, axis: 0 });
  }
  return { series, skipped };
}

export const MAX_CUSTOM_SERIES = 6;

/**
 * Assigns each unit to the left (0) or right (1) axis in order of first use.
 * Returns null when more than two different units are selected (the chart only has two axes).
 */
export function assignAxes(units: string[]): Record<string, 0 | 1> | null {
  const distinct = [...new Set(units)];
  if (distinct.length > 2) return null;
  return Object.fromEntries(distinct.map((u, i) => [u, i as 0 | 1]));
}
