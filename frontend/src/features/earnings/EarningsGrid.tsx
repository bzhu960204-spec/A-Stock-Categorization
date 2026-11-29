import type { EarningsCalendarData, EarningsEntry } from '../../api';
import { WEEKDAYS_CN, filterBySector, toDateStr } from './earningsUtils';
import styles from './Earnings.module.css';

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
export function EarningsGrid({
  year,
  month,
  calendar,
  sectors,
  today,
  selectedDate,
  onSelect,
}: Readonly<EarningsGridProps>) {
  const firstDay = new Date(year, month, 1).getDay();
  const days = new Date(year, month + 1, 0).getDate();

  return (
    <div className={styles.grid}>
      {WEEKDAYS_CN.map(w => (
        <div key={w} className={styles.weekday}>
          {w}
        </div>
      ))}
      {Array.from({ length: firstDay }, (_, i) => (
        <div key={`e${i}`} className={`${styles.cell} ${styles.cellEmpty}`} />
      ))}
      {Array.from({ length: days }, (_, i) => {
        const d = i + 1;
        const dateStr = toDateStr(year, month, d);
        const dow = new Date(year, month, d).getDay();
        const entries: EarningsEntry[] = filterBySector(calendar[dateStr] || [], sectors);
        const hasEarnings = entries.length > 0;

        const classes = [styles.cell];
        if ((dow === 0 || dow === 6) && !hasEarnings) classes.push(styles.weekend);
        if (hasEarnings) classes.push(styles.hasEarnings);
        if (dateStr === today) classes.push(styles.today);
        if (dateStr === selectedDate) classes.push(styles.selected);

        return (
          <div
            key={dateStr}
            className={classes.join(' ')}
            onClick={hasEarnings ? () => onSelect(dateStr === selectedDate ? null : dateStr) : undefined}
          >
            <div className={styles.dayNum}>{d}</div>
            {hasEarnings && (
              <>
                <span className={styles.cellCount}>{entries.length}</span>
                <div className={styles.cellTickers}>
                  {entries.slice(0, 3).map(e => (
                    <span key={e.id} className={styles.cellTicker}>
                      {e.ticker}
                    </span>
                  ))}
                </div>
                {entries.length > 3 && <div className={styles.cellMore}>+{entries.length - 3} 更多</div>}
              </>
            )}
          </div>
        );
      })}
    </div>
  );
}
