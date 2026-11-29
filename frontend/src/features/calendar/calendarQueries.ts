import { useQuery, useQueryClient, type Query } from '@tanstack/react-query';
import { createMarketEvent, deleteMarketEvent, getMarketEvents, updateMarketEvent, type MarketEvent } from '../../api';
import type { EventFormData } from './calendarUtils';

const CALENDAR_KEY = ['market-events'] as const;
const monthKey = (year: number, month: number) => [...CALENDAR_KEY, year, month] as const;

/**
 * The liquidity and market-valuation charts overlay market events under
 * `[<module>, 'events', from, to]`; they must refetch after calendar edits too.
 */
const isEventOverlay = (q: Query) => q.queryKey[1] === 'events';

const EMPTY: MarketEvent[] = [];

export function useMonthEvents(year: number, month: number) {
  const query = useQuery({
    queryKey: monthKey(year, month),
    queryFn: async ({ signal }) => (await getMarketEvents(year, month, signal)).data,
  });
  return { events: query.data ?? EMPTY, loading: query.isFetching };
}

export function useCalendarApi() {
  const queryClient = useQueryClient();
  const refresh = () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: CALENDAR_KEY }),
      queryClient.invalidateQueries({ predicate: isEventOverlay }),
    ]);

  return {
    create: async (data: EventFormData) => {
      await createMarketEvent(data);
      await refresh();
    },
    update: async (id: number, data: EventFormData) => {
      await updateMarketEvent(id, data);
      await refresh();
    },
    remove: async (id: number) => {
      await deleteMarketEvent(id);
      await refresh();
    },
    /**
     * Imports events one by one. In `replace` mode, existing events on any
     * date present in the import are deleted first.
     */
    importEvents: async (events: readonly EventFormData[], mode: 'append' | 'replace') => {
      try {
        if (mode === 'replace' && events.length > 0) {
          const dates = new Set(events.map(e => e.eventDate));
          const months = new Set(events.map(e => e.eventDate.slice(0, 7)));
          for (const ym of months) {
            const [y, m] = ym.split('-').map(Number);
            for (const ev of (await getMarketEvents(y, m)).data) {
              if (dates.has(ev.eventDate)) await deleteMarketEvent(ev.id);
            }
          }
        }
        for (const ev of events) await createMarketEvent(ev);
      } finally {
        // Even a partial import changed data.
        await refresh();
      }
    },
  };
}
