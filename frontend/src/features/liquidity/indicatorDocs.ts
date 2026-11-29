import type { LiquidityCard, LiquidityThresholdRule } from '../../api';
import type { InfoContent } from '../../shared/ui/macro/InfoPopover';
import { formatValue, liqSourceName } from './liquidityUtils';

/** Hand-written explanations for the ⓘ popover (C9); the backend description is the fallback for "是什么". */
interface Doc {
  what?: string;
  why: string;
  /** Meaning of the direction when there is no traffic-light rule, or what "red" means for this indicator. */
  direction?: string;
  /** Publication schedule, including why the card date may trail its source. */
  publish?: string;
  /** For indicators without a rule: true = a rise is bad for liquidity, false = a rise is good. */
  higherIsWorse?: boolean;
}

const NY_FED_RATE_LAG =
  'SOFR / TGCR / EFFR 在次一工作日 8:00（纽约时间）发布，所以卡片日期通常比纽约联储源晚 1~2 个工作日' +
  '（源日期取自当天就公布的逆回购、SRF 操作数据），并非 IORB 滞后。';

const DOCS: Record<string, Doc> = {
  SOFR_IORB: {
    what: '有担保隔夜融资利率 SOFR 减去准备金利率 IORB。',
    why: '银行把钱存在美联储就能拿到 IORB；SOFR 高于 IORB 说明回购市场缺钱、银行不愿拆出准备金，是"准备金不再充裕"最直接的信号（2019-09 回购危机前即如此）。',
    publish: NY_FED_RATE_LAG,
  },
  TGCR_IORB: {
    what: '三方回购利率 TGCR 减去 IORB。',
    why: '三方回购主要由货币基金出借现金；与 SOFR − IORB 对照，可以区分是整体缺钱还是交易商资产负债表受限。也是高盛"准备金充裕度"图的纵轴。',
    publish: NY_FED_RATE_LAG,
  },
  SOFR_EFFR: {
    what: 'SOFR 减去联邦基金有效利率 EFFR。',
    why: '有担保融资理应比无担保融资便宜约 2bp；SOFR 反超 EFFR 说明抵押品过多或现金稀缺，回购端先于联邦基金市场紧张。',
    publish: NY_FED_RATE_LAG,
  },
  SOFR99_IORB: {
    what: 'SOFR 成交分布 99 分位减去 IORB。',
    why: '最急需现金的少数机构付出的价格，通常比中位数更早抬头，能提前发现局部挤兑和季末、缴税日的压力。',
    publish: NY_FED_RATE_LAG,
  },
  LIQ_RATIO: {
    what: '（准备金 + 逆回购）÷ 商业银行总资产。',
    why: '衡量银行体系的现金缓冲垫；历史上低于约 11%（2019-09）回购市场就会失灵，美联储被迫扩表。',
    publish: '银行总资产（H.8）每周五发布截至上上周三的数据，比值要等它，所以最多滞后约 2.5 周。',
  },
  RESERVES: {
    what: '银行存放在美联储的准备金余额（周均，H.4.1）。',
    why: '准备金是银行间清算的"弹药"；缩表和 TGA 上升都会消耗它，下降过快通常先体现在回购利差上。',
    direction: '越高越宽松。',
    publish: '每周四公布截至周三的周均值。',
    higherIsWorse: false,
  },
  ONRRP_AMT: {
    what: '货币基金等机构存放在美联储隔夜逆回购工具的现金。',
    why: '代表系统里"多余的现金"；接近 0 意味着缓冲垫已用完，此后缩表或 TGA 回补会直接消耗准备金。',
    publish: '当天操作结束后公布。',
  },
  TGA: {
    what: '财政部在美联储的现金账户（一般账户）余额。',
    why: 'TGA 上升（发债、缴税）把钱从银行体系抽走，下降则释放流动性；发债高峰常伴随回购利率抬升。',
    direction: '越高越抽水，对流动性不利。',
    publish: '财政部每日报表（DTS）次一工作日下午发布。',
    higherIsWorse: true,
  },
  SRF_AMT: {
    what: '美联储常备回购便利（SRF）当日使用量。',
    why: '只有市场利率高于 SRF 报价时机构才会来借，所以出现实际用量本身就是压力信号，规模越大越紧。',
    publish: '当天操作结束后公布。',
  },
  RMP_4W: {
    why: '美联储买短债是给银行补准备金的"技术性扩表"；买得越多，说明它越担心准备金不足。',
    direction: '越高注入越多，对流动性有利。',
    publish: '按操作日记录，当天公布。',
    higherIsWorse: false,
  },
  HY_OAS: {
    what: '高收益债相对国债的期权调整利差（ICE BofA）。',
    why: '反映信用风险偏好；急升往往伴随风险资产抛售和融资收紧，是逼美联储出手的压力来源之一。',
    publish: 'FRED 次一工作日更新。',
  },
  STLFSI4: {
    what: '圣路易斯联储金融压力指数，由 18 个市场指标合成，0 = 历史平均。',
    why: '广义金融压力；持续高于 0、尤其是 1.5 以上时，美联储出手的概率明显上升。',
    publish: '每周四发布截至上周五的数据。',
  },
  NFCI: {
    what: '芝加哥联储国家金融条件指数，负值表示比历史平均宽松。',
    why: '覆盖货币、债券、股票和影子银行；转正意味着金融条件比平均更紧。',
    publish: '每周三发布截至上周五的数据。',
  },
  VIX: {
    what: '标普 500 期权隐含的 30 天波动率（恐慌指数）。',
    why: '市场急跌时飙升；VIX 持续 35 以上的阶段，美联储往往会出台稳定措施。',
  },
  SAHM: {
    what: '萨姆规则实时值：失业率 3 个月均值较过去 12 个月低点的升幅（百分点）。',
    why: '≥ 0.5 历史上对应衰退已经开始，是美联储转向宽松的重要触发器。',
    publish: '每月就业报告后更新，日期记为数据所属月份的 1 日，所以看起来滞后 1~2 个月。',
  },
  CUT_PRICING: {
    what: '2 年期国债收益率减去 EFFR（bp）。',
    why: '2 年期收益率反映未来两年的政策利率预期；明显低于 EFFR 说明市场在定价降息。',
  },
  FFTR_HIGH: {
    what: '联邦基金目标区间上限。',
    why: '政策利率已经很低时，再宽松只能靠扩表，所以利率接近零是 QE 的前置条件。',
  },
  RATE_CHANGE_6M: {
    what: '目标区间上限较半年前的变化（bp）。',
    why: '半年内大幅降息，说明美联储已进入宽松周期。',
  },
  TEXT_SIGNAL: {
    what: '近 60 天 FOMC 声明和实施细则中与购债、紧急工具、缩表放缓、降息相关的措辞。',
    why: '美联储通常先"说"后"做"，文本是行动之前最直接的意图信号。红 = 宣布购债，黄 = 其他宽松措辞。',
    publish: 'FOMC 会后当天发布；会议纪要不计入。',
  },
  SOMA_13W: {
    what: '美联储公开市场账户（SOMA）总持仓较 13 周前的变化。',
    why: '持续 ≥ 250 亿美元说明美联储在净买入，即技术性扩表（L2）。',
    publish: '每周四公布截至周三的持仓。',
  },
  SOMA_LONG_13W: {
    what: 'SOMA 中长期国债 + MBS 持仓的 13 周变化。',
    why: '买长端资产才是 QE（L4）；只买短债属于准备金管理。',
    publish: '每周四公布截至周三的持仓。',
  },
  QE_OPS_28D: {
    what: '近 28 天中长期国债 + MBS 的净购买操作额。',
    why: '比周度持仓更快确认 QE 已开始执行。',
  },
  PRIMARY_CREDIT_4W: {
    what: '贴现窗口一级信贷余额的 4 周变化。',
    why: '银行主动向美联储借钱通常意味着融资困难（如 2023-03 硅谷银行事件）。',
  },
  CB_SWAPS_4W: {
    what: '美联储与外国央行流动性互换余额的 4 周变化。',
    why: '海外美元荒时会被大量动用（2008、2020-03）。',
  },
  NONSEC_4W: {
    what: '美联储总资产减 SOMA 持仓（贷款、回购、紧急工具等）的 4 周变化。',
    why: '兜底捕捉不在单列序列里的救助工具（如 2023 年 BTFP）。',
  },
  NET_LIQ_13W: {
    what: '净流动性（美联储总资产 − TGA − 逆回购，均取 H.4.1 周三余额：WALCL − WTREGEN − WLRRAOL）的 13 周变化。',
    why: '粗略衡量流向市场的美元；TGA 下降带来的上升属于财政放水而非 QE，仅作展示，不参与阶段判定。三项同一时点，缴税日、季末不会混入别的日子的数。',
    publish: 'H.4.1 每周四 16:30（纽约时间）公布截至周三的数据，FRED 当晚或次日更新。',
  },
};

const FREQUENCY_TEXT: Record<string, string> = { DAILY: '日度', WEEKLY: '周度', MONTHLY: '月度', EVENT: '按操作日' };

function ruleText(rule: LiquidityThresholdRule, unit: string): string {
  const [cmp, side] = rule.direction === 'HIGHER_IS_WORSE' ? ['≥', '越高'] : ['≤', '越低'];
  return `${side}越接近红灯：${cmp} ${formatValue(rule.yellow, unit)} 为黄，${cmp} ${formatValue(rule.red, unit)} 为红。`;
}

/** Whether a rise of this card is bad (red-ward), good, or not judged. */
export function liquidityHigherIsWorse(card: Pick<LiquidityCard, 'code' | 'rule'>): boolean | null {
  if (card.rule) return card.rule.direction === 'HIGHER_IS_WORSE';
  return DOCS[card.code]?.higherIsWorse ?? null;
}

export function liquidityInfo(card: LiquidityCard): InfoContent {
  const doc = DOCS[card.code];
  const direction =
    [doc?.direction, card.rule ? ruleText(card.rule, card.unit) : null].filter(Boolean).join(' ') ||
    '未设阈值，仅观察。';
  const details: string[] = [];
  if (card.sources.length > 0) details.push(`数据源：${card.sources.map(liqSourceName).join(' + ')}`);
  if (card.frequency) details.push(`频率：${FREQUENCY_TEXT[card.frequency] ?? card.frequency}`);
  if (doc?.publish) details.push(`发布：${doc.publish}`);
  if (card.freshness?.maxLagDays != null) details.push(`正常滞后 ≤ ${card.freshness.maxLagDays} 天，超过即标 ⚠`);
  return {
    title: card.name,
    what: doc?.what ?? card.description ?? card.name,
    why: doc?.why ?? null,
    direction,
    details,
  };
}
