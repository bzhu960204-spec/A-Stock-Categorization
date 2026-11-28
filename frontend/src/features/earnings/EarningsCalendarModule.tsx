import { useMemo, useState } from 'react';
import { getErrorMessage } from '../../api';
import {
  MONTHS_CN, filterBySector, monthSectors, nearestUpcomingDate, normalizeCalendar, shiftMonth, toDateStr,
} from './earningsUtils';
import { useEarningsCalendar, useEarningsRefresh } from './earningsQueries';
import { EarningsGrid } from './EarningsGrid';
import { EarningsDetailPanel } from './EarningsDetailPanel';
import { NoteModal } from './NoteModal';
import './EarningsCalendarModule.css';

interface EarningsCalendarModuleProps {
  onGoHome: () => void;
}

const EMPTY_DATA = normalizeCalendar(undefined);

export default function EarningsCalendarModule({ onGoHome }: EarningsCalendarModuleProps) {
  const [now] = useState(() => new Date());
  const calendarQuery = useEarningsCalendar();
  const refresh = useEarningsRefresh();
  const data = calendarQuery.data ?? EMPTY_DATA;

  const [view, setView] = useState({ year: now.getFullYear(), month: now.getMonth() });
  const [selectedDate, setSelectedDate] = useState<string | null>(null);
  const [sectors, setSectors] = useState<ReadonlySet<string>>(new Set());
  const [note, setNote] = useState<{ ticker: string; date: string } | null>(null);

  // Once the first load arrives, select the nearest upcoming date in this month (adjusting state during render).
  const [autoSelected, setAutoSelected] = useState(false);
  if (!autoSelected && calendarQuery.data) {
    setAutoSelected(true);
    setSelectedDate(nearestUpcomingDate(calendarQuery.data.calendar, now));
  }

  const { year, month } = view;
  const today = toDateStr(now.getFullYear(), now.getMonth(), now.getDate());
  const fetchedAt = data.monthsFetched[`${year}-${String(month + 1).padStart(2, '0')}`];
  const sectorOptions = useMemo(() => monthSectors(data.calendar, year, month), [data.calendar, year, month]);
  const selectedEntries = selectedDate ? filterBySector(data.calendar[selectedDate] || [], sectors) : [];

  const error = refresh.error
    || (calendarQuery.error && !calendarQuery.refreshing ? getErrorMessage(calendarQuery.error, '加载失败') : '');

  const reload = () => {
    refresh.clearError();
    void calendarQuery.refetch();
  };

  const goTo = (next: { year: number; month: number }) => {
    setView(next);
    setSelectedDate(null);
    setSectors(new Set());
  };

  const toggleSector = (sector: string) => {
    setSectors(prev => {
      const next = new Set(prev);
      if (next.has(sector)) next.delete(sector);
      else next.add(sector);
      return next;
    });
  };

  const { progress } = refresh;

  return (
    <div className="ec-root">
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome}>← 返回</button>
          <h1 className="app-title">财报日历</h1>
        </div>
        <div className="header-right">
          <button className="cal-btn cal-btn-ghost" onClick={reload} disabled={calendarQuery.refreshing || refresh.fetching}>↻ 刷新</button>
          <button className="cal-btn cal-btn-primary" onClick={() => refresh.start(year, month)} disabled={refresh.fetching}>
            {refresh.fetching ? '拉取中…' : '⬇ 拉取本月数据'}
          </button>
        </div>
      </header>

      <div className="ec-content">
        {calendarQuery.loading ? (
          <div className="ec-loading">加载中…</div>
        ) : (
          <>
            {progress.active && (
              <div className="ec-progress-box">
                <div className="ec-progress-label">
                  <span>{progress.text}</span>
                  <span className="ec-progress-pct">{progress.pct}%</span>
                </div>
                <div className="ec-progress-track">
                  <div className="ec-progress-fill" style={{ width: `${progress.pct}%` }} />
                </div>
                <div className="ec-progress-sub">{progress.sub}</div>
              </div>
            )}

            {error && <div className="ec-error">{error}<button onClick={reload}>重试</button></div>}

            <div className="ec-month-nav">
              <button onClick={() => goTo(shiftMonth(year, month, -1))}>‹ 上月</button>
              <span className="ec-month-label">{year}年 {MONTHS_CN[month]}</span>
              <button onClick={() => goTo(shiftMonth(year, month, 1))}>下月 ›</button>
              <button onClick={() => goTo({ year: now.getFullYear(), month: now.getMonth() })}>今天</button>
            </div>
            <div className="ec-month-status">
              {fetchedAt
                ? <span className="ec-fetched">✓ 已拉取 · 更新于 {new Date(fetchedAt).toLocaleString('zh-CN')}</span>
                : <span className="ec-not-fetched">⚠ 本月尚未拉取数据，点击「拉取本月数据」获取</span>}
            </div>

            {sectorOptions.length > 0 && (
              <div className="ec-sector-filter">
                <span className="ec-sector-label">板块:</span>
                <span className={`ec-sector-pill${sectors.size === 0 ? ' active' : ''}`} onClick={() => setSectors(new Set())}>全部</span>
                {sectorOptions.map(s => (
                  <span key={s} className={`ec-sector-pill${sectors.has(s) ? ' active' : ''}`} onClick={() => toggleSector(s)}>{s}</span>
                ))}
              </div>
            )}

            <EarningsGrid
              year={year}
              month={month}
              calendar={data.calendar}
              sectors={sectors}
              today={today}
              selectedDate={selectedDate}
              onSelect={setSelectedDate}
            />

            {selectedDate && selectedEntries.length > 0 && (
              <EarningsDetailPanel
                date={selectedDate}
                entries={selectedEntries}
                now={now}
                onOpenNote={item => setNote({ ticker: item.ticker, date: item.entryDate })}
                onClose={() => setSelectedDate(null)}
              />
            )}
          </>
        )}
      </div>

      {note && <NoteModal ticker={note.ticker} date={note.date} onClose={() => setNote(null)} />}
    </div>
  );
}
