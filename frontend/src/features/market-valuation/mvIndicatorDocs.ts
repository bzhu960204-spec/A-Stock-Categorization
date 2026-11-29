import type { ChangeBasis, Freshness, MvDirection } from '../../api';
import type { InfoContent } from '../../shared/ui/macro/InfoPopover';
import { sourceName } from './mvUtils';

/** The fields of a valuation / profitability card the ⓘ popover and change colouring need. */
export interface MvCardMeta {
  code: string;
  name: string;
  direction: MvDirection;
  estimate: boolean;
  frequency: string | null;
  sources: string[];
  description: string | null;
  freshness: Freshness | null;
  changeBasis: ChangeBasis | null;
}

interface Doc {
  what?: string;
  why: string;
  /** Meaning of the direction for indicators that are not part of the percentile colouring. */
  direction?: string;
  publish?: string;
  /** For direction NONE: true = a rise is bad for the market, false = a rise is good. */
  higherIsWorse?: boolean;
}

const DOCS: Record<string, Doc> = {
  SPX_CAPE_D: {
    what: '席勒周期调整市盈率：价格 ÷ 过去 10 年经通胀调整的平均盈利。',
    why: '平滑了经济周期对盈利的扰动，是判断长期回报最常用的估值锚之一；历史上 CAPE 越高，未来 10 年回报越低。',
    publish: '月度数据（multpl，断更时用 Shiller）约滞后 1 个月，日度值按最新价格外推。',
  },
  BUFFETT_D: {
    what: '美国企业股权总市值 ÷ 名义 GDP。',
    why: '衡量股市相对实体经济的规模，巴菲特称之为"衡量估值的最佳单一指标"。',
    publish:
      '市值来自美联储 Z.1（季度，季末后约 10 周发布），GDP 为季度数据（季末后约 1 个月）；日度值只用当日已发布的季度数据，按 Wilshire 5000（断档时用标普 500）外推。',
  },
  SPX_PE_D: {
    what: '标普 500 价格 ÷ 过去 12 个月报告口径 EPS。',
    why: '最常见的估值指标，但对盈利周期敏感：衰退时盈利骤降会让 PE 虚高。',
    publish: 'EPS 为月度数据，约滞后 5 个月；日度值按最新价格外推。',
  },
  FS_FWD_PE: {
    what: '价格 ÷ 分析师预测的未来 12 个月 EPS（FactSet 口径）。',
    why: '市场交易的是预期；与其 5 年 / 10 年均值比较，能看出当前相对历史的溢价。',
    publish: 'FactSet 每周五发布 Earnings Insight 报告。',
  },
  SPX_PS_D: {
    what: '价格 ÷ 过去 12 个月每股销售额。',
    why: '销售额比盈利稳定，不受利润率周期影响，适合交叉验证 PE。',
    publish: '每股销售额为季度数据，约滞后 14 个月；日度值按最新价格外推。',
  },
  SPX_DY_D: {
    what: '过去 12 个月股息 ÷ 价格。',
    why: '股息率越低，股价相对现金回报越贵；回购兴起后其参考性有所下降。',
  },
  ERP_REAL_D: {
    what: '公式：1 ÷ CAPE − 10 年期 TIPS 实际收益率。盈利用 10 年通胀调整后的平均盈利，利率用实际利率，两边都是"实际"口径。',
    why: '股票相对无风险实际利率的超额回报补偿；越低股票相对债券越贵，为负说明债券的确定回报已高于股票的盈利收益率。三种 ERP 中最平滑、受盈利周期影响最小，是温度计采用的口径。',
  },
  ERP_NOM_D: {
    what: '公式：1 ÷ TTM PE − 10 年期国债收益率（"美联储模型"）。盈利用过去 12 个月报告口径 EPS，利率用名义利率。',
    why: '名义口径的股权风险溢价；为负时股票相对国债没有补偿。衰退时盈利骤降会让它短期失真，水平不能和实际 ERP 直接比较。',
  },
  ERP_FWD: {
    what: '公式：1 ÷ FactSet 远期 PE − 10 年期国债收益率。盈利用分析师对未来 12 个月的预期 EPS。',
    why: '用分析师预期盈利衡量股票相对债券的吸引力；预期通常偏乐观，所以水平一般高于名义 ERP。',
    publish: '随 FactSet 每周更新；报告日 10 天内没有国债收益率时，该周不出值（会记日志）。',
  },
  TIPS10Y: {
    what: '10 年期通胀保值国债（TIPS）收益率，即实际利率。',
    why: '实际利率越高，未来现金流折现越狠，对高估值成长股压力最大。',
    direction: '越高对估值越不利。',
    higherIsWorse: true,
  },
  RSP_SPY: {
    what: '等权标普 500（RSP）÷ 市值加权标普 500（SPY）。',
    why: '比值下降说明上涨集中在少数大盘股，市场广度变窄、集中度风险上升。',
    direction: '越低上涨越集中，对市场健康不利。',
    higherIsWorse: false,
  },
  VIX: {
    what: '标普 500 期权隐含的 30 天波动率（恐慌指数）。',
    why: '低 VIX 代表投资者自满，高 VIX 代表恐慌；极端值常出现在阶段性顶部或底部附近。',
    direction: '越高市场越恐慌。',
    higherIsWorse: true,
  },
  SPX_EPS_YOY: {
    what: '标普 500 过去 12 个月报告口径 EPS 的同比增速。',
    why: '盈利增长是高估值能否被"消化"的关键；转负意味着盈利进入下行期。',
    direction: '越高越好。',
    publish: 'multpl 月末数据，约滞后 5 个月。',
    higherIsWorse: false,
  },
  FS_EPS_G_Q: {
    what: 'FactSet 当季混合 EPS 同比增速（已公布 + 尚未公布公司的预期）。',
    why: '财报季中实时反映本季盈利是否超预期。',
    direction: '越高越好。',
    higherIsWorse: false,
  },
  FS_EPS_G_NY: {
    what: '分析师对下一自然年 EPS 增速的预期（FactSet）。',
    why: '象限结论用它判断盈利强弱：≥ 10% 为强，0~10% 温和，< 0 下滑。',
    direction: '越高越好。',
    higherIsWorse: false,
  },
  FS_FWD_EPS_CHG_13W: {
    what: '远期 12 个月 EPS 较 13 周前的变化。',
    why: '盈利预期修正的方向往往领先股价；转负是盈利周期见顶的早期信号。',
    direction: '为正表示上修，越高越好。',
    higherIsWorse: false,
  },
  SPX_NET_MARGIN: {
    what: 'TTM EPS ÷ TTM 每股销售额。',
    why: '利润率处于高位时，未来的均值回归会压低盈利增长。',
    publish: '依赖 multpl 季度每股销售额，约滞后 14 个月。',
  },
  PROFIT_GDP: {
    what: '企业税后利润（BEA，含存货与折旧调整）占名义 GDP 的比例。',
    why: '衡量企业部门在经济中拿走的份额；历史高位往往难以持续。',
    publish: 'BEA 季度数据，约滞后 3 个月。',
  },
};

const FREQUENCY_TEXT: Record<string, string> = {
  DAILY: '日度',
  WEEKLY: '周度',
  MONTHLY: '月度',
  QUARTERLY: '季度',
  EVENT: '不定期',
};
const PERCENTILE_SCALE = '分位颜色：≥ 80% 红，60~80% 橙，40~60% 灰，20~40% 浅绿，< 20% 绿。';

/** Whether a rise is bad (more expensive / weaker), good, or not judged. */
export function mvHigherIsWorse(card: Pick<MvCardMeta, 'code' | 'direction'>): boolean | null {
  if (card.direction === 'HIGHER_IS_EXPENSIVE') return true;
  if (card.direction === 'LOWER_IS_EXPENSIVE') return false;
  return DOCS[card.code]?.higherIsWorse ?? null;
}

function directionText(card: MvCardMeta, doc: Doc | undefined): string {
  if (card.direction === 'HIGHER_IS_EXPENSIVE') return `越高越贵；分位越高越贵。${PERCENTILE_SCALE}`;
  if (card.direction === 'LOWER_IS_EXPENSIVE') return `越低越贵；分位已取反，同样是分位越高越贵。${PERCENTILE_SCALE}`;
  return doc?.direction ?? '不参与估值分位，仅观察。';
}

export function mvInfo(card: MvCardMeta): InfoContent {
  const doc = DOCS[card.code];
  const details: string[] = [];
  if (card.sources.length > 0) details.push(`数据源：${card.sources.map(sourceName).join(' + ')}`);
  if (card.frequency) details.push(`频率：${FREQUENCY_TEXT[card.frequency] ?? card.frequency}`);
  if (doc?.publish) details.push(`发布：${doc.publish}`);
  if (card.estimate) details.push('日度值为估算：把最近一次基本面锚点按最新价格外推。');
  if (card.freshness?.maxLagDays != null)
    details.push(`正常滞后 ≤ ${card.freshness.maxLagDays} 天（典型滞后 × 1.5），超过即标 ⚠`);
  return {
    title: card.name,
    what: doc?.what ?? card.description ?? card.name,
    why: doc?.why ?? null,
    direction: directionText(card, doc),
    details,
  };
}
