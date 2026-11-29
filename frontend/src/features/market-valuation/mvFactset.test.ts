import { describe, expect, it } from 'vitest';
import type { MvSyncProgress } from '../../api';
import { factsetEta, needsManualPe } from './mvFactset';

describe('needsManualPe', () => {
  it('offers manual entry for weeks without a parsed forward PE', () => {
    expect(needsManualPe({ status: 'NOT_FOUND', missingFields: null })).toBe(true);
    expect(needsManualPe({ status: 'PARSE_FAILED', missingFields: null })).toBe(true);
    expect(needsManualPe({ status: 'PARSED', missingFields: 'FS_BEAT_EPS,FS_FWD_PE' })).toBe(true);
    expect(needsManualPe({ status: 'PARSED', missingFields: 'FS_BEAT_EPS' })).toBe(false);
    expect(needsManualPe({ status: 'MANUAL', missingFields: null })).toBe(false);
  });
});

describe('factsetEta', () => {
  const progress = (step: number): MvSyncProgress => ({
    source: 'FACTSET',
    sourceIndex: 1,
    sourceCount: 1,
    step,
    steps: 60,
    label: null,
    startedAt: '2026-11-28T10:00:00',
  });
  const at = (seconds: number) => new Date('2026-11-28T10:00:00').getTime() + seconds * 1000;

  it('extrapolates the average time per finished week', () => {
    expect(factsetEta(progress(15), at(56))).toEqual({ pct: 23, remaining: '约 3 分钟' });
    expect(factsetEta(progress(58), at(57))).toEqual({ pct: 95, remaining: '约 3 秒' });
  });

  it('has no estimate before the first week is done or for other sources', () => {
    expect(factsetEta(progress(1), at(5))).toEqual({ pct: 0, remaining: null });
    expect(factsetEta({ ...progress(3), source: 'YAHOO' }, at(5))).toBeNull();
  });
});
