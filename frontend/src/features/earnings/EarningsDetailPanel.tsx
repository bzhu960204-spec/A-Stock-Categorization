import type { EarningsEntry } from '../../api';
import { epsResult, formatDateCN, isPastDate } from './earningsUtils';

function TimingBadge({ time, confirmed }: Readonly<{ time: string; confirmed: boolean }>) {
  let cls = 'ec-badge-tbd';
  if (time === '盘前') cls = 'ec-badge-pre';
  else if (time === '盘后') cls = 'ec-badge-post';
  return (
    <>
      <span className={`ec-badge ${cls}`}>{time}</span>
      {!confirmed && <span className="ec-badge ec-badge-est">Est.</span>}
    </>
  );
}

function ResultBadge({ item, now }: Readonly<{ item: EarningsEntry; now: Date }>) {
  const result = epsResult(item, now);
  switch (result.kind) {
    case 'none': return null;
    case 'beat': return <span className="ec-badge ec-badge-beat">EPS Beat</span>;
    case 'miss': return <span className="ec-badge ec-badge-miss">EPS Miss</span>;
    default:
      return <span className="ec-badge ec-badge-reported">{result.actual ? `已公布 ${result.actual}` : '已发布'}</span>;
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
    <div className="ec-detail-panel">
      <div className="ec-detail-header">
        <span className="ec-detail-title">📋 {formatDateCN(date)} — 共 {entries.length} 家公司</span>
        <button className="cal-modal-close" onClick={onClose}>✕</button>
      </div>
      <div className="ec-detail-list">
        {entries.map(item => {
          const epsInfo = item.reported
            ? `EPS实际 ${item.epsActual} (预估 ${item.epsForecast || '—'})${item.surprise ? ' · Surprise ' + item.surprise : ''}`
            : `EPS预估 ${item.epsForecast || '—'}`;
          const showTiming = !((item.reported || isPastDate(item.entryDate, now)) && item.reportTime === '未公布');
          return (
            <div key={item.id} className="ec-detail-item">
              <div className="ec-item-ticker">{item.ticker}</div>
              <div className="ec-item-info">
                <div className="ec-item-name" title={item.name}>{item.name}</div>
                <div className="ec-item-meta">市值 {item.marketCap} · 分析师 {item.numEstimates}人 · {epsInfo}</div>
              </div>
              <div className="ec-item-badges">
                <ResultBadge item={item} now={now} />
                {item.sector && item.sector !== '—' && <span className="ec-badge ec-badge-sector">{item.sector}</span>}
                {showTiming && <TimingBadge time={item.reportTime} confirmed={item.confirmed} />}
                {item.sp500 && <span className="ec-badge ec-badge-sp500">S&P 500</span>}
              </div>
              <button className="ec-note-btn" title="记录笔记" onClick={() => onOpenNote(item)}>📝</button>
            </div>
          );
        })}
      </div>
    </div>
  );
}
