import { useNavigate } from 'react-router';
import { modulePath } from '../../app/modules';
import { DATE_PARAM } from '../search/useOpenFromUrl';
import { IMPORTANCE_COLORS, type Importance } from '../calendar/calendarUtils';
import { REMINDER_DAYS, dayLabel, monthLabel } from './reminderUtils';
import { useReminders } from './useReminders';
import styles from './Reminders.module.css';

const calendarLink = (date: string) => `${modulePath('calendar')}?${DATE_PARAM}=${date}`;
const earningsLink = (date?: string) =>
  date ? `${modulePath('earnings-calendar')}?${DATE_PARAM}=${date}` : modulePath('earnings-calendar');

/** Home page card: market events and earnings of the user's US stocks in the next few days. */
export function RemindersCard() {
  const navigate = useNavigate();
  const { today, reminders } = useReminders();
  if (!reminders) return null;

  const { events, earnings, allEarnings, unfetchedMonths } = reminders;
  const empty = events.length === 0 && earnings.length === 0;

  return (
    <section className={styles.card} aria-label="近期提醒">
      <div className={styles.header}>
        <span className={styles.labelEn}>UPCOMING</span>
        <span className={styles.label}>近期提醒 · 未来 {REMINDER_DAYS} 天</span>
        <div className={styles.line} />
      </div>
      <div className={styles.body}>
        {empty && <div className={styles.muted}>未来 {REMINDER_DAYS} 天没有市场事件或关注的财报</div>}
        {events.length > 0 && (
          <ul className={styles.list} aria-label="市场事件">
            {events.map(ev => (
              <li key={`e${ev.id}`}>
                <button className={styles.item} onClick={() => navigate(calendarLink(ev.eventDate))}>
                  <span className={styles.day}>{dayLabel(ev.eventDate, today)}</span>
                  <span
                    className={styles.dot}
                    style={{ background: IMPORTANCE_COLORS[(ev.importance ?? 'LOW') as Importance] }}
                    aria-hidden
                  />
                  <span className={styles.kind}>事件</span>
                  <span className={styles.title}>{ev.title}</span>
                </button>
              </li>
            ))}
          </ul>
        )}
        {earnings.length > 0 && (
          <ul className={styles.list} aria-label="关注的财报">
            {earnings.map(({ entry, stock }) => (
              <li key={`r${entry.id}`}>
                <button className={styles.item} onClick={() => navigate(earningsLink(entry.entryDate))}>
                  <span className={styles.day}>{dayLabel(entry.entryDate, today)}</span>
                  <span className={styles.dot} aria-hidden />
                  <span className={styles.kind}>财报</span>
                  <span className={styles.title}>
                    <strong>{entry.ticker}</strong> {stock.name}
                    <span className={styles.meta}>{entry.reportTime}</span>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )}
        <div className={styles.footer}>
          {allEarnings > 0 && (
            <button className={styles.link} onClick={() => navigate(earningsLink())}>
              未来 {REMINDER_DAYS} 天共 {allEarnings} 家大盘股发布财报 →
            </button>
          )}
          {unfetchedMonths.length > 0 && (
            <button className={styles.link} onClick={() => navigate(earningsLink())}>
              {unfetchedMonths.map(monthLabel).join('、')}财报数据未拉取 →
            </button>
          )}
        </div>
      </div>
    </section>
  );
}
