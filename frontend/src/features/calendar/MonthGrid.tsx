import type { MarketEvent } from '../../api';
import { IMPORTANCE_COLORS, WEEKDAYS, dayDotColor, monthGrid, toDateStr } from './calendarUtils';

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
    <div className="cal-grid-wrap">
      <div className="cal-grid">
        {WEEKDAYS.map(d => <div key={d} className="cal-weekday">{d}</div>)}

        {Array.from({ length: cells }, (_, i) => {
          const day = i - offset + 1;
          if (day < 1 || day > days) return <div key={i} className="cal-cell cal-cell-empty" />;
          const dayEvents = eventsByDay.get(day) ?? [];
          const classes = ['cal-cell'];
          if (toDateStr(year, month, day) === today) classes.push('cal-cell-today');
          if (day === selectedDay) classes.push('cal-cell-selected');

          return (
            <div key={i} className={classes.join(' ')} onClick={() => onSelectDay(day === selectedDay ? null : day)}>
              <div className="cal-cell-header">
                <span className="cal-day-num">{day}</span>
                {dayEvents.length > 0 && <span className="cal-dot" style={{ background: dayDotColor(dayEvents) }} />}
              </div>
              <div className="cal-cell-events">
                {dayEvents.slice(0, 2).map(ev => (
                  <div key={ev.id} className="cal-chip" style={{ borderLeftColor: IMPORTANCE_COLORS[ev.importance ?? 'LOW'] }}>
                    {ev.title}
                  </div>
                ))}
                {dayEvents.length > 2 && <div className="cal-chip cal-chip-more">+{dayEvents.length - 2}</div>}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
