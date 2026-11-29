import type { LiquidityCard, LiquidityStatus } from '../../api';
import { MetricCard, type CardAccent } from '../../shared/ui/macro/MetricCard';
import { changeArrow, changeBasisText, changeTone } from '../../shared/utils/macroFormat';
import { liquidityHigherIsWorse, liquidityInfo } from './indicatorDocs';
import { Sparkline } from '../../shared/charts/Sparkline';
import { formatChange, formatValue, STATUS_LABEL } from './liquidityUtils';
import styles from './Liquidity.module.css';

interface Props {
  card: LiquidityCard;
  /** Opens the trend tab with this indicator preselected. */
  onOpen: (code: string) => void;
}

const SPARK_COLOR: Record<LiquidityStatus, string> = {
  RED: 'var(--danger)',
  YELLOW: 'var(--liq-yellow)',
  GREEN: 'var(--accent-3)',
  NONE: 'var(--text-muted)',
};

const ACCENT: Record<LiquidityStatus, CardAccent> = { RED: 'red', YELLOW: 'yellow', GREEN: 'green', NONE: 'none' };

/** Tooltip of the change: the comparison value, and the light change when there was one. */
function changeTitle(card: LiquidityCard, higherIsWorse: boolean | null): string | undefined {
  if (!card.prev) return undefined;
  const parts = [`${card.prev.date}：${formatValue(card.prev.value, card.unit)}`];
  if (card.prevStatus !== 'NONE' && card.prevStatus !== card.status) {
    parts.push(`${STATUS_LABEL[card.prevStatus]} → ${STATUS_LABEL[card.status]}`);
  }
  const tone = changeTone(card.change, higherIsWorse);
  if (tone !== 'neutral')
    parts.push(
      card.rule ? (tone === 'worse' ? '朝红灯方向' : '朝绿灯方向') : tone === 'worse' ? '对流动性不利' : '对流动性有利',
    );
  return parts.join(' · ');
}

export function IndicatorCard({ card, onOpen }: Props) {
  const { latest, change, status } = card;
  const higherIsWorse = liquidityHigherIsWorse(card);
  const placeholder = card.needsFredKey ? '需要 FRED API Key → 去首页 ⚙ 设置' : latest ? null : '暂无数据';

  return (
    <MetricCard
      code={card.code}
      name={card.name}
      accent={ACCENT[status]}
      badges={
        <>
          {card.warning && (
            <span className={styles.cardWarning} title={card.warning} aria-label={card.warning}>
              ⚠
            </span>
          )}
          <span className={styles.statusDot} data-status={status} title={`信号：${STATUS_LABEL[status]}`} />
        </>
      }
      info={liquidityInfo(card)}
      placeholder={placeholder}
      value={latest ? formatValue(latest.value, card.unit) : undefined}
      change={
        change == null
          ? null
          : {
              text: formatChange(change, card.unit),
              arrow: changeArrow(change),
              basis: changeBasisText(card.changeBasis),
              tone: changeTone(change, higherIsWorse),
              title: changeTitle(card, higherIsWorse),
            }
      }
      date={latest?.date}
      freshness={card.freshness}
      spark={card.spark.length > 1 ? <Sparkline points={card.spark} color={SPARK_COLOR[status]} /> : null}
      onOpen={onOpen}
    />
  );
}
