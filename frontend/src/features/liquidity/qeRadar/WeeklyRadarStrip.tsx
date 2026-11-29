import type { CSSProperties } from 'react';
import type { LiquidityWeeklyRadar } from '../../../api';
import { STATUS_EMOJI } from '../liquidityUtils';
import { LIKELIHOOD_LABEL, stageCssColor, stageLabel, stageStrip } from './qeRadarUtils';
import styles from '../Liquidity.module.css';

/** The radar part of a weekly report: stage and likelihood at the week's end and a one-year stage strip (pure CSS, prints too). */
export function WeeklyRadarStrip({ radar }: { radar: LiquidityWeeklyRadar }) {
  const parts = stageStrip(radar.history, radar.asOf);
  const since = radar.since && radar.since < radar.asOf ? `（自 ${radar.since}）` : '';
  return (
    <section className={styles.weekRadar} aria-label="放水雷达">
      <div className={styles.weekRadarHead}>
        <strong>放水雷达</strong>
        <span
          style={{ '--stage-color': stageCssColor(radar.level) } as CSSProperties}
          className={styles.weekRadarStage}
        >
          {stageLabel(radar.level, radar.name)}
          {since}
        </span>
        <span>升级可能性 {LIKELIHOOD_LABEL[radar.likelihood]}</span>
        {radar.groups.length > 0 && (
          <span className={styles.muted}>
            {radar.groups.map(g => `${STATUS_EMOJI[g.status]} ${g.name}`).join('　')}
          </span>
        )}
      </div>
      {parts.length > 0 && (
        <>
          <div
            className={styles.weekRadarStrip}
            role="img"
            aria-label={`近一年放水阶段：${parts.map(p => `${p.from} 起 ${stageLabel(p.level)}`).join('，')}`}
          >
            {parts.map(p => (
              <div
                key={p.from}
                className={styles.weekRadarPart}
                title={`${p.from} ~ ${p.to}：${stageLabel(p.level)}`}
                style={{ width: `${p.pct}%`, '--stage-color': stageCssColor(p.level) } as CSSProperties}
              >
                {p.pct >= 8 ? `L${p.level}` : ''}
              </div>
            ))}
          </div>
          <div className={styles.weekRadarAxis}>
            <span>{parts[0].from}</span>
            <span>{radar.asOf}</span>
          </div>
        </>
      )}
    </section>
  );
}
