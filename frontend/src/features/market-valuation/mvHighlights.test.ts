import { describe, expect, it } from 'vitest';
import type { MvDashboard, MvTemperatureComponent } from '../../api';
import { buildHighlights } from './mvHighlights';

const component = (
  key: MvTemperatureComponent['key'],
  name: string,
  percentile: number | null,
): MvTemperatureComponent => ({
  key,
  name,
  code: key,
  value: 1,
  date: '2026-11-27',
  percentile,
  sampleStart: '2006-11-30',
  n: 240,
  excluded: percentile == null,
  excludedReason: percentile == null ? '无数据' : null,
});

function dashboard(over: Partial<MvDashboard> = {}): MvDashboard {
  return {
    asOf: '2026-11-27',
    window: '20Y',
    temperature: {
      value: 84.5,
      level: '昂贵',
      used: 3,
      total: 4,
      conclusive: true,
      warnings: [],
      components: [
        component('CAPE', '席勒 CAPE', 98),
        component('FWD_PE', '远期 PE', 45),
        component('BUFFETT', '巴菲特指标', 100),
        component('PS', '市销率', null),
      ],
    },
    temperaturePrev: {
      date: '2026-10-28',
      value: 99.8,
      level: '历史极端',
      conclusive: true,
      percentiles: { CAPE: 99, FWD_PE: 99.5, BUFFETT: 100 },
    },
    cards: [],
    profitability: {} as MvDashboard['profitability'],
    quadrant: null,
    signals: [],
    sources: [],
    fredConfigured: true,
    syncRunning: false,
    hasData: true,
    ...over,
  };
}

describe('buildHighlights', () => {
  it('names the extreme components and the component behind the monthly move', () => {
    const texts = buildHighlights(dashboard()).map(h => h.text);

    expect(texts[0]).toBe('最贵的分量：巴菲特指标（分位 100%）；最便宜：远期 PE（45%）');
    expect(texts[1]).toBe(
      '较 1 个月前（2026-10-28）−15（100 → 85），主要来自 远期 PE 分位 100% → 45%，档位 历史极端 → 昂贵',
    );
  });

  it('marks a cheaper month as good, lists stale data and appends the rule-based signals', () => {
    const stale = {
      code: 'FS_FWD_EPS_CHG_13W',
      name: '远期 EPS 13 周修正',
      freshness: { lagDays: 792, maxLagDays: 15, stale: true },
    } as unknown as MvDashboard['profitability']['fsFwdEpsChg13w'];
    const highlights = buildHighlights(
      dashboard({
        profitability: { fsFwdEpsChg13w: stale } as MvDashboard['profitability'],
        signals: [{ tone: 'WARN', text: 'ERP < 0' }],
      }),
    );

    expect(highlights[1].tone).toBe('good');
    expect(highlights[2]).toEqual({ tone: 'warn', text: '数据滞后：远期 EPS 13 周修正 滞后 792 天（正常 ≤ 15 天）' });
    expect(highlights[3]).toEqual({ tone: 'warn', text: 'ERP < 0' });
  });

  it('skips the monthly line without a reading a month ago', () => {
    expect(
      buildHighlights(dashboard({ temperaturePrev: null }))
        .map(h => h.text)
        .join(),
    ).not.toContain('较 1 个月前');
  });

  it('says when a component joined the average, since that moves it more than any single percentile', () => {
    const prev = {
      date: '2026-10-28',
      value: 99.8,
      level: '历史极端',
      conclusive: true,
      percentiles: { CAPE: 99, BUFFETT: 100 },
    };

    expect(buildHighlights(dashboard({ temperaturePrev: prev }))[1].text).toBe(
      '较 1 个月前（2026-10-28）−15（100 → 85），本月新计入 远期 PE（分位 45%），其余来自 席勒 CAPE 分位 99% → 98%，档位 历史极端 → 昂贵',
    );
  });
});
