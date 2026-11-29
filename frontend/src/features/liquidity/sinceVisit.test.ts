import { describe, expect, it } from 'vitest';
import type { LiquidityCard, LiquidityDashboard, QeRadarView } from '../../api';
import { diffSinceVisit, takeSnapshot } from './sinceVisit';

const card = (code: string, status: LiquidityCard['status'], value: number, unit = 'bp'): LiquidityCard => ({
  code,
  name: code,
  unit,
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

const radar = (
  level: number,
  likelihood: QeRadarView['likelihood']['level'],
): Pick<QeRadarView, 'stage' | 'likelihood'> => ({
  stage: { level, name: '', triggers: [], since: null, announced: null },
  likelihood: { level: likelihood, reasons: [] },
});

describe('diffSinceVisit', () => {
  const before = takeSnapshot(
    dashboard('GREEN', [
      card('LIQ_RATIO', 'GREEN', 12.1, '%'),
      card('TGA', 'NONE', 850, 'bn'),
      card('RESERVES', 'NONE', 2960, 'bn'),
    ]),
    radar(1, 'LOW'),
    '2026-11-20T21:00:00Z',
  );

  it('lists the radar, the verdict, light changes and large amount moves, most important first', () => {
    const now = dashboard('YELLOW', [
      card('LIQ_RATIO', 'YELLOW', 11.4, '%'),
      card('TGA', 'NONE', 902, 'bn'),
      card('RESERVES', 'NONE', 2955, 'bn'),
    ]);
    expect(diffSinceVisit(before, now, radar(2, 'MEDIUM')).map(i => i.text)).toEqual([
      '放水阶段 L1 中性 → L2 技术性扩表',
      '升级可能性 低 → 中',
      '综合状态 绿 → 黄',
      '准备金比例 绿 → 黄',
      'TGA +52.0 十亿美元',
    ]);
  });

  it('is empty when nothing moved enough', () => {
    const now = dashboard('GREEN', [
      card('LIQ_RATIO', 'GREEN', 12.0, '%'),
      card('TGA', 'NONE', 855, 'bn'),
      card('RESERVES', 'NONE', 2960, 'bn'),
    ]);
    expect(diffSinceVisit(before, now, radar(1, 'LOW'))).toEqual([]);
  });
});
