import { useCallback, useMemo, useState } from 'react';
import { getErrorMessage, type MarketEvent } from '../../api';
import { useToast } from '../../shared/ui/feedback/useFeedback';
import {
  EMPTY_EVENT_FORM,
  MONTHS,
  eventToForm,
  groupByDay,
  parseImportEvents,
  shiftMonth,
  toDateStr,
  type EventFormData,
} from './calendarUtils';
import { useCalendarApi, useMonthEvents } from './calendarQueries';
import { EventModal } from './EventModal';
import { ImportModal, type ImportMode } from './ImportModal';
import { MonthGrid } from './MonthGrid';
import { DayEventsPanel } from './DayEventsPanel';
import { DATE_PARAM, useConsumeParam } from '../search/useOpenFromUrl';
import styles from './Calendar.module.css';

interface CalendarModuleProps {
  onGoHome: () => void;
}

type EditorState = { kind: 'new'; date: string } | { kind: 'edit'; event: MarketEvent } | null;

export default function CalendarModule({ onGoHome }: CalendarModuleProps) {
  const toast = useToast();
  const api = useCalendarApi();
  const [now] = useState(() => new Date());
  const [view, setView] = useState({ year: now.getFullYear(), month: now.getMonth() + 1 });
  const [selectedDay, setSelectedDay] = useState<number | null>(null);
  const [editor, setEditor] = useState<EditorState>(null);

  const [showImport, setShowImport] = useState(false);
  const [importing, setImporting] = useState(false);
  const [importError, setImportError] = useState('');
  const [importResult, setImportResult] = useState<{ ok: number; skipped: number } | null>(null);

  // Ctrl+K palette: ?date=YYYY-MM-DD shows that month with the day selected.
  const showDate = useCallback((value: string) => {
    const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
    if (!m) return;
    setView({ year: Number(m[1]), month: Number(m[2]) });
    setSelectedDay(Number(m[3]));
  }, []);
  useConsumeParam(DATE_PARAM, showDate);

  const { year, month } = view;
  const { events, loading } = useMonthEvents(year, month);
  const eventsByDay = useMemo(() => groupByDay(events), [events]);
  const today = toDateStr(now.getFullYear(), now.getMonth() + 1, now.getDate());

  /** Changing the displayed month clears the day selection unless a day is given. */
  const goTo = (next: { year: number; month: number }, day: number | null = null) => {
    setView(next);
    setSelectedDay(day);
  };

  /** Runs a write; on failure keeps the form open and shows the backend message. */
  const attempt = async (op: () => Promise<unknown>, failMessage: string) => {
    try {
      await op();
      return true;
    } catch (err) {
      toast.error(getErrorMessage(err, failMessage));
      return false;
    }
  };

  const saveEvent = async (data: EventFormData) => {
    if (!editor) return;
    const ok =
      editor.kind === 'new'
        ? await attempt(() => api.create(data), '保存失败，请重试。')
        : await attempt(() => api.update(editor.event.id, data), '保存失败，请重试。');
    if (ok) setEditor(null);
  };

  const importText = async (text: string, mode: ImportMode) => {
    setImportError('');
    setImportResult(null);
    let parsed: ReturnType<typeof parseImportEvents>;
    try {
      parsed = parseImportEvents(text);
    } catch (err) {
      setImportError(err instanceof Error ? err.message : '解析失败，请检查 JSON 格式');
      return;
    }
    setImporting(true);
    try {
      await api.importEvents(parsed.valid, mode);
      setImportResult({ ok: parsed.valid.length, skipped: parsed.skipped.length });
      setShowImport(false);
    } catch (err) {
      setImportError(getErrorMessage(err, '导入失败，请重试。'));
    } finally {
      setImporting(false);
    }
  };

  return (
    <div className={styles.root}>
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome}>
            ← 返回
          </button>
          <h1 className="app-title">市场日历</h1>
        </div>
        <div className="header-right">
          {importResult && (
            <span className={`${styles.importFeedback} ${styles.importOk}`}>
              ✓ 导入 {importResult.ok} 条{importResult.skipped > 0 && `，跳过 ${importResult.skipped} 条`}
              <button className={styles.importDismiss} onClick={() => setImportResult(null)}>
                ✕
              </button>
            </span>
          )}
          <button
            className="cal-btn cal-btn-ghost"
            onClick={() => {
              setShowImport(true);
              setImportError('');
            }}
          >
            ⬆ 导入 JSON
          </button>
          <button
            className="cal-btn cal-btn-primary"
            onClick={() => setEditor({ kind: 'new', date: toDateStr(year, month, 1) })}
          >
            ＋ 新建事件
          </button>
        </div>
      </header>

      <div className={styles.content}>
        <div className={styles.main}>
          <div className={styles.nav}>
            <button className={styles.navBtn} onClick={() => goTo(shiftMonth(year, month, -1))}>
              ‹
            </button>
            <div className={styles.navTitle}>
              <select
                className={styles.navSelect}
                value={year}
                onChange={e => goTo({ year: Number(e.target.value), month })}
              >
                {Array.from({ length: 21 }, (_, i) => now.getFullYear() - 5 + i).map(y => (
                  <option key={y} value={y}>
                    {y}年
                  </option>
                ))}
              </select>
              <select
                className={styles.navSelect}
                value={month}
                onChange={e => goTo({ year, month: Number(e.target.value) })}
              >
                {MONTHS.map((label, i) => (
                  <option key={i + 1} value={i + 1}>
                    {label}
                  </option>
                ))}
              </select>
            </div>
            <button className={styles.navBtn} onClick={() => goTo(shiftMonth(year, month, 1))}>
              ›
            </button>
            <button
              className={`cal-btn cal-btn-ghost ${styles.todayBtn}`}
              onClick={() => goTo({ year: now.getFullYear(), month: now.getMonth() + 1 }, now.getDate())}
            >
              今天
            </button>
            {loading && <span className={styles.loadingInline}>加载中…</span>}
          </div>

          <MonthGrid
            year={year}
            month={month}
            eventsByDay={eventsByDay}
            selectedDay={selectedDay}
            today={today}
            onSelectDay={setSelectedDay}
          />
        </div>

        {selectedDay !== null && (
          <DayEventsPanel
            title={`${year}年${month}月${selectedDay}日`}
            events={eventsByDay.get(selectedDay) ?? []}
            onAdd={() => setEditor({ kind: 'new', date: toDateStr(year, month, selectedDay) })}
            onEdit={event => setEditor({ kind: 'edit', event })}
            onDelete={ev => void attempt(() => api.remove(ev.id), '删除失败，请重试。')}
            onClose={() => setSelectedDay(null)}
          />
        )}
      </div>

      {showImport && (
        <ImportModal
          onImport={importText}
          onCancel={() => {
            setShowImport(false);
            setImportError('');
          }}
          importing={importing}
          error={importError}
        />
      )}

      {editor && (
        <EventModal
          title={editor.kind === 'new' ? '添加事件' : '编辑事件'}
          initial={editor.kind === 'new' ? { ...EMPTY_EVENT_FORM, eventDate: editor.date } : eventToForm(editor.event)}
          onSave={saveEvent}
          onCancel={() => setEditor(null)}
        />
      )}
    </div>
  );
}
