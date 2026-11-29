// Wording of the valuation alert rules (stage 5).

import type { MvAlertRuleView } from '../../api';

/** "≥ 80（回差 3）" / "温度跨档（回差 2 分）". */
export function conditionText(r: Pick<MvAlertRuleView, 'ruleType' | 'threshold' | 'hysteresis'>): string {
  if (r.ruleType === 'LEVEL_CHANGE') return `温度跨档${r.hysteresis > 0 ? `（回差 ${r.hysteresis} 分）` : ''}`;
  return `${r.ruleType === 'ABOVE' ? '≥' : '<'} ${r.threshold ?? '—'}${r.hysteresis > 0 ? `（回差 ${r.hysteresis}）` : ''}`;
}

/** What the rule says now ("已触发" / "未触发" / the level), plus a change waiting for its second day. */
export function stateText(r: Pick<MvAlertRuleView, 'ruleType' | 'state' | 'pendingState'>): string {
  const base =
    r.state == null ? '待首次评估' : r.ruleType === 'LEVEL_CHANGE' ? r.state : r.state === 'ON' ? '已触发' : '未触发';
  if (!r.pendingState) return base;
  const [next, since] = r.pendingState.split('|');
  const nextText = r.ruleType === 'LEVEL_CHANGE' ? next : next === 'ON' ? '触发' : '解除';
  return `${base}（${since} 起待确认：${nextText}）`;
}
