// Markdown snapshot for "复制给 AI" (split from mvUtils, V-F3).

import type { MvCard, MvCatalogEntry, MvDashboard, MvDecompositionRow, MvMarketRow, MvProfitItem } from '../../api';
import { DASH, formatMvValue, formatPercentile, formatSignedPercent, isSignedCode, signOf } from './mvFormat';
import { windowLabel } from './mvUtils';

// ---------- AI summary (design §6.8) ----------

const mdCell = (text: string) => text.replace(/\|/g, '\\|');

const CARD_NOTES: Record<string, string> = {
  SPX_CAPE_D: 'multpl 月度 + 日度外推',
  BUFFETT_D: 'Z.1 季度市值按 Wilshire 5000 外推 / GDP',
  SPX_PE_D: 'multpl TTM（报告口径）+ 日度外推',
  FS_FWD_PE: 'FactSet 每周，远期 12 个月',
  SPX_PS_D: 'multpl 季度 + 日度外推',
  SPX_DY_D: 'multpl + 日度外推',
  ERP_REAL_D: '1/CAPE − 10 年 TIPS 实际利率（主指标，越低越贵）',
  ERP_NOM_D: 'TTM 盈利收益率 − 10 年国债',
  ERP_FWD: '1/远期 PE − 10 年国债',
  TIPS10Y: 'FRED DFII10',
  RSP_SPY: '等权 / 市值加权',
};

function missingText(missing: 'NO_FRED_KEY' | 'NO_DATA'): string {
  return missing === 'NO_FRED_KEY' ? `${DASH}（未配置 FRED Key）` : `${DASH}（暂无数据）`;
}

const STALE_NOTE = '⚠️ 数据滞后';
const joinNotes = (...notes: (string | null | undefined | false)[]) => notes.filter(Boolean).join('；');

function cardRow(card: MvCard, catalog: Map<string, MvCatalogEntry>): string {
  const name = card.name || catalog.get(card.code)?.name || card.code;
  const unit = card.unit || catalog.get(card.code)?.unit || '';
  const missing = card.missing ?? (card.value == null ? 'NO_DATA' : null);
  if (missing) return `| ${mdCell(name)} | ${missingText(missing)} | ${DASH} | ${DASH} | ${DASH} | |`;
  const signed = isSignedCode(card.code);
  const value = `${formatMvValue(card.value, unit, signed)}${card.estimate ? '（估）' : ''}`;
  const prev = card.prev ? formatMvValue(card.prev.value, unit, signed) : DASH;
  const percentile = card.direction === 'NONE' ? DASH : formatPercentile(card.percentile);
  const note = joinNotes(CARD_NOTES[card.code], card.stale && STALE_NOTE);
  return `| ${mdCell(name)} | ${value} | ${card.date ?? DASH} | ${prev} | ${percentile} | ${mdCell(note)} |`;
}

function profitRow(item: MvProfitItem): string {
  const missing = item.missing ?? (item.value == null ? 'NO_DATA' : null);
  if (missing) return `| ${mdCell(item.name)} | ${missingText(missing)} | ${DASH} | ${DASH} | |`;
  const signed = isSignedCode(item.code);
  const prev = item.prev ? formatMvValue(item.prev.value, item.unit, signed) : DASH;
  const note = joinNotes(item.quarter && `对应 ${item.quarter}`, item.stale && STALE_NOTE);
  return `| ${mdCell(item.name)} | ${formatMvValue(item.value, item.unit, signed)} | ${item.date ?? DASH} | ${prev} | ${mdCell(note)} |`;
}

function temperatureLines(d: MvDashboard, units: Map<string, string>): string[] {
  const lines = [
    '',
    '## 估值温度分量',
    '| 分量 | 当前 | 数据日期 | 分位 | 样本起点 | 备注 |',
    '|---|---|---|---|---|---|',
  ];
  for (const c of d.temperature.components) {
    const value = formatMvValue(c.value, units.get(c.code) ?? '', c.key === 'ERP');
    const note = c.excluded
      ? joinNotes('不计入温度', c.excludedReason)
      : joinNotes(c.key === 'ERP' && '越低越贵，已取反', `n=${c.n}`);
    const percentile = c.excluded ? DASH : formatPercentile(c.percentile);
    lines.push(
      `| ${c.name} | ${value} | ${c.date ?? DASH} | ${percentile} | ${c.sampleStart ?? DASH} | ${mdCell(note)} |`,
    );
  }
  return lines;
}

function limitationLines(d: MvDashboard, markets: MvMarketRow[]): string[] {
  const lines = [
    '## 口径与局限',
    '- worldperatio / multpl / FactSet 的 PE 口径不同，不可直接比较数值。',
    '- 巴菲特指标的日度值由 Z.1 季度市值按 Wilshire 5000 外推。',
  ];
  const fundamentalsDate = d.profitability.netMargin.date ?? d.profitability.roe.date;
  lines.push(
    fundamentalsDate
      ? `- 净利率与 ROE 基于 multpl 每股销售额 / 净资产，最新只到 ${fundamentalsDate.slice(0, 7)}。`
      : '- 净利率与 ROE 基于 multpl 每股销售额 / 净资产，当前暂无数据。',
  );
  if (markets.some(m => m.scopeNote))
    lines.push('- 中国 / 中国香港 / 日本为市场级口径（MSCI / ETF 代理），并非沪深 300 / 恒生 / 日经 225 本身。');
  if (d.cards.some(c => c.stale) || Object.values(d.profitability).some(p => p.stale))
    lines.push('- 标 ⚠️ 的数据已滞后，不是最新值。');
  if (!d.fredConfigured) lines.push('- 未配置 FRED Key：巴菲特指标、实际 ERP、利润 / GDP 等依赖 FRED 的指标缺失。');
  return lines;
}

/** The Markdown snapshot copied to the clipboard / downloaded for pasting into an AI chat. */
export function buildAiSummary(
  dashboard: MvDashboard,
  markets: MvMarketRow[],
  decomposition: MvDecompositionRow[],
  catalog: MvCatalogEntry[] = [],
): string {
  const byCode = new Map(catalog.map(c => [c.code, c]));
  const units = new Map<string, string>([
    ...catalog.map(c => [c.code, c.unit] as const),
    ...dashboard.cards.map(c => [c.code, c.unit] as const),
  ]);
  const windowText = windowLabel(dashboard.window);
  const { temperature, quadrant } = dashboard;
  const temp =
    temperature.value == null
      ? `估值温度：样本不足，暂无法计算（分位窗口 ${windowText}）`
      : temperature.conclusive
        ? `估值温度：${Math.round(temperature.value)} / 100（${temperature.level ?? DASH}；分位窗口 ${windowText}）`
        : `估值温度：仅 ${temperature.used}/${temperature.total} 个分量有效，参考值 ${Math.round(temperature.value)} / 100，不足以下结论（分位窗口 ${windowText}）`;

  const section = (title: string, group: MvCard['group']) => [
    '',
    `## ${title}`,
    `| 指标 | 当前 | 数据日期 | 1 个月前 | ${windowText}分位 | 备注 |`,
    '|---|---|---|---|---|---|',
    ...dashboard.cards.filter(c => c.group === group).map(c => cardRow(c, byCode)),
  ];

  const p = dashboard.profitability;
  const lines: string[] = [
    `# 美股估值与盈利快照（数据截至 ${dashboard.asOf ?? DASH}）`,
    '',
    `> ${temp}${quadrant ? `｜象限：${quadrant.text}` : ''}`,
    ...(temperature.warnings ?? []).map(w => `> ⚠️ ${w}`),
    '> 说明：带“估”的为按最新价格外推的日度估算；分位 = 当前值在窗口内历史数据中的百分位。',
    ...temperatureLines(dashboard, units),
    ...section('绝对估值（标普 500）', 'ABSOLUTE'),
    ...section('相对估值', 'RELATIVE'),
    ...section('结构与情绪', 'STRUCTURE'),
    '',
    '## 盈利能力',
    '| 指标 | 当前 | 数据日期 | 上期 | 备注 |',
    '|---|---|---|---|---|',
    ...[p.epsYoy, p.fsEpsGrowthQ, p.fsEpsGrowthNextYear, p.fsFwdEpsChg13w, p.netMargin, p.roe, p.profitGdp].map(
      profitRow,
    ),
    '',
    '## 多市场 PE（相对 10 年均值）',
  ];

  if (markets.length === 0) {
    lines.push(`${DASH}（暂无数据）`);
  } else {
    lines.push('| 市场 | PE | 10 年均值 | z | 标签 | 口径 |', '|---|---|---|---|---|---|');
    for (const m of markets) {
      const w = m.windows['10Y'];
      const z = w?.z == null ? DASH : `${signOf(w.z, 2, true)}${Math.abs(w.z).toFixed(2)}`;
      lines.push(
        `| ${m.name} | ${formatMvValue(m.pe, 'x')} | ${formatMvValue(w?.avg, 'x')} | ${z} | ${w?.label ?? DASH} | ${m.scopeNote ?? 'ETF 口径 TTM PE'} |`,
      );
    }
  }

  lines.push('', '## 回报拆解（TTM 口径）');
  if (decomposition.length === 0) {
    lines.push(`${DASH}（暂无数据）`);
  } else {
    lines.push('| 期限 | 总回报 | 盈利贡献 | 估值贡献 |', '|---|---|---|---|');
    for (const r of decomposition) {
      const t = r.ttm;
      lines.push(
        `| ${r.horizon} | ${formatSignedPercent(t?.total)} | ${formatSignedPercent(t?.earnings)} | ${formatSignedPercent(t?.valuation)} |`,
      );
    }
  }

  lines.push(
    '',
    ...limitationLines(dashboard, markets),
    '',
    '## 请你分析',
    '1. 从价值投资角度，当前美股整体估值处于什么位置？主要由哪些指标驱动？',
    '2. 盈利增长能否消化当前估值？需要关注哪些风险信号？',
    '3. 与中国、中国香港、日本市场相比，美股的相对吸引力如何？',
  );
  return `${lines.join('\n')}\n`;
}

export const aiSummaryFileName = (date: string) => `美股估值摘要-${date}.md`;
