import type { MarketEvent } from '../../api';
import { IMPORTANCE_COLORS, WEEKDAYS, dayDotColor, monthGrid, toDateStr } from './calendarUtils';
import styles from './Calendar.module.css';

interface MonthGridProps {
  year: number;
  month: number;
  eventsByDay: ReadonlyMap<number, MarketEvent[]>;
  selectedDay: number | null;
  today: string;
  /** Clicking the selected day again deselects it. */
  onSelectDay: (day: number | null) => void;
}

/** Monday-first month grid; each day shows an importance dot and up to two event chips. */
export function MonthGrid({ year, month, eventsByDay, selectedDay, today, onSelectDay }: Readonly<MonthGridProps>) {
  const { offset, days, cells } = monthGrid(year, month);

  return (
    <div className={styles.gridWrap}>
      <div className={styles.grid}>
        {WEEKDAYS.map(d => (
          <div key={d} className={styles.weekday}>
            {d}
          </div>
        ))}

        {Array.from({ length: cells }, (_, i) => {
          const day = i - offset + 1;
          if (day < 1 || day > days) return <div key={i} className={`${styles.cell} ${styles.cellEmpty}`} />;
          const dayEvents = eventsByDay.get(day) ?? [];
          const classes = [styles.cell];
          if (toDateStr(year, month, day) === today) classes.push(styles.cellToday);
          if (day === selectedDay) classes.push(styles.cellSelected);

          return (
            <div key={i} className={classes.join(' ')} onClick={() => onSelectDay(day === selectedDay ? null : day)}>
              <div className={styles.cellHeader}>
                <span className={styles.dayNum}>{day}</span>
                {dayEvents.length > 0 && <span className={styles.dot} style={{ background: dayDotColor(dayEvents) }} />}
              </div>
              <div className={styles.cellEvents}>
                {dayEvents.slice(0, 2).map(ev => (
                  <div
                    key={ev.id}
                    className={styles.chip}
                    style={{ borderLeftColor: IMPORTANCE_COLORS[ev.importance ?? 'LOW'] }}
                  >
                    {ev.title}
                  </div>
                ))}
                {dayEvents.length > 2 && (
                  <div className={`${styles.chip} ${styles.chipMore}`}>+{dayEvents.length - 2}</div>
                )}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
