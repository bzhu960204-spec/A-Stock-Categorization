import type { EarningsCalendarData, EarningsEntry } from '../../api';
import { WEEKDAYS_CN, filterBySector, toDateStr } from './earningsUtils';

interface EarningsGridProps {
  year: number;
  /** 0-based. */
  month: number;
  calendar: EarningsCalendarData['calendar'];
  sectors: ReadonlySet<string>;
  today: string;
  selectedDate: string | null;
  onSelect: (date: string | null) => void;
}

/** Sunday-first month grid; days with earnings show a count and the first three tickers. */
export function EarningsGrid({ year, month, calendar, sectors, today, selectedDate, onSelect }: Readonly<EarningsGridProps>) {
  const firstDay = new Date(year, month, 1).getDay();
  const days = new Date(year, month + 1, 0).getDate();

  return (
    <div className="ec-grid">
      {WEEKDAYS_CN.map(w => <div key={w} className="ec-weekday">{w}</div>)}
      {Array.from({ length: firstDay }, (_, i) => <div key={`e${i}`} className="ec-cell ec-cell-empty" />)}
      {Array.from({ length: days }, (_, i) => {
        const d = i + 1;
        const dateStr = toDateStr(year, month, d);
        const dow = new Date(year, month, d).getDay();
        const entries: EarningsEntry[] = filterBySector(calendar[dateStr] || [], sectors);
        const hasEarnings = entries.length > 0;

        const classes = ['ec-cell'];
        if ((dow === 0 || dow === 6) && !hasEarnings) classes.push('ec-weekend');
        if (hasEarnings) classes.push('ec-has-earnings');
        if (dateStr === today) classes.push('ec-today');
        if (dateStr === selectedDate) classes.push('ec-selected');

        return (
          <div
            key={dateStr}
            className={classes.join(' ')}
            onClick={hasEarnings ? () => onSelect(dateStr === selectedDate ? null : dateStr) : undefined}
          >
            <div className="ec-day-num">{d}</div>
            {hasEarnings && (
              <>
                <span className="ec-cell-count">{entries.length}</span>
                <div className="ec-cell-tickers">
                  {entries.slice(0, 3).map(e => <span key={e.id} className="ec-cell-ticker">{e.ticker}</span>)}
                </div>
                {entries.length > 3 && <div className="ec-cell-more">+{entries.length - 3} 更多</div>}
              </>
            )}
          </div>
        );
      })}
    </div>
  );
}
