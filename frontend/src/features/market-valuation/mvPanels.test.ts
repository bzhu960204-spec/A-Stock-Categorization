import { describe, expect, it } from 'vitest';
import type { MvCatalogEntry, MvSeriesResponse } from '../../api';
import { buildPanel, presetPanelFor, PROFIT_PANELS, VALUATION_PANELS } from './mvPanels';

const catalog = new Map<string, MvCatalogEntry>([
  ['SPX_CAPE_D', { code: 'SPX_CAPE_D', name: 'CAPE（日度）', unit: 'x' } as MvCatalogEntry],
  ['SPX_CAPE', { code: 'SPX_CAPE', name: 'CAPE', unit: 'x' } as MvCatalogEntry],
]);
const cape = VALUATION_PANELS.find(p => p.id === 'cape')!;

describe('buildPanel', () => {
  it('draws the mean / p90 lines and the σ band only from the window sample start to the last point', () => {
    const data: MvSeriesResponse = {
      series: {
        SPX_CAPE_D: [
          ['1990-01-02', 17],
          ['2026-11-20', 36],
        ],
        SPX_CAPE: [['1990-01-31', 17]],
      },
      stats: { SPX_CAPE_D: { n: 240, sampleStart: '2006-11-30', mean: 26, sd: 5, p10: 20, p50: 26, p90: 33 } },
    };
    const built = buildPanel(cape, data, catalog, false, '20Y');

    const band = built.series.find(s => s.key === 'band-width')!;
    expect(band.points.map(p => p[0])).toEqual(['2006-11-30', '2026-11-20']);
    expect(built.markLines.map(m => [m.label, m.from, m.to])).toEqual([
      ['均值 26.0', '2006-11-30', '2026-11-20'],
      ['p90 33.0', '2006-11-30', '2026-11-20'],
    ]);
  });

  it('starts at the first point when the sample begins before the shown range', () => {
    const data: MvSeriesResponse = {
      series: {
        SPX_CAPE_D: [
          ['2020-01-02', 30],
          ['2026-11-20', 36],
        ],
      },
      stats: { SPX_CAPE_D: { n: 240, sampleStart: '2006-11-30', mean: 26, sd: 5, p10: 20, p50: 26, p90: 33 } },
    };
    expect(buildPanel(cape, data, catalog, false, '20Y').markLines[0].from).toBe('2020-01-02');
  });

  it('leaves daily series out on long ranges and draws no overlay without statistics', () => {
    const data: MvSeriesResponse = {
      series: {
        SPX_CAPE_D: [['1990-01-02', 17]],
        SPX_CAPE: [
          ['1990-01-31', 17],
          ['2026-11-01', 36],
        ],
      },
    };
    const built = buildPanel(cape, data, catalog, true, '20Y');

    expect(built.series.map(s => s.key)).toEqual(['SPX_CAPE']);
    expect(built.markLines).toEqual([]);
  });

  it('names the ERP series after their formulas and keeps the zero line', () => {
    const erp = VALUATION_PANELS.find(p => p.id === 'erp')!;
    const data: MvSeriesResponse = {
      series: { ERP_REAL_D: [['2026-11-20', 0.4]], ERP_NOM_D: [['2026-11-20', -0.2]], ERP_FWD: [['2026-11-20', 1.6]] },
    };
    const built = buildPanel(erp, data, new Map(), false, '20Y');

    expect(built.series.map(s => s.name)).toEqual([
      '实际 ERP = 1/CAPE − 10 年 TIPS',
      '名义 ERP = 1/TTM PE − 10 年国债',
      '远期 ERP = 1/远期 PE − 10 年国债',
    ]);
    expect(built.markLines.map(m => m.value)).toEqual([0]);
  });

  it('skips optional series that are not in the catalog and series without points', () => {
    const margin = PROFIT_PANELS.find(p => p.id === 'margin')!;
    const data: MvSeriesResponse = {
      series: { SPX_NET_MARGIN: [['2026-06-30', 12.1]], SPX_ROE: [], M_SPX_NET_MARGIN_FS: [['2026-06-30', 13]] },
    };

    expect(buildPanel(margin, data, new Map(), false, '20Y').series.map(s => s.key)).toEqual(['SPX_NET_MARGIN']);
  });
});

describe('presetPanelFor', () => {
  it('finds the panel drawing a card code and leaves unknown codes to the custom panel', () => {
    expect(presetPanelFor('FS_FWD_PE', VALUATION_PANELS)).toBe('pe');
    expect(presetPanelFor('SPX_DY_D', VALUATION_PANELS)).toBeNull();
  });
});
