import { describe, expect, it } from 'vitest';
import type { LiquidityCard, LiquidityDashboard, QeRadarView } from '../../api';
import { buildConclusion } from './conclusion';
import { liquidityInfo } from './indicatorDocs';

const card = (
  code: string,
  status: LiquidityCard['status'],
  value: number,
  extra: Partial<LiquidityCard> = {},
): LiquidityCard => ({
  code,
  name: code,
  unit: 'bp',
  row: 1,
  latest: { date: '2026-11-25', value },
  prev: null,
  change: null,
  changeBasis: null,
  status,
  prevStatus: 'NONE',
  rule: null,
  spark: [],
  needsFredKey: false,
  freshness: null,
  frequency: 'DAILY',
  sources: [],
  description: null,
  ...extra,
});

const dashboard = (overallStatus: LiquidityDashboard['overallStatus'], cards: LiquidityCard[]): LiquidityDashboard => ({
  asOf: '2026-11-25',
  overallStatus,
  cards,
  sources: [],
  fredConfigured: true,
  syncRunning: false,
  observationCount: 1,
});

const radar: Pick<QeRadarView, 'stage' | 'likelihood' | 'unreadAlerts'> = {
  stage: { level: 1, name: '中性', triggers: [], since: '2026-09-09', announced: null },
  likelihood: { level: 'HIGH', reasons: [] },
  unreadAlerts: 0,
};

describe('buildConclusion', () => {
  it('merges the funding verdict with the radar stage and lists red drivers before yellow ones', () => {
    const d = dashboard('RED', [
      card('LIQ_RATIO', 'YELLOW', 11.36, { unit: '%' }),
      card('SOFR_IORB', 'RED', 5, { name: 'SOFR − IORB' }),
      card('SOFR99_IORB', 'RED', 13, { name: 'SOFR 99 分位 − IORB' }),
    ]);

    const c = buildConclusion(d, radar);

    expect(c.verdict).toBe('资金面紧张（回购梗阻）');
    expect(c.radar).toBe('放水阶段 L1 中性（自 2026-09-09） · 升级可能性 高');
    expect(c.drivers.map(x => x.text)).toEqual([
      'SOFR − IORB +5.0 bp（红）',
      'SOFR 99 分位 − IORB +13.0 bp（红）',
      '准备金比例 11.36%（黄）',
    ]);
  });

  it('reports light changes first, then large amount moves, and spells out a move from zero', () => {
    const d = dashboard('YELLOW', [
      card('SRF_AMT', 'YELLOW', 23.15, {
        unit: 'bn',
        prev: { date: '2026-11-20', value: 0.001 },
        change: 23.149,
        prevStatus: 'GREEN',
      }),
      card('TGA', 'NONE', 923.6, { unit: 'bn', prev: { date: '2026-11-18', value: 892.3 }, change: 31.3 }),
      card('RESERVES', 'NONE', 2963.7, { unit: 'bn', prev: { date: '2026-11-18', value: 2979.7 }, change: -16 }),
      card('ONRRP_AMT', 'RED', 0.35, {
        unit: 'bn',
        prev: { date: '2026-11-20', value: 0.4 },
        change: -0.05,
        prevStatus: 'RED',
      }),
    ]);

    expect(buildConclusion(d, null).changes.map(x => x.text)).toEqual([
      'SRF 用量 绿 → 黄',
      'TGA +31.3 十亿美元',
      'SRF 用量 0.00 → 23.1 十亿美元',
      '准备金 −16.0 十亿美元',
    ]);
    expect(buildConclusion(d, null).radar).toBeNull();
  });

  it('has no drivers on a calm day', () => {
    const c = buildConclusion(dashboard('GREEN', [card('SOFR_IORB', 'GREEN', -4)]), radar);
    expect(c.verdict).toBe('资金面正常');
    expect(c.drivers).toEqual([]);
  });
});

describe('liquidityInfo', () => {
  it('explains the threshold, the sources and why spread cards trail the NY Fed source date', () => {
    const info = liquidityInfo(
      card('SOFR_IORB', 'RED', 5, {
        sources: ['NYFED', 'FRED'],
        freshness: { lagDays: 3, maxLagDays: 5, stale: false },
        rule: { code: 'SOFR_IORB', direction: 'HIGHER_IS_WORSE', yellow: -2, red: 0, enabled: true },
      }),
    );

    expect(info.direction).toBe('越高越接近红灯：≥ −2.0 bp 为黄，≥ 0.0 bp 为红。');
    expect(info.details).toContain('数据源：纽约联储 + FRED');
    expect(info.details?.join()).toContain('次一工作日');
    expect(info.details).toContain('正常滞后 ≤ 5 天，超过即标 ⚠');
  });
});
