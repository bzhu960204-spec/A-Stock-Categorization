import type { MvDashboard, MvSignal, MvTemperatureComponent } from '../../api';
import { formatLag, signPrefix } from '../../shared/utils/macroFormat';

/** One bullet under the thermometer (V-U1): warn = against the market / data problem, good = in its favour. */
export interface Highlight {
  tone: 'warn' | 'good' | 'info';
  text: string;
}

/** A thermometer move smaller than this in a month is "roughly unchanged". */
const NOTABLE_MOVE = 5;
const MAX_STALE_NAMES = 3;
const SIGNAL_TONE: Record<MvSignal['tone'], Highlight['tone']> = { WARN: 'warn', GOOD: 'good', INFO: 'info' };

const round = (v: number) => Math.round(v);
const usable = (c: MvTemperatureComponent): c is MvTemperatureComponent & { percentile: number } =>
  !c.excluded && c.percentile != null;

/** The most and least expensive usable components. */
function contributors(components: MvTemperatureComponent[]): Highlight | null {
  const used = components.filter(usable).sort((a, b) => b.percentile - a.percentile);
  if (used.length === 0) return null;
  const top = used[0];
  const bottom = used[used.length - 1];
  const text =
    used.length > 1 && top.percentile - bottom.percentile >= 10
      ? `最贵的分量：${top.name}（分位 ${round(top.percentile)}%）；最便宜：${bottom.name}（${round(bottom.percentile)}%）`
      : `各分量分位接近，最高为 ${top.name}（${round(top.percentile)}%）`;
  return { tone: 'info', text };
}

/** Thermometer now vs one month ago, naming the component whose percentile moved most. */
function monthChange(d: MvDashboard): Highlight | null {
  const prev = d.temperaturePrev;
  const now = d.temperature.value;
  if (!prev || prev.value == null || now == null) return null;
  const delta = now - prev.value;
  const head = `较 1 个月前（${prev.date}）${signPrefix(delta, 0)}${Math.abs(round(delta))}（${round(prev.value)} → ${round(now)}）`;
  if (Math.abs(delta) < 1) return { tone: 'info', text: `${head}，基本持平` };

  const usedNow = d.temperature.components.filter(usable);
  let driver: { name: string; from: number; to: number } | null = null;
  for (const c of usedNow) {
    const before = prev.percentiles[c.key];
    if (before == null) continue;
    if (!driver || Math.abs(c.percentile - before) > Math.abs(driver.to - driver.from))
      driver = { name: c.name, from: before, to: c.percentile };
  }
  // A component that only became usable (or stopped being usable) changes the average more than any single move.
  const added = usedNow.filter(c => prev.percentiles[c.key] == null);
  const dropped = d.temperature.components.filter(c => !usable(c) && prev.percentiles[c.key] != null);
  const parts = [head];
  if (added.length > 0)
    parts.push(`本月新计入 ${added.map(c => `${c.name}（分位 ${round(c.percentile)}%）`).join('、')}`);
  if (dropped.length > 0) parts.push(`${dropped.map(c => c.name).join('、')} 本月不再计入`);
  if (driver && Math.abs(driver.to - driver.from) >= 1)
    parts.push(
      `${added.length + dropped.length > 0 ? '其余' : '主要'}来自 ${driver.name} 分位 ${round(driver.from)}% → ${round(driver.to)}%`,
    );
  if (prev.level && d.temperature.level && prev.level !== d.temperature.level)
    parts.push(`档位 ${prev.level} → ${d.temperature.level}`);
  const tone = delta >= NOTABLE_MOVE ? 'warn' : delta <= -NOTABLE_MOVE ? 'good' : 'info';
  return { tone, text: parts.join('，') };
}

/** Cards whose data is older than their normal publication lag. */
function staleness(d: MvDashboard): Highlight | null {
  const items = [...d.cards, ...Object.values(d.profitability)]
    .filter(c => c.freshness?.stale)
    .sort((a, b) => (b.freshness?.lagDays ?? 0) - (a.freshness?.lagDays ?? 0));
  if (items.length === 0) return null;
  const names = items.slice(0, MAX_STALE_NAMES).map(c => `${c.name} ${formatLag(c.freshness!)}`);
  const more = items.length > MAX_STALE_NAMES ? ` 等 ${items.length} 项` : '';
  return { tone: 'warn', text: `数据滞后：${names.join('、')}${more}` };
}

/** Three to five takeaways: contributors, the month's move, stale data, then the rule-based signals. */
export function buildHighlights(d: MvDashboard): Highlight[] {
  const out: Highlight[] = [];
  for (const h of [contributors(d.temperature.components), monthChange(d), staleness(d)]) if (h) out.push(h);
  for (const s of d.signals ?? []) out.push({ tone: SIGNAL_TONE[s.tone], text: s.text });
  return out;
}
