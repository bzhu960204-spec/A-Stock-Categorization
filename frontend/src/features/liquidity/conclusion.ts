import type { LiquidityCard, LiquidityDashboard, LiquidityStatus, QeRadarView } from '../../api';
import { formatChange, formatValue, OVERALL_CODES, STATUS_LABEL } from './liquidityUtils';
import { LIKELIHOOD_LABEL, stageLabel } from './qeRadar/qeRadarUtils';

/** One labelled reading in the conclusion area. */
export interface ConclusionItem {
  text: string;
  status: LiquidityStatus;
}

/** The overview's single conclusion (L-U3): the funding verdict and the radar stage in one place. */
export interface Conclusion {
  status: LiquidityStatus;
  /** "资金面偏紧（回购梗阻）". */
  verdict: string;
  /** "放水阶段 L1 中性（自 2026-09-09） · 升级可能性 高 · 未读提醒 2"; null until the radar has loaded. */
  radar: string | null;
  /** The red / yellow core indicators, red first. */
  drivers: ConclusionItem[];
  /** Light changes and the large amount moves of the week. */
  changes: ConclusionItem[];
}

const SHORT_NAME: Record<string, string> = {
  LIQ_RATIO: '准备金比例',
  SRF_AMT: 'SRF 用量',
  RESERVES: '准备金',
  ONRRP_AMT: '逆回购',
  TGA: 'TGA',
  RMP_4W: '短债购买（4 周）',
  HY_OAS: '高收益债利差',
};
export const shortName = (card: Pick<LiquidityCard, 'code' | 'name'>) => SHORT_NAME[card.code] ?? card.name;

const VERDICT: Record<LiquidityStatus, string> = {
  RED: '资金面紧张',
  YELLOW: '资金面偏紧',
  GREEN: '资金面正常',
  NONE: '暂无足够数据（等待同步完成，或先配置 FRED API Key）',
};

/** What the worst core indicator says about the market, for the verdict's parenthesis. */
const CAUSE: Record<string, [red: string, yellow: string]> = {
  SOFR_IORB: ['回购梗阻', '回购承压'],
  TGCR_IORB: ['三方回购梗阻', '三方回购承压'],
  SOFR99_IORB: ['尾部融资压力大', '尾部融资压力上升'],
  LIQ_RATIO: ['准备金跌破悬崖线', '准备金逼近悬崖线'],
  SRF_AMT: ['大量动用 SRF', '出现 SRF 用量'],
};

/** Amount cards whose weekly moves are worth a line; below this many billions a move is noise. */
const AMOUNT_CODES = ['SRF_AMT', 'RESERVES', 'TGA', 'ONRRP_AMT', 'RMP_4W'];
const MIN_AMOUNT_MOVE_BN = 10;
const MAX_CHANGES = 4;

const severity = (s: LiquidityStatus) => (s === 'RED' ? 2 : s === 'YELLOW' ? 1 : 0);

function verdict(d: LiquidityDashboard, core: LiquidityCard[]): string {
  const status = d.overallStatus;
  const worst = core.find(c => c.status === status);
  const cause =
    worst && (status === 'RED' || status === 'YELLOW') ? CAUSE[worst.code]?.[status === 'RED' ? 0 : 1] : null;
  return cause ? `${VERDICT[status]}（${cause}）` : VERDICT[status];
}

function radarText(radar: Pick<QeRadarView, 'stage' | 'likelihood' | 'unreadAlerts'>): string {
  const since = radar.stage.since ? `（自 ${radar.stage.since}）` : '';
  const parts = [
    `放水阶段 ${stageLabel(radar.stage.level, radar.stage.name)}${since}`,
    `升级可能性 ${LIKELIHOOD_LABEL[radar.likelihood.level]}`,
  ];
  if (radar.unreadAlerts > 0) parts.push(`未读提醒 ${radar.unreadAlerts}`);
  return parts.join(' · ');
}

/** A move from about zero reads better as "0.00 → 23.15 十亿美元" than as a change. */
function amountMove(card: LiquidityCard): string {
  const prev = card.prev?.value ?? 0;
  if (Math.abs(prev) < 0.5 && card.latest) {
    return `${shortName(card)} ${formatValue(prev, card.unit).replace(/ .*$/, '')} → ${formatValue(card.latest.value, card.unit)}`;
  }
  return `${shortName(card)} ${formatChange(card.change, card.unit)}`;
}

export function buildConclusion(
  d: LiquidityDashboard,
  radar: Pick<QeRadarView, 'stage' | 'likelihood' | 'unreadAlerts'> | null | undefined,
): Conclusion {
  const core = OVERALL_CODES.map(code => d.cards.find(c => c.code === code)).filter((c): c is LiquidityCard => !!c);
  const drivers = core
    .filter(c => (c.status === 'RED' || c.status === 'YELLOW') && c.latest)
    .sort((a, b) => severity(b.status) - severity(a.status))
    .map(c => ({
      text: `${shortName(c)} ${formatValue(c.latest?.value, c.unit)}（${STATUS_LABEL[c.status]}）`,
      status: c.status,
    }));

  const lightChanges = d.cards
    .filter(c => c.prevStatus !== 'NONE' && c.status !== 'NONE' && c.prevStatus !== c.status)
    .sort((a, b) => severity(b.status) - severity(a.status))
    .map(c => ({
      text: `${shortName(c)} ${STATUS_LABEL[c.prevStatus]} → ${STATUS_LABEL[c.status]}`,
      status: c.status,
    }));
  const amountChanges = d.cards
    .filter(c => AMOUNT_CODES.includes(c.code) && c.change != null && Math.abs(c.change) >= MIN_AMOUNT_MOVE_BN)
    .sort((a, b) => Math.abs(b.change ?? 0) - Math.abs(a.change ?? 0))
    .map(c => ({ text: amountMove(c), status: 'NONE' as LiquidityStatus }));

  return {
    status: d.overallStatus,
    verdict: verdict(d, core),
    radar: radar ? radarText(radar) : null,
    drivers,
    changes: [...lightChanges, ...amountChanges].slice(0, MAX_CHANGES),
  };
}
