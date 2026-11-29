import { useCallback, useMemo } from 'react';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import { getCategories, getStock, getStockTimeline, type StockSummary } from '../../api';
import {
  CATEGORIES_KEY,
  STOCKS_KEY,
  fetchStockList,
  stockDetailKey,
  stockListKey,
  toStockSummary,
  type StockListParams,
} from './stockQueries';

/**
 * Stock list (summaries) for the current filters. Each filter combination is its own
 * query, so a slow response for an older keyword can never overwrite the
 * list for the current one; superseded requests are aborted.
 */
export function useStockList(params: StockListParams) {
  const query = useQuery({
    queryKey: stockListKey(params),
    queryFn: ({ signal }) => fetchStockList(params, signal),
    // Keep showing the previous list while the next filter result loads (no flash of empty table).
    placeholderData: keepPreviousData,
  });
  return {
    stocks: query.data ?? EMPTY,
    isLoading: query.isPending,
    error: query.error,
  };
}

const EMPTY: StockSummary[] = [];

/** Cache helpers that keep every cached stock list consistent after a write. */
export function useStockCache() {
  const queryClient = useQueryClient();

  const patchStock = useCallback(
    (updated: StockSummary) => {
      // Write endpoints return the full record; list caches keep summaries only.
      const summary = toStockSummary(updated);
      queryClient.setQueriesData<StockSummary[]>({ queryKey: STOCKS_KEY }, list =>
        list?.map(s => (s.id === summary.id ? summary : s)),
      );
    },
    [queryClient],
  );

  const removeStock = useCallback(
    (id: number) => {
      queryClient.setQueriesData<StockSummary[]>({ queryKey: STOCKS_KEY }, list => list?.filter(s => s.id !== id));
      // Other views (e.g. archive vs. active) need the stock to show up, so refetch them in the background.
      void queryClient.invalidateQueries({ queryKey: STOCKS_KEY });
    },
    [queryClient],
  );

  const refreshStocks = useCallback(() => queryClient.invalidateQueries({ queryKey: STOCKS_KEY }), [queryClient]);

  const refreshCategories = useCallback(
    () => queryClient.invalidateQueries({ queryKey: CATEGORIES_KEY }),
    [queryClient],
  );

  return useMemo(
    () => ({ patchStock, removeStock, refreshStocks, refreshCategories }),
    [patchStock, removeStock, refreshStocks, refreshCategories],
  );
}

export function useCategories() {
  const query = useQuery({
    queryKey: CATEGORIES_KEY,
    queryFn: async ({ signal }) => (await getCategories(signal)).data,
  });
  return { categories: query.data ?? EMPTY_CATEGORIES, error: query.error };
}

const EMPTY_CATEGORIES: never[] = [];

export function useStockDetail(stockId: number) {
  const query = useQuery({
    queryKey: stockDetailKey(stockId),
    queryFn: async ({ signal }) => (await getStock(stockId, signal)).data,
    // The profile can be edited elsewhere (e.g. basic info); always load it fresh when opened.
    staleTime: 0,
    gcTime: 0,
  });
  return { stock: query.data, error: query.error };
}

export function useStockTimeline(stockId: number | null) {
  const query = useQuery({
    queryKey: ['stock-timeline', stockId],
    queryFn: async ({ signal }) => (await getStockTimeline(stockId!, signal)).data,
    enabled: stockId != null,
    // The timeline changes with every edit; always fetch fresh when opened.
    staleTime: 0,
    gcTime: 0,
  });
  return { entries: query.data ?? [], loading: query.isFetching, error: query.error };
}
