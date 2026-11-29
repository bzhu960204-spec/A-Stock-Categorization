import { queryOptions, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ackAllMvAlerts,
  ackMvAlert,
  getMarketEventsInRange,
  getMvAlertRules,
  getMvAlerts,
  getMvCatalog,
  getMvDashboard,
  getMvDecomposition,
  getMvFactsetReports,
  getMvFreshness,
  getMvManualSeries,
  getMvUnreadCount,
  getMvImpliedReturn,
  getMvMarkets,
  getMvPbRoeScatter,
  getMvSeries,
  getMvSyncStatus,
  getMvTemperatureCommon,
  getMvTemperatureHistory,
  type MvWindow,
} from '../../api';

/** Every market-valuation query key starts with this, so one invalidateQueries({ queryKey: MV_KEY }) refreshes all of them. */
export const MV_KEY = ['market-valuation'] as const;
export const MV_SYNC_STATUS_KEY = [...MV_KEY, 'sync-status'] as const;

const TEN_MINUTES = 10 * 60_000;
const FIVE_MINUTES = 5 * 60_000;
/** C12: the catalog only changes through this UI or a sync, both of which invalidate it (see liquidityQueries.ts). */
const NEVER = Infinity;
const SYNC_POLL_MS = 2000;
/** While idle, still poll slowly so a scheduled/other-tab sync shows up without a manual refresh. */
const SYNC_IDLE_POLL_MS = 30_000;

// Options objects (not just hooks) so the AI summary can fetch the same data on demand through the query cache.
export const mvDashboardOptions = (window: MvWindow) =>
  queryOptions({
    queryKey: [...MV_KEY, 'dashboard', window],
    queryFn: () => getMvDashboard(window).then(r => r.data),
    staleTime: TEN_MINUTES,
  });

export const mvCatalogOptions = () =>
  queryOptions({
    queryKey: [...MV_KEY, 'catalog'],
    queryFn: () => getMvCatalog().then(r => r.data),
    staleTime: NEVER,
  });

export const mvMarketsOptions = () =>
  queryOptions({
    queryKey: [...MV_KEY, 'markets'],
    queryFn: () => getMvMarkets().then(r => r.data),
    staleTime: TEN_MINUTES,
  });

export const mvDecompositionOptions = () =>
  queryOptions({
    queryKey: [...MV_KEY, 'decomposition'],
    queryFn: () => getMvDecomposition().then(r => r.data),
    staleTime: TEN_MINUTES,
  });

export const useMvDashboard = (window: MvWindow) => useQuery(mvDashboardOptions(window));

export const useMvTemperatureCommon = (window: MvWindow, enabled: boolean) =>
  useQuery({
    queryKey: [...MV_KEY, 'temperature-common', window],
    queryFn: () => getMvTemperatureCommon(window).then(r => r.data),
    enabled,
    staleTime: TEN_MINUTES,
  });
/** Several seconds on the first request of the day, so only fetched once the history panel is opened. */
export const useMvTemperatureHistory = (window: MvWindow, enabled: boolean) =>
  useQuery({
    queryKey: [...MV_KEY, 'temperature-history', window],
    queryFn: () => getMvTemperatureHistory(window).then(r => r.data),
    enabled,
    staleTime: TEN_MINUTES,
  });

export const useMvImpliedReturn = () =>
  useQuery({
    queryKey: [...MV_KEY, 'implied-return'],
    queryFn: () => getMvImpliedReturn().then(r => r.data),
    staleTime: TEN_MINUTES,
  });
export const useMvCatalog = () => useQuery(mvCatalogOptions());
export const useMvMarkets = () => useQuery(mvMarketsOptions());
export const useMvDecomposition = () => useQuery(mvDecompositionOptions());

/** `window` makes the backend return percentile-basis statistics next to the points. */
export const useMvSeries = (codes: string[], from: string, to: string, window?: MvWindow) =>
  useQuery({
    queryKey: [...MV_KEY, 'series', codes, from, to, window],
    queryFn: () => getMvSeries(codes, from, to, window).then(r => r.data),
    enabled: codes.length > 0,
    staleTime: FIVE_MINUTES,
  });

export const useMvScatter = () =>
  useQuery({
    queryKey: [...MV_KEY, 'scatter'],
    queryFn: () => getMvPbRoeScatter().then(r => r.data),
    staleTime: TEN_MINUTES,
  });

export const useMvEvents = (from: string, to: string, enabled: boolean) =>
  useQuery({
    queryKey: [...MV_KEY, 'events', from, to],
    queryFn: () => getMarketEventsInRange(from, to).then(r => r.data),
    enabled,
    staleTime: FIVE_MINUTES,
  });

/** Polls every 2 seconds while a sync is running, every 30 seconds otherwise. */
export const useMvSyncStatus = () =>
  useQuery({
    queryKey: MV_SYNC_STATUS_KEY,
    queryFn: () => getMvSyncStatus().then(r => r.data),
    staleTime: 0,
    refetchInterval: query => (query.state.data?.running ? SYNC_POLL_MS : SYNC_IDLE_POLL_MS),
  });

export const useMvFactsetReports = (limit = 30) =>
  useQuery({
    queryKey: [...MV_KEY, 'factset-reports', limit],
    queryFn: () => getMvFactsetReports(limit).then(r => r.data),
  });

export const useMvFreshness = () =>
  useQuery({
    queryKey: [...MV_KEY, 'freshness'],
    queryFn: () => getMvFreshness().then(r => r.data),
    staleTime: TEN_MINUTES,
  });

export const useMvManualSeries = () =>
  useQuery({
    queryKey: [...MV_KEY, 'manual-series'],
    queryFn: () => getMvManualSeries().then(r => r.data),
  });

/** The home page badge is outside MV_KEY: it is requested before the module is opened (like the radar's). */
export const MV_UNREAD_KEY = ['mv-unread-count'] as const;

export const useMvUnreadCount = () =>
  useQuery({
    queryKey: MV_UNREAD_KEY,
    queryFn: () => getMvUnreadCount().then(r => r.data.count),
    staleTime: 0,
    retry: false,
  });

/** Unread alerts for the home badge tooltip; only fetched while there is something unread. */
export const useMvUnreadAlerts = (enabled: boolean) =>
  useQuery({
    queryKey: [...MV_UNREAD_KEY, 'list'],
    queryFn: () => getMvAlerts(true, 20).then(r => r.data),
    enabled,
    retry: false,
  });

export const useMvAlerts = () =>
  useQuery({
    queryKey: [...MV_KEY, 'alerts'],
    queryFn: () => getMvAlerts().then(r => r.data),
  });

export const useMvAlertRules = () =>
  useQuery({
    queryKey: [...MV_KEY, 'alert-rules'],
    queryFn: () => getMvAlertRules().then(r => r.data),
  });

/** Every alert action refreshes the module's lists and the home badge. */
export function useMvAlertMutation<V>(action: (variables: V) => Promise<unknown>) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: action,
    onSuccess: () =>
      Promise.all([
        queryClient.invalidateQueries({ queryKey: [...MV_KEY, 'alerts'] }),
        queryClient.invalidateQueries({ queryKey: [...MV_KEY, 'alert-rules'] }),
        queryClient.invalidateQueries({ queryKey: MV_UNREAD_KEY }),
      ]),
  });
}

export const useAckMvAlert = () => useMvAlertMutation((id: number) => ackMvAlert(id));
export const useAckAllMvAlerts = () => useMvAlertMutation<void>(() => ackAllMvAlerts());
