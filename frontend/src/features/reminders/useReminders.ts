import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getMarketEventsInRange } from '../../api';
import { useEarningsCalendar } from '../earnings/earningsCalendarQuery';
import { fetchStockList, stockListKey } from '../stocks/stockQueries';
import { buildReminders, reminderWindow, type Reminders } from './reminderUtils';

const ALL_STOCKS = { archived: false, keyword: '', categoryIds: new Set<number>(), mode: 'union' } as const;

/**
 * Upcoming market events and earnings of the user's US stocks. The earnings calendar and the stock list share their
 * modules' caches. `null` until the events and the earnings calendar have loaded (or when both failed).
 */
export function useReminders(): { today: Date; reminders: Reminders | null } {
  const [today] = useState(() => new Date());
  const range = useMemo(() => reminderWindow(today), [today]);

  const events = useQuery({
    queryKey: ['reminders', 'events', range.from, range.to],
    queryFn: async () => (await getMarketEventsInRange(range.from, range.to)).data,
    staleTime: 60_000,
  });
  const calendar = useEarningsCalendar();
  const stocks = useQuery({
    queryKey: stockListKey(ALL_STOCKS),
    queryFn: ({ signal }) => fetchStockList(ALL_STOCKS, signal),
  });

  const reminders = useMemo(() => {
    const settled = (events.data || events.isError) && (calendar.data || calendar.error);
    if (!settled || (events.isError && calendar.error)) return null;
    return buildReminders(range, events.data ?? [], calendar.data, stocks.data ?? []);
  }, [range, events.data, events.isError, calendar.data, calendar.error, stocks.data]);

  return { today, reminders };
}
