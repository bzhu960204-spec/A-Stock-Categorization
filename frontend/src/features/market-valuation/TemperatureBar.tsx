import type { ReactNode } from 'react';
import styles from './MarketValuation.module.css';

interface Props {
  value: number | null;
  level: string | null;
  windowText: string;
  /** False when too few components are usable: the value is shown greyed as a reference, without a verdict. */
  conclusive?: boolean;
  used?: number;
  total?: number;
  /** Shown at the end of the title line, e.g. the "温度如何计算" toggle. */
  action?: ReactNode;
}

const TICKS = [0, 20, 40, 60, 80, 100];

function title(value: number | null, level: string | null, conclusive: boolean, used?: number, total?: number): string {
  if (value == null) return '样本不足，暂无法计算';
  const coverage = used != null && total != null ? `有效分量 ${used}/${total}` : null;
  if (!conclusive) return `数据不足，暂不下结论${coverage ? `（${coverage}，参考值 ${Math.round(value)}）` : ''}`;
  return `${Math.round(value)} · ${level ?? '—'}${coverage ? `（${coverage}）` : ''}`;
}

/** 0–100 gradient bar (green → red) with a marker at the current temperature; pure CSS. */
export function TemperatureBar({ value, level, windowText, conclusive = true, used, total, action }: Props) {
  const position = value == null ? null : Math.min(100, Math.max(0, value));
  return (
    <div className={styles.temperature} data-inconclusive={!conclusive || undefined}>
      <div className={styles.temperatureTitle}>
        🌡️ {title(value, level, conclusive, used, total)}
        <span className={styles.muted}>（{windowText}窗口）</span>
        {action && <span className={styles.temperatureAction}>{action}</span>}
      </div>
      <div
        className={styles.temperatureTrack}
        role="img"
        aria-label={
          value == null ? '估值温度：暂无' : `估值温度 ${Math.round(value)} / 100${conclusive ? '' : '（仅供参考）'}`
        }
      >
        {position != null && <div className={styles.temperatureMarker} style={{ left: `${position}%` }} />}
      </div>
      <div className={styles.temperatureTicks} aria-hidden="true">
        {TICKS.map(t => (
          <span key={t}>{t}</span>
        ))}
      </div>
    </div>
  );
}
