// "自上次访问以来" (since your last visit) on the liquidity overview: what moved between the snapshot the user last saw and now.

import type { LiquidityDashboard, LiquidityStatus, QeLikelihoodLevel, QeRadarView } from '../../api';
import { shortName, type ConclusionItem } from './conclusion';
import { formatChange, STATUS_LABEL } from './liquidityUtils';
import { LIKELIHOOD_LABEL, stageLabel } from './qeRadar/qeRadarUtils';

/** What the user saw: light per card, the amounts that matter, and the radar. */
export interface VisitSnapshot {
  /** When it was taken (ISO date-time). */
  at: string;
  asOf: string | null;
  overall: LiquidityStatus;
  statuses: Record<string, LiquidityStatus>;
  values: Record<string, number>;
  stage: number | null;
  likelihood: QeLikelihoodLevel | null;
}

type RadarPart = Pick<QeRadarView, 'stage' | 'likelihood'>;

/** Amounts in billions whose move since the last visit is worth a line, and the smallest move that counts. */
const AMOUNT_CODES = ['RESERVES', 'TGA', 'ONRRP_AMT', 'SRF_AMT', 'RMP_4W'];
const MIN_AMOUNT_MOVE_BN = 10;
const MAX_ITEMS = 6;
const severity = (s: LiquidityStatus) => (s === 'RED' ? 2 : s === 'YELLOW' ? 1 : 0);

export function takeSnapshot(d: LiquidityDashboard, radar: RadarPart | null | undefined, at: string): VisitSnapshot {
  const statuses: Record<string, LiquidityStatus> = {};
  const values: Record<string, number> = {};
  for (const c of d.cards) {
    statuses[c.code] = c.status;
    if (c.latest) values[c.code] = c.latest.value;
  }
  return {
    at,
    asOf: d.asOf,
    overall: d.overallStatus,
    statuses,
    values,
    stage: radar?.stage.level ?? null,
    likelihood: radar?.likelihood.level ?? null,
  };
}

/** The changes from {@code prev} to now, most important first: radar, overall verdict, lights, then large amount moves. */
export function diffSinceVisit(
  prev: VisitSnapshot,
  d: LiquidityDashboard,
  radar: RadarPart | null | undefined,
): ConclusionItem[] {
  const out: ConclusionItem[] = [];
  if (radar && prev.stage != null && prev.stage !== radar.stage.level) {
    const status: LiquidityStatus = radar.stage.level > prev.stage ? 'YELLOW' : 'GREEN';
    out.push({
      text: `放水阶段 ${stageLabel(prev.stage)} → ${stageLabel(radar.stage.level, radar.stage.name)}`,
      status,
    });
  }
  if (radar && prev.likelihood && prev.likelihood !== radar.likelihood.level) {
    const up =
      ['LOW', 'MEDIUM', 'HIGH'].indexOf(radar.likelihood.level) > ['LOW', 'MEDIUM', 'HIGH'].indexOf(prev.likelihood);
    out.push({
      text: `升级可能性 ${LIKELIHOOD_LABEL[prev.likelihood]} → ${LIKELIHOOD_LABEL[radar.likelihood.level]}`,
      status: up ? 'YELLOW' : 'GREEN',
    });
  }
  if (prev.overall !== d.overallStatus && prev.overall !== 'NONE' && d.overallStatus !== 'NONE') {
    out.push({
      text: `综合状态 ${STATUS_LABEL[prev.overall]} → ${STATUS_LABEL[d.overallStatus]}`,
      status: d.overallStatus,
    });
  }
  const lights = d.cards
    .filter(c => {
      const before = prev.statuses[c.code];
      return before && before !== 'NONE' && c.status !== 'NONE' && before !== c.status;
    })
    .sort((a, b) => severity(b.status) - severity(a.status))
    .map(c => ({
      text: `${shortName(c)} ${STATUS_LABEL[prev.statuses[c.code]]} → ${STATUS_LABEL[c.status]}`,
      status: c.status,
    }));
  out.push(...lights);
  const amounts = d.cards
    .filter(c => AMOUNT_CODES.includes(c.code) && c.latest && prev.values[c.code] != null)
    .map(c => ({ card: c, move: (c.latest?.value ?? 0) - prev.values[c.code] }))
    .filter(m => Math.abs(m.move) >= MIN_AMOUNT_MOVE_BN)
    .sort((a, b) => Math.abs(b.move) - Math.abs(a.move))
    .map(m => ({
      text: `${shortName(m.card)} ${formatChange(m.move, m.card.unit)}`,
      status: 'NONE' as LiquidityStatus,
    }));
  out.push(...amounts);
  return out.slice(0, MAX_ITEMS);
}
