import type { ReactNode } from 'react';
import type { Freshness } from '../../../api';
import { formatLag, type ChangeTone } from '../../utils/macroFormat';
import { InfoPopover, type InfoContent } from './InfoPopover';
import styles from './Macro.module.css';

/** Colour of the card's top border: traffic light (liquidity) or percentile band (valuation). */
export type CardAccent = 'red' | 'orange' | 'yellow' | 'grey' | 'lime' | 'green' | 'none';

export interface CardChange {
  /** "+5.0 bp", "−16.0 十亿美元" … */
  text: string;
  arrow: string;
  /** "较上周" / "较上月" / "较上季". */
  basis: string;
  tone: ChangeTone;
  /** Tooltip, e.g. "从 −2.0 bp 升至 +5.0 bp（朝红灯方向）". */
  title?: string;
}

interface Props {
  code: string;
  name: string;
  accent: CardAccent;
  /** Status dot, tags … shown before the ⓘ button. */
  badges?: ReactNode;
  info?: InfoContent | null;
  /** Shown instead of value / change / spark (no data, missing key, initialising). */
  placeholder?: string | null;
  value?: string;
  change?: CardChange | null;
  date?: string | null;
  freshness?: Freshness | null;
  /** Extra line under the change (e.g. the percentile). */
  foot?: ReactNode;
  spark?: ReactNode;
  onOpen: (code: string) => void;
  openTitle?: string;
}

/**
 * The indicator card both macro monitors use. The whole card opens the trend (a stretched button), while the ⓘ popover sits on
 * top of it so a tap on ⓘ only explains (C9). Every card says how old its data is (C4) and colours its change by whether it is
 * good or bad (C10).
 */
export function MetricCard({
  code, name, accent, badges, info, placeholder, value, change, date, freshness, foot, spark, onOpen, openTitle,
}: Props) {
  return (
    <article className={styles.metricCard} data-accent={accent}>
      <div className={styles.metricHead}>
        <button type="button" className={styles.metricOpen} onClick={() => onOpen(code)} title={openTitle ?? `${name} — 点击查看趋势图`}>
          {name}
        </button>
        <span className={styles.metricBadges}>
          {badges}
          {info && <InfoPopover content={info} />}
        </span>
      </div>

      {placeholder != null ? (
        <div className={styles.metricPlaceholder}>{placeholder}</div>
      ) : (
        <>
          <div className={styles.metricValue}>{value}</div>
          <div className={styles.metricChange}>
            {change ? (
              <span data-tone={change.tone} title={change.title}>
                {change.arrow} {change.text} <span className={styles.metricMuted}>{change.basis}</span>
              </span>
            ) : (
              <span className={styles.metricMuted}>暂无可比数据</span>
            )}
          </div>
          {(date || freshness) && (
            <div className={styles.metricDate} data-stale={freshness?.stale ?? false}
                 title={freshness?.stale ? '数据超过正常发布滞后，可能已断更' : undefined}>
              {freshness?.stale && '⚠ '}{date}{freshness && ` · ${formatLag(freshness)}`}
            </div>
          )}
          {(foot || spark) && (
            <div className={styles.metricFoot} data-has-foot={foot != null && foot !== ''}>
              {foot != null && foot !== '' && <span>{foot}</span>}
              {spark && <div className={styles.metricSpark}>{spark}</div>}
            </div>
          )}
        </>
      )}
    </article>
  );
}
