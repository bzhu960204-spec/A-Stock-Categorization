import type { MvMissing } from '../../api';
import { MetricCard, type CardAccent } from '../../shared/ui/macro/MetricCard';
import { changeArrow, changeBasisText, changeTone } from '../../shared/utils/macroFormat';
import { Sparkline } from '../../shared/charts/Sparkline';
import { mvHigherIsWorse, mvInfo, type MvCardMeta } from './mvIndicatorDocs';
import { formatMvChange, formatMvValue, formatPercentile, percentileTone, TONE_COLOR, type Tone } from './mvFormat';
import styles from './MarketValuation.module.css';

/** What a card shows; valuation cards and profitability items are both mapped onto it. */
export interface CardModel extends MvCardMeta {
  unit: string;
  value: number | null;
  date: string | null;
  change: number | null;
  prevValue: number | null;
  prevDate: string | null;
  /** Direction-adjusted historical percentile; null for indicators that are not coloured (profitability). */
  percentile: number | null;
  spark: [string, number][];
  missing: MvMissing;
  signed: boolean;
  /** E.g. the fiscal quarter a FactSet growth rate refers to. */
  tag?: string | null;
  /** Daily estimates: date of the newest fundamentals anchor (V-D7). */
  anchorDate?: string | null;
}

interface Props {
  card: CardModel;
  /** True while the first backfill is running (the observation table is still empty). */
  initializing: boolean;
  onOpen: (code: string) => void;
}

const ACCENT: Record<Tone, CardAccent> = {
  red: 'red',
  orange: 'orange',
  grey: 'grey',
  lightgreen: 'lime',
  green: 'green',
  none: 'none',
};

function changeTitle(card: CardModel, higherIsWorse: boolean | null): string | undefined {
  if (card.prevDate == null || card.prevValue == null) return undefined;
  const from = `${card.prevDate}：${formatMvValue(card.prevValue, card.unit, card.signed)}`;
  const tone = changeTone(card.change, higherIsWorse);
  if (tone === 'neutral') return from;
  const valuation = card.direction !== 'NONE';
  const verdict = tone === 'worse' ? (valuation ? '估值变贵' : '不利') : valuation ? '估值变便宜' : '有利';
  return `${from} · ${verdict}`;
}

/** Where a daily estimate comes from: the newest fundamentals anchor, carried forward on the index price. */
function estimateTitle(card: Pick<CardModel, 'anchorDate'>): string {
  return card.anchorDate
    ? `日度估算：以 ${card.anchorDate} 的基本面为锚点，按之后的指数价格外推`
    : '日度估算：以最近一次基本面数据为锚点，按之后的指数价格外推';
}

export function ValuationCard({ card, initializing, onOpen }: Props) {
  const tone = percentileTone(card.percentile);
  const higherIsWorse = mvHigherIsWorse(card);
  const placeholder =
    card.missing === 'NO_FRED_KEY'
      ? '需要 FRED API Key → 去首页 ⚙ 设置'
      : initializing
        ? '正在初始化历史数据…'
        : card.value == null
          ? '暂无数据'
          : null;

  return (
    <MetricCard
      code={card.code}
      name={card.name}
      accent={ACCENT[tone]}
      badges={
        <>
          {card.tag && <span className={styles.badge}>{card.tag}</span>}
          {card.estimate && placeholder == null && (
            <span className={styles.badge} data-kind="estimate" title={estimateTitle(card)}>
              估算
            </span>
          )}
        </>
      }
      info={mvInfo(card)}
      placeholder={placeholder}
      value={formatMvValue(card.value, card.unit, card.signed)}
      change={
        card.change == null
          ? null
          : {
              text: formatMvChange(card.change, card.unit),
              arrow: changeArrow(card.change),
              basis: changeBasisText(card.changeBasis),
              tone: changeTone(card.change, higherIsWorse),
              title: changeTitle(card, higherIsWorse),
            }
      }
      date={card.date}
      freshness={card.freshness}
      foot={
        card.percentile == null ? null : (
          <span
            className={styles.cardPercentile}
            data-tone={tone}
            title={card.estimate ? estimateTitle(card) : undefined}
          >
            分位 {formatPercentile(card.percentile)}
            {card.estimate ? '（估算）' : ''}
          </span>
        )
      }
      spark={
        card.spark.length > 1 ? (
          <Sparkline points={card.spark.map(([date, value]) => ({ date, value }))} color={TONE_COLOR[tone]} />
        ) : null
      }
      onOpen={onOpen}
    />
  );
}
