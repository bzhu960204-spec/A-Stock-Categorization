import type { LiquidityStatus, LiquidityThresholdRule, LiquidityWeeklyReport, LiquiditySourceStatus } from '../../api';
import { addDays, subtractMonths } from '../../shared/utils/date';
import { formatChange, formatValue } from '../../shared/utils/macroFormat';
import { stageLabel, stageStrip } from './qeRadar/qeRadarUtils';

// Re-exported so the liquidity module keeps one import site; the implementations are shared (V-F1).
export { addDays, subtractMonths, todayIso, toIsoDate } from '../../shared/utils/date';
export { downloadTextFile } from '../../shared/utils/download';
export { formatAxisValue, formatChange, formatValue } from '../../shared/utils/macroFormat';
export { assignAxes, MAX_CUSTOM_SERIES } from '../../shared/charts/customSeries';
export { describeProgress, elapsedText, isOrphanedRun } from '../../shared/utils/syncRun';
export { parseObservationLines, type ParsedObservations } from '../../shared/utils/observations';

// ---------- status ----------

export const STATUS_EMOJI: Record<LiquidityStatus, string> = { RED: '🔴', YELLOW: '🟡', GREEN: '🟢', NONE: '⚪' };
export const STATUS_LABEL: Record<LiquidityStatus, string> = { RED: '红', YELLOW: '黄', GREEN: '绿', NONE: '仅观察' };

/** Same rule as the backend (design §3.4): thresholds are inclusive; disabled rules or missing values are "observe only". */
export function evaluateStatus(
  rule: Pick<LiquidityThresholdRule, 'direction' | 'yellow' | 'red' | 'enabled'> | null | undefined,
  value: number | null | undefined,
): LiquidityStatus {
  if (!rule || !rule.enabled || value == null) return 'NONE';
  if (rule.direction === 'HIGHER_IS_WORSE') {
    if (value >= rule.red) return 'RED';
    if (value >= rule.yellow) return 'YELLOW';
  } else {
    if (value <= rule.red) return 'RED';
    if (value <= rule.yellow) return 'YELLOW';
  }
  return 'GREEN';
}

// ---------- number formatting ----------

// ---------- dates and ranges ----------

export type RangePreset = '1M' | '3M' | '6M' | '1Y' | '3Y' | 'ALL';
export const RANGE_PRESETS: { id: RangePreset; label: string }[] = [
  { id: '1M', label: '1M' },
  { id: '3M', label: '3M' },
  { id: '6M', label: '6M' },
  { id: '1Y', label: '1Y' },
  { id: '3Y', label: '3Y' },
  { id: 'ALL', label: '全部' },
];
export const HISTORY_START = '2018-04-01';

/** The trend page's range as kept in `?range=` (L-F2): a preset id, or "from~to" for a custom range. */
export type TrendRange = { preset: RangePreset } | { preset: 'CUSTOM'; from: string; to: string };

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

export function parseTrendRange(value: string | null): TrendRange {
  const preset = RANGE_PRESETS.find(p => p.id === value);
  if (preset) return { preset: preset.id };
  const [from, to] = (value ?? '').split('~');
  if (from && to && ISO_DATE.test(from) && ISO_DATE.test(to)) return { preset: 'CUSTOM', from, to };
  return { preset: '1Y' };
}

/** The default (1Y) is left out of the URL. */
export function trendRangeParam(range: TrendRange): string | null {
  if (range.preset === 'CUSTOM') return `${range.from}~${range.to}`;
  return range.preset === '1Y' ? null : range.preset;
}

/** Start date of a preset range ending at {@code today}; "ALL" starts at the history start. */
export function rangeStart(preset: RangePreset, today: string): string {
  switch (preset) {
    case '1M':
      return subtractMonths(today, 1);
    case '3M':
      return subtractMonths(today, 3);
    case '6M':
      return subtractMonths(today, 6);
    case '1Y':
      return subtractMonths(today, 12);
    case '3Y':
      return subtractMonths(today, 36);
    case 'ALL':
      return HISTORY_START;
  }
}

/** Mon-Fri days from {@code from} (exclusive) to {@code to} (inclusive); 0 when {@code to} is not later. */
export function businessDaysBetween(from: string, to: string): number {
  let count = 0;
  for (let d = addDays(from, 1); d <= to; d = addDays(d, 1)) {
    const [y, m, day] = d.split('-').map(Number);
    const dow = new Date(Date.UTC(y, m - 1, day)).getUTCDay();
    if (dow !== 0 && dow !== 6) count += 1;
  }
  return count;
}

/** A source whose newest observation is more than 3 business days old is stale; a skipped source (no key) is not. */
export function isSourceStale(source: LiquiditySourceStatus, today: string): boolean {
  if (!source.latestObsDate) return source.lastStatus !== 'SKIPPED';
  return businessDaysBetween(source.latestObsDate, today) > 3;
}

// ---------- overview conclusion ----------

/** The five indicators that make up the overall status (same list as the backend). */
export const OVERALL_CODES = ['SOFR_IORB', 'TGCR_IORB', 'SOFR99_IORB', 'LIQ_RATIO', 'SRF_AMT'] as const;

// ---------- custom chart panel ----------

const LIQ_SOURCE_NAMES: Record<string, string> = {
  NYFED: '纽约联储',
  TREASURY: '财政部',
  FRED: 'FRED',
  FEDTEXT: '联储文本',
};
export const liqSourceName = (source: string) => LIQ_SOURCE_NAMES[source] ?? source;

// ---------- manual observations input ----------

export const MANUAL_CODE_PATTERN = /^(M|CDS)_[A-Z0-9_]{1,36}$/;

// ---------- weekly report markdown ----------

const mdCell = (text: string) => text.replace(/\|/g, '\\|');

export function weeklyFileName(weekEnd: string): string {
  return `美元环流周报-${weekEnd}.md`;
}

export function buildWeeklyMarkdown(report: LiquidityWeeklyReport, commentary: string | null | undefined): string {
  const lines: string[] = [];
  lines.push(`# 美元环流周报 ${report.weekStart} ~ ${report.weekEnd}`);
  lines.push('');
  lines.push(
    `> 综合状态：${STATUS_EMOJI[report.overallStatus]} ${STATUS_LABEL[report.overallStatus]} ｜ 数据截至 ${report.dataAsOf ?? '—'}`,
  );
  lines.push('');
  lines.push('| 指标 | 本周 | 上周 | 变化 | 状态 |');
  lines.push('|---|---|---|---|---|');
  for (const r of report.rows) {
    const label = r.note ? `${r.label}（${r.note}）` : r.label;
    const status = r.status === 'NONE' ? '' : STATUS_EMOJI[r.status];
    lines.push(
      `| ${mdCell(label)} | ${formatValue(r.current, r.unit)} | ${formatValue(r.previous, r.unit)} | ${formatChange(r.change, r.unit)} | ${status} |`,
    );
  }
  lines.push('');
  lines.push('## 观察要点');
  for (const o of report.observations) lines.push(`- ${o}`);
  if (report.radar && report.radar.history.length > 0) {
    lines.push('');
    lines.push('## 放水阶段（近一年）');
    for (const p of stageStrip(report.radar.history, report.radar.asOf))
      lines.push(`- ${p.from} ~ ${p.to}：${stageLabel(p.level)}`);
  }
  const note = commentary?.trim();
  if (note) {
    lines.push('');
    lines.push('## 我的点评');
    lines.push(note);
  }
  return `${lines.join('\n')}\n`;
}
