import type { LiquidityStatus } from '../../api';
import styles from './Liquidity.module.css';

const ITEMS: { status: LiquidityStatus; label: string; text: string }[] = [
  { status: 'RED', label: '红', text: '已越过警戒阈值' },
  { status: 'YELLOW', label: '黄', text: '接近阈值' },
  { status: 'GREEN', label: '绿', text: '正常' },
  { status: 'NONE', label: '灰', text: '未设阈值，仅观察' },
];

/** One colour vocabulary for the overview and the radar (L-U3): 红 / 黄 / 绿 / 灰. */
export function StatusLegend({ radar = false }: { radar?: boolean }) {
  return (
    <div className={styles.legend} aria-label="信号图例">
      {ITEMS.map(i => (
        <span key={i.status} className={styles.legendItem}>
          <span className={styles.statusDot} data-status={i.status} />
          {i.label}：{i.text}
        </span>
      ))}
      <span className={styles.legendNote}>
        {radar
          ? '放水雷达里红 / 黄表示强 / 弱放水信号：越红，美联储出手的条件越成熟。'
          : '放水雷达沿用同一套颜色，红 / 黄表示强 / 弱放水信号。'}
      </span>
    </div>
  );
}
