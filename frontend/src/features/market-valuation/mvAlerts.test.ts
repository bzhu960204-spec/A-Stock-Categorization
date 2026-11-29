import { describe, expect, it } from 'vitest';
import { conditionText, stateText } from './mvAlerts';

describe('valuation alert wording', () => {
  it('describes the condition with its hysteresis band', () => {
    expect(conditionText({ ruleType: 'ABOVE', threshold: 80, hysteresis: 3 })).toBe('≥ 80（回差 3）');
    expect(conditionText({ ruleType: 'BELOW', threshold: 0, hysteresis: 0 })).toBe('< 0');
    expect(conditionText({ ruleType: 'LEVEL_CHANGE', threshold: null, hysteresis: 2 })).toBe('温度跨档（回差 2 分）');
  });

  it('describes the confirmed state and a change waiting for its second day', () => {
    expect(stateText({ ruleType: 'ABOVE', state: null, pendingState: null })).toBe('待首次评估');
    expect(stateText({ ruleType: 'ABOVE', state: 'ON', pendingState: 'OFF|2026-11-24' })).toBe(
      '已触发（2026-11-24 起待确认：解除）',
    );
    expect(stateText({ ruleType: 'LEVEL_CHANGE', state: '昂贵', pendingState: null })).toBe('昂贵');
  });
});
