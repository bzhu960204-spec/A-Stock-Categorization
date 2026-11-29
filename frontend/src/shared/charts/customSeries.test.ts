import { describe, expect, it } from 'vitest';
import { buildCustomChart, pctFromStart, wouldAddThirdUnit, zScore, type CustomCatalogEntry } from './customSeries';

const catalog = new Map<string, CustomCatalogEntry>([
  ['SOFR_P99', { code: 'SOFR_P99', name: 'SOFR p99', unit: '%' }],
  ['SOFR99_IORB', { code: 'SOFR99_IORB', name: 'SOFR99−IORB', unit: 'bp' }],
  ['TGA', { code: 'TGA', name: 'TGA', unit: 'bn' }],
]);
const data: Record<string, [string, number][]> = {
  SOFR_P99: [
    ['2026-11-18', 4],
    ['2026-11-19', 5],
  ],
  SOFR99_IORB: [
    ['2026-11-18', -2],
    ['2026-11-19', 8],
  ],
  TGA: [
    ['2026-11-18', 800],
    ['2026-11-19', 900],
  ],
};

describe('buildCustomChart', () => {
  it('assigns raw series to axes by unit and refuses a third unit', () => {
    const chart = buildCustomChart(['SOFR_P99', 'SOFR99_IORB'], data, catalog, 'raw')!;
    expect(chart.series.map(s => s.axis)).toEqual([0, 1]);
    expect(buildCustomChart(['SOFR_P99', 'SOFR99_IORB', 'TGA'], data, catalog, 'raw')).toBeNull();
  });

  it('puts any number of units on one axis in z-score mode', () => {
    const chart = buildCustomChart(['SOFR_P99', 'SOFR99_IORB', 'TGA'], data, catalog, 'z')!;
    expect(chart.series.map(s => [s.unit, s.axis])).toEqual([
      ['σ', 0],
      ['σ', 0],
      ['σ', 0],
    ]);
    expect(chart.skipped).toEqual([]);
  });

  it('skips series whose first value is not positive in % change mode', () => {
    const chart = buildCustomChart(['SOFR_P99', 'SOFR99_IORB', 'TGA'], data, catalog, 'pct')!;
    expect(chart.series.map(s => s.key)).toEqual(['SOFR_P99', 'TGA']);
    expect(chart.series[0].points).toEqual([
      ['2026-11-18', 0],
      ['2026-11-19', 25],
    ]);
    expect(chart.skipped).toEqual(['SOFR99_IORB']);
  });
});

describe('transforms', () => {
  it('z-scores with the sample standard deviation and gives up on a flat series', () => {
    expect(
      zScore([
        ['a', 1],
        ['b', 3],
      ]),
    ).toEqual([
      ['a', -0.707],
      ['b', 0.707],
    ]);
    expect(
      zScore([
        ['a', 2],
        ['b', 2],
      ]),
    ).toBeNull();
    expect(
      pctFromStart([
        ['a', 0],
        ['b', 1],
      ]),
    ).toBeNull();
  });

  it('only flags a unit that would become the third one', () => {
    expect(wouldAddThirdUnit('bn', ['%', 'bp'])).toBe(true);
    expect(wouldAddThirdUnit('%', ['%', 'bp'])).toBe(false);
    expect(wouldAddThirdUnit('bn', ['%', '%'])).toBe(false);
  });
});
