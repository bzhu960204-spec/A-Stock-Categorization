import type { EarningsEntry } from '../../api';
import { epsResult, formatDateCN, isPastDate } from './earningsUtils';
import styles from './Earnings.module.css';

function TimingBadge({ time, confirmed }: Readonly<{ time: string; confirmed: boolean }>) {
  let cls = styles.badgeTbd;
  if (time === '盘前') cls = styles.badgePre;
  else if (time === '盘后') cls = styles.badgePost;
  return (
    <>
      <span className={`${styles.badge} ${cls}`}>{time}</span>
      {!confirmed && <span className={`${styles.badge} ${styles.badgeEst}`}>Est.</span>}
    </>
  );
}

function ResultBadge({ item, now }: Readonly<{ item: EarningsEntry; now: Date }>) {
  const result = epsResult(item, now);
  switch (result.kind) {
    case 'none':
      return null;
    case 'beat':
      return <span className={`${styles.badge} ${styles.badgeBeat}`}>EPS Beat</span>;
    case 'miss':
      return <span className={`${styles.badge} ${styles.badgeMiss}`}>EPS Miss</span>;
    default:
      return (
        <span className={`${styles.badge} ${styles.badgeReported}`}>
          {result.actual ? `已公布 ${result.actual}` : '已发布'}
        </span>
      );
  }
}

interface EarningsDetailPanelProps {
  date: string;
  entries: readonly EarningsEntry[];
  now: Date;
  onOpenNote: (entry: EarningsEntry) => void;
  onClose: () => void;
}

/** Companies reporting on the selected date, with EPS figures, badges and a note button. */
export function EarningsDetailPanel({ date, entries, now, onOpenNote, onClose }: Readonly<EarningsDetailPanelProps>) {
  return (
    <div className={styles.detailPanel}>
      <div className={styles.detailHeader}>
        <span className={styles.detailTitle}>
          📋 {formatDateCN(date)} — 共 {entries.length} 家公司
        </span>
        <button className="cal-modal-close" onClick={onClose}>
          ✕
        </button>
      </div>
      <div className={styles.detailList}>
        {entries.map(item => {
          const epsInfo = item.reported
            ? `EPS实际 ${item.epsActual} (预估 ${item.epsForecast || '—'})${item.surprise ? ' · Surprise ' + item.surprise : ''}`
            : `EPS预估 ${item.epsForecast || '—'}`;
          const showTiming = !((item.reported || isPastDate(item.entryDate, now)) && item.reportTime === '未公布');
          return (
            <div key={item.id} className={styles.detailItem}>
              <div className={styles.itemTicker}>{item.ticker}</div>
              <div className="ec-item-info">
                <div className={styles.itemName} title={item.name}>
                  {item.name}
                </div>
                <div className={styles.itemMeta}>
                  市值 {item.marketCap} · 分析师 {item.numEstimates}人 · {epsInfo}
                </div>
              </div>
              <div className={styles.itemBadges}>
                <ResultBadge item={item} now={now} />
                {item.sector && item.sector !== '—' && (
                  <span className={`${styles.badge} ${styles.badgeSector}`}>{item.sector}</span>
                )}
                {showTiming && <TimingBadge time={item.reportTime} confirmed={item.confirmed} />}
                {item.sp500 && <span className={`${styles.badge} ${styles.badgeSp500}`}>S&P 500</span>}
              </div>
              <button className={styles.noteBtn} title="记录笔记" onClick={() => onOpenNote(item)}>
                📝
              </button>
            </div>
          );
        })}
      </div>
    </div>
  );
}
