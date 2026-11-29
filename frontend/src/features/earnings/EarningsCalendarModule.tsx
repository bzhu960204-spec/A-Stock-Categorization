import { useCallback, useMemo, useState } from 'react';
import { getErrorMessage } from '../../api';
import { DATE_PARAM, useConsumeParam } from '../search/useOpenFromUrl';
import {
  MONTHS_CN,
  filterBySector,
  monthSectors,
  nearestUpcomingDate,
  normalizeCalendar,
  shiftMonth,
  toDateStr,
} from './earningsUtils';
import { useEarningsCalendar, useEarningsRefresh } from './earningsQueries';
import { EarningsGrid } from './EarningsGrid';
import { EarningsDetailPanel } from './EarningsDetailPanel';
import { NoteModal } from './NoteModal';
import styles from './Earnings.module.css';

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

  // Home page reminders: ?date=YYYY-MM-DD shows that month with the day selected (instead of the nearest date).
  const showDate = useCallback((value: string) => {
    const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
    if (!m) return;
    setView({ year: Number(m[1]), month: Number(m[2]) - 1 });
    setSelectedDate(value);
    setSectors(new Set());
    setAutoSelected(true);
  }, []);
  useConsumeParam(DATE_PARAM, showDate);

  const { year, month } = view;
  const today = toDateStr(now.getFullYear(), now.getMonth(), now.getDate());
  const fetchedAt = data.monthsFetched[`${year}-${String(month + 1).padStart(2, '0')}`];
  const sectorOptions = useMemo(() => monthSectors(data.calendar, year, month), [data.calendar, year, month]);
  const selectedEntries = selectedDate ? filterBySector(data.calendar[selectedDate] || [], sectors) : [];

  const error =
    refresh.error ||
    (calendarQuery.error && !calendarQuery.refreshing ? getErrorMessage(calendarQuery.error, '加载失败') : '');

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
    <div className={styles.root}>
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome}>
            ← 返回
          </button>
          <h1 className="app-title">财报日历</h1>
        </div>
        <div className="header-right">
          <button
            className="cal-btn cal-btn-ghost"
            onClick={reload}
            disabled={calendarQuery.refreshing || refresh.fetching}
          >
            ↻ 刷新
          </button>
          <button
            className="cal-btn cal-btn-primary"
            onClick={() => refresh.start(year, month)}
            disabled={refresh.fetching}
          >
            {refresh.fetching ? '拉取中…' : '⬇ 拉取本月数据'}
          </button>
        </div>
      </header>

      <div className={styles.content}>
        {calendarQuery.loading ? (
          <div className={styles.loading}>加载中…</div>
        ) : (
          <>
            {progress.active && (
              <div className={styles.progressBox}>
                <div className={styles.progressLabel}>
                  <span>{progress.text}</span>
                  <span className={styles.progressPct}>{progress.pct}%</span>
                </div>
                <div className={styles.progressTrack}>
                  <div className={styles.progressFill} style={{ width: `${progress.pct}%` }} />
                </div>
                <div className={styles.progressSub}>{progress.sub}</div>
              </div>
            )}

            {error && (
              <div className={styles.error}>
                {error}
                <button onClick={reload}>重试</button>
              </div>
            )}

            <div className={styles.monthNav}>
              <button onClick={() => goTo(shiftMonth(year, month, -1))}>‹ 上月</button>
              <span className={styles.monthLabel}>
                {year}年 {MONTHS_CN[month]}
              </span>
              <button onClick={() => goTo(shiftMonth(year, month, 1))}>下月 ›</button>
              <button onClick={() => goTo({ year: now.getFullYear(), month: now.getMonth() })}>今天</button>
            </div>
            <div className={styles.monthStatus}>
              {fetchedAt ? (
                <span className={styles.fetched}>✓ 已拉取 · 更新于 {new Date(fetchedAt).toLocaleString('zh-CN')}</span>
              ) : (
                <span className={styles.notFetched}>⚠ 本月尚未拉取数据，点击「拉取本月数据」获取</span>
              )}
            </div>

            {sectorOptions.length > 0 && (
              <div className={styles.sectorFilter}>
                <span className={styles.sectorLabel}>板块:</span>
                <span
                  className={`${styles.sectorPill}${sectors.size === 0 ? ' active' : ''}`}
                  onClick={() => setSectors(new Set())}
                >
                  全部
                </span>
                {sectorOptions.map(s => (
                  <span
                    key={s}
                    className={`${styles.sectorPill}${sectors.has(s) ? ' active' : ''}`}
                    onClick={() => toggleSector(s)}
                  >
                    {s}
                  </span>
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
