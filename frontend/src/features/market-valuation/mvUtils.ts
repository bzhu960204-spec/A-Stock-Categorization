// Percentile windows, chart ranges, source names and manual-series presets of the market valuation module.

import type { MvMarketWindowKey, MvSourceStatus, MvWindow } from '../../api';
import { useCallback } from 'react';
import { pickEnum, useQueryParams } from '../../shared/hooks/useQueryParams';
import { subtractMonths } from '../../shared/utils/date';

// ---------- percentile window ----------

export const MV_WINDOWS: { id: MvWindow; label: string }[] = [
  { id: '10Y', label: '10Y' },
  { id: '20Y', label: '20Y' },
  { id: 'SINCE_1990', label: '1990 至今' },
  { id: 'ALL', label: '全部' },
];
export const DEFAULT_WINDOW: MvWindow = '20Y';
export const WINDOW_STORAGE_KEY = 'mv.window';

export function windowLabel(window: MvWindow): string {
  switch (window) {
    case '10Y':
      return '10 年';
    case '20Y':
      return '20 年';
    case 'SINCE_1990':
      return '1990 至今';
    case 'ALL':
      return '全部历史';
  }
}

/** First day of the percentile window ending at {@code latest}; null when it is open-ended. */
export function windowStart(window: MvWindow, latest: string): string | null {
  switch (window) {
    case '10Y':
      return subtractMonths(latest, 120);
    case '20Y':
      return subtractMonths(latest, 240);
    case 'SINCE_1990':
      return '1990-01-01';
    case 'ALL':
      return null;
  }
}

export function loadStoredWindow(): MvWindow {
  try {
    const stored = localStorage.getItem(WINDOW_STORAGE_KEY);
    return MV_WINDOWS.find(w => w.id === stored)?.id ?? DEFAULT_WINDOW;
  } catch {
    return DEFAULT_WINDOW;
  }
}

export function storeWindow(window: MvWindow): void {
  try {
    localStorage.setItem(WINDOW_STORAGE_KEY, window);
  } catch {
    // Storage disabled (private mode): the choice just is not remembered.
  }
}

/** The multi-market table only has 1Y / 5Y / 10Y / 20Y windows; the open-ended ones map to the longest. */
export function marketWindowFor(window: MvWindow): MvMarketWindowKey {
  return window === '10Y' ? '10Y' : '20Y';
}

export const MARKET_WINDOWS: MvMarketWindowKey[] = ['1Y', '5Y', '10Y', '20Y'];

// ---------- chart ranges ----------

export type ChartRange = '3Y' | '5Y' | '10Y' | '20Y' | '1990' | 'ALL';
export const CHART_RANGES: { id: ChartRange; label: string }[] = [
  { id: '3Y', label: '3Y' },
  { id: '5Y', label: '5Y' },
  { id: '10Y', label: '10Y' },
  { id: '20Y', label: '20Y' },
  { id: '1990', label: '1990 至今' },
  { id: 'ALL', label: '全部' },
];
/** Shiller data (multpl) starts in 1871. */
export const CHART_EARLIEST = '1871-01-01';
export const DEFAULT_CHART_RANGE: ChartRange = '10Y';

/** The trend tabs' range in `?range=` (L-F2), so a refresh or Back keeps it; the default is left out of the URL. */
export function useChartRangeParam(): [ChartRange, (range: ChartRange) => void] {
  const { params, update } = useQueryParams();
  const range = pickEnum(
    params.get('range'),
    CHART_RANGES.map(r => r.id),
    DEFAULT_CHART_RANGE,
  );
  const setRange = useCallback(
    (next: ChartRange) => update({ range: next === DEFAULT_CHART_RANGE ? null : next }, { replace: true }),
    [update],
  );
  return [range, setRange];
}

export function chartRangeStart(range: ChartRange, today: string): string {
  switch (range) {
    case '3Y':
      return subtractMonths(today, 36);
    case '5Y':
      return subtractMonths(today, 60);
    case '10Y':
      return subtractMonths(today, 120);
    case '20Y':
      return subtractMonths(today, 240);
    case '1990':
      return '1990-01-01';
    case 'ALL':
      return CHART_EARLIEST;
  }
}

/** Calendar days from {@code from} to {@code to} (negative when {@code to} is earlier). */
export function daysBetween(from: string, to: string): number {
  const [fy, fm, fd] = from.split('-').map(Number);
  const [ty, tm, td] = to.split('-').map(Number);
  return Math.round((Date.UTC(ty, tm - 1, td) - Date.UTC(fy, fm - 1, fd)) / 86_400_000);
}

// ---------- sources and sync ----------

const SOURCE_NAMES: Record<string, string> = {
  YAHOO: 'Yahoo 行情',
  MULTPL: 'multpl',
  SHILLER: 'Shiller',
  WPR: 'worldperatio',
  FACTSET: 'FactSet',
  FRED: 'FRED',
  MANUAL: '手动',
};
export const sourceName = (source: string) => SOURCE_NAMES[source] ?? source;

/** Calendar days without a new observation before a source is flagged; FactSet is weekly, Shiller monthly, the rest daily. */
const SOURCE_STALE_DAYS: Record<string, number> = { FACTSET: 14, FRED: 7, SHILLER: 45 };
const DEFAULT_STALE_DAYS = 5;

export function isMvSourceStale(source: MvSourceStatus, today: string): boolean {
  if (!source.latestObsDate) return source.lastStatus !== 'SKIPPED';
  return daysBetween(source.latestObsDate, today) > (SOURCE_STALE_DAYS[source.source] ?? DEFAULT_STALE_DAYS);
}

// ---------- multi-market ----------

/** PE now minus the PE a year earlier; null while less than a year of history has accumulated. */
export function peChangeOneYear(history: [string, number][]): number | null {
  if (history.length < 2) return null;
  const [latestDate, latest] = history[history.length - 1];
  const target = subtractMonths(latestDate, 12);
  for (let i = history.length - 2; i >= 0; i -= 1) {
    if (history[i][0] <= target) return latest - history[i][1];
  }
  return null;
}

// ---------- manual series ----------

export const MV_MANUAL_CODE_PATTERN = /^M_[A-Z0-9_]{1,38}$/;

export interface ManualPreset {
  code: string;
  name: string;
  unit: string;
  description: string;
}

export const MANUAL_PRESETS: ManualPreset[] = [
  {
    code: 'M_SPX_NET_MARGIN_FS',
    name: '标普 500 净利率（FactSet 口径）',
    unit: '%',
    description: 'FactSet 不定期发布，比 multpl 推导的净利率更及时',
  },
  {
    code: 'M_SPX_BUYBACK_YIELD',
    name: '标普 500 回购收益率',
    unit: '%',
    description: '用于计算股东总回报率（股息率 + 净回购率）',
  },
  { code: 'M_NDX_ROE', name: '纳指 100 ROE', unit: '%', description: '无免费来源，手动录入' },
  { code: 'M_NDX_NET_MARGIN', name: '纳指 100 净利率', unit: '%', description: '无免费来源，手动录入' },
  { code: 'M_NDX_FWD_PE', name: '纳指 100 远期 PE', unit: 'x', description: '无免费来源，手动录入' },
];
