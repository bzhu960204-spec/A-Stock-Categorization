import { useQuery } from '@tanstack/react-query';
import { getEarningsCalendar } from '../../api';
import { normalizeCalendar } from './earningsUtils';

// Kept apart from earningsQueries (which pulls in the Markdown converter for notes) so the home page can use it.
export const EARNINGS_KEY = ['earnings-calendar'] as const;
export const CALENDAR_KEY = [...EARNINGS_KEY, 'calendar'] as const;

export function useEarningsCalendar() {
  const query = useQuery({
    queryKey: CALENDAR_KEY,
    queryFn: async ({ signal }) => normalizeCalendar((await getEarningsCalendar(signal)).data),
  });
  return {
    data: query.data,
    loading: query.isPending,
    refreshing: query.isFetching,
    error: query.error,
    refetch: query.refetch,
  };
}
