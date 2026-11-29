import { describe, expect, it } from 'vitest';
import type { QeBacktestEpisode, QeReplayLead } from '../../../api';
import {
  categoryInfo,
  formatBacktestLikelihood,
  formatBacktestStage,
  formatLeadDays,
  LIKELIHOOD_LABEL,
  sortLeads,
  splitByHits,
  STAGE_INFO,
  stageLabel,
  stageStepPoints,
  stageStrip,
} from './qeRadarUtils';

describe('stageStrip', () => {
  it('stretches each run to the next one and the last to the end, sized by its share of the span', () => {
    const parts = stageStrip(
      [
        { from: '2026-01-01', to: '2026-01-07', level: 2 },
        { from: '2026-01-11', to: '2026-01-18', level: 1 },
      ],
      '2026-01-21',
    );
    expect(parts.map(p => [p.level, p.to, Math.round(p.pct)])).toEqual([
      [2, '2026-01-07', 50],
      [1, '2026-01-21', 50],
    ]);
    expect(stageStrip([], '2026-01-21')).toEqual([]);
  });
});

const backtest = (over: Partial<QeBacktestEpisode>): QeBacktestEpisode => ({
  id: 'X',
  name: 'X',
  type: 'QE',
  expectedLikelihood: 'HIGH',
  maxLikelihood: 'HIGH',
  firstHit: '2020-02-27',
  leadDays: 17,
  likelihoodHit: true,
  expectedStage: 4,
  maxStage: 4,
  stageHit: true,
  ...over,
});

describe('back-test wording', () => {
  it('says how early the expected likelihood was reached, or what it should have been', () => {
    expect(formatBacktestLikelihood(backtest({}))).toBe('高（提前 17 天达到“高”）');
    expect(formatBacktestLikelihood(backtest({ maxLikelihood: 'LOW', leadDays: null, likelihoodHit: false }))).toBe(
      '低（应达“高”）',
    );
    expect(formatBacktestLikelihood(backtest({ maxLikelihood: null }))).toBe('无数据');
  });

  it('spells out that a non-QE episode must stay below L4', () => {
    expect(formatBacktestStage(backtest({}))).toBe('L4（预期 L4）');
    expect(formatBacktestStage(backtest({ expectedStage: 3, maxStage: 3 }))).toBe('L3（预期 L3 及以上，且不到 L4）');
    expect(formatBacktestStage(backtest({ maxStage: null }))).toBe('无数据');
  });
});

const lead = (code: string, leadDaysYellow: number | null, leadDaysRed: number | null): QeReplayLead => ({
  code,
  name: code,
  firstYellow: null,
  firstRed: null,
  leadDaysYellow,
  leadDaysRed,
});

describe('stage and wording tables', () => {
  it('covers L0 to L4 with names in order and plain-language text', () => {
    expect(STAGE_INFO.map(s => s.name)).toEqual(['收水（QT）', '中性', '技术性扩表', '紧急注入', 'QE']);
    expect(STAGE_INFO.every((s, i) => s.level === i && s.plain.length > 0)).toBe(true);
    expect(stageLabel(2)).toBe('L2 技术性扩表');
    expect(stageLabel(9, '未知')).toBe('L9 未知');
  });

  it('maps likelihood to the radar wording', () => {
    expect(LIKELIHOOD_LABEL).toEqual({ LOW: '低', MEDIUM: '中', HIGH: '高' });
  });

  it('keeps unknown text categories readable', () => {
    expect(categoryInfo('RMP')).toEqual({ label: '储备管理购买', level: 2 });
    expect(categoryInfo('NEW_RULE')).toEqual({ label: 'NEW_RULE', level: null });
  });
});

describe('replay leads', () => {
  it('sorts by weak-signal lead time, then strong-signal lead time, with never-fired indicators last', () => {
    const sorted = sortLeads([lead('A', null, null), lead('B', 30, 5), lead('C', 165, 67), lead('D', 30, 20)]);
    expect(sorted.map(l => l.code)).toEqual(['C', 'D', 'B', 'A']);
  });

  it('does not mutate its input and formats the day counts', () => {
    const input = [lead('A', 1, null), lead('B', 9, null)];
    sortLeads(input);
    expect(input.map(l => l.code)).toEqual(['A', 'B']);
    expect([formatLeadDays(165), formatLeadDays(0), formatLeadDays(null)]).toEqual(['165 天', '当天', '—']);
  });
});

describe('stageStepPoints', () => {
  it('emits both ends of each segment and a single point for a one-day segment', () => {
    expect(
      stageStepPoints([
        { from: '2020-01-01', to: '2020-02-05', level: 1, triggers: [] },
        { from: '2020-02-12', to: '2020-02-12', level: 3, triggers: [] },
      ]),
    ).toEqual([
      ['2020-01-01', 1],
      ['2020-02-05', 1],
      ['2020-02-12', 3],
    ]);
  });
});

describe('splitByHits', () => {
  it('marks the matched sentences and keeps the rest of the body in order', () => {
    const body = 'Intro. The Desk will purchase Treasury bills. Outro.';
    expect(splitByHits(body, ['The Desk will purchase Treasury bills.'])).toEqual([
      { text: 'Intro. ', hit: false },
      { text: 'The Desk will purchase Treasury bills.', hit: true },
      { text: ' Outro.', hit: false },
    ]);
  });

  it('ignores sentences that are not in the body or overlap an earlier one', () => {
    expect(splitByHits('abc def', ['xyz'])).toEqual([{ text: 'abc def', hit: false }]);
    expect(splitByHits('abc def', ['abc de', 'c def'])).toEqual([
      { text: 'abc de', hit: true },
      { text: 'f', hit: false },
    ]);
  });
});
