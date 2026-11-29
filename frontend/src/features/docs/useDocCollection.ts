import { useCallback, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useDebouncedValue } from '../../shared/hooks/useDebouncedValue';
import {
  ALL_SUB_CATEGORIES,
  docKeys,
  filterDocs,
  subCategoryOptions,
  type DocCategory,
  type DocItem,
  type DocSource,
} from './docQueries';

export const DOC_SEARCH_DEBOUNCE_MS = 300;

export function useDocCategories<C extends DocCategory>(source: DocSource<DocItem, C>) {
  const query = useQuery({
    queryKey: docKeys(source.scope).categories,
    queryFn: ({ signal }) => source.getCategories(signal),
  });
  return query.data ?? (EMPTY as C[]);
}

/**
 * Folder list plus debounced global search. Each folder and each keyword is
 * its own query, so a slow response for an older keyword can never replace
 * the results for the current one; superseded requests are aborted.
 */
export function useDocList<T extends DocItem>(
  source: DocSource<T, DocCategory>,
  { categoryId, keyword, enabled = true }: { categoryId: number | null; keyword: string; enabled?: boolean },
) {
  const keys = docKeys(source.scope);
  const kw = keyword.trim();
  const debounced = useDebouncedValue(kw, DOC_SEARCH_DEBOUNCE_MS);

  const list = useQuery({
    queryKey: keys.list(categoryId),
    queryFn: ({ signal }) => source.list(categoryId, signal),
    enabled,
  });
  const search = useQuery({
    queryKey: keys.search(debounced),
    queryFn: ({ signal }) => source.search(debounced, signal),
    enabled: enabled && debounced !== '',
  });

  const isSearch = kw !== '';
  return {
    items: list.data ?? (EMPTY as T[]),
    loading: list.isPending,
    isSearch,
    searchResults: search.data ?? (EMPTY as T[]),
    // Covers the debounce window too, so the previous keyword's results are never shown as current.
    searching: isSearch && (kw !== debounced || search.isPending),
  };
}

const EMPTY: never[] = [];

/**
 * Browsing state of a document module: selected folder, global search,
 * star and sub-category filters, plus the resulting list to display.
 */
export function useDocBrowser<T extends DocItem>(source: DocSource<T, DocCategory>, { enabled = true } = {}) {
  const [filter, setFilter] = useState<number | null>(null);
  const [search, setSearch] = useState('');
  const [starFilter, setStarFilter] = useState(0);
  const [subCategory, setSubCategory] = useState(ALL_SUB_CATEGORIES);
  const list = useDocList(source, { categoryId: filter, keyword: search, enabled });

  const subCategories = useMemo(() => subCategoryOptions(list.items), [list.items]);
  // A sub-category that no longer exists (e.g. its last item was deleted) falls back to "全部".
  const activeSubCategory = subCategories.includes(subCategory) ? subCategory : ALL_SUB_CATEGORIES;
  // Search is global, so the (hidden) sub-category pills don't apply to it.
  const shown = useMemo(
    () =>
      list.isSearch
        ? filterDocs(list.searchResults, ALL_SUB_CATEGORIES, starFilter)
        : filterDocs(list.items, activeSubCategory, starFilter),
    [list.isSearch, list.searchResults, list.items, activeSubCategory, starFilter],
  );

  const selectFolder = useCallback((id: number | null) => {
    setFilter(id);
    setSearch('');
    setSubCategory(ALL_SUB_CATEGORIES);
  }, []);

  return {
    ...list,
    filter,
    setFilter,
    selectFolder,
    search,
    setSearch,
    starFilter,
    setStarFilter,
    subCategory: activeSubCategory,
    setSubCategory,
    subCategories,
    shown,
  };
}

/** Cache helpers that keep every cached list of a document module consistent after a write. */
export function useDocCache(scope: string) {
  const queryClient = useQueryClient();

  const patchItem = useCallback(
    (updated: DocItem) => {
      queryClient.setQueriesData<DocItem[]>({ queryKey: docKeys(scope).items }, list =>
        list?.map(item => (item.id === updated.id ? updated : item)),
      );
    },
    [queryClient, scope],
  );

  const refreshItems = useCallback(
    () => queryClient.invalidateQueries({ queryKey: docKeys(scope).items }),
    [queryClient, scope],
  );

  const refreshCategories = useCallback(
    () => queryClient.invalidateQueries({ queryKey: docKeys(scope).categories }),
    [queryClient, scope],
  );

  return useMemo(() => ({ patchItem, refreshItems, refreshCategories }), [patchItem, refreshItems, refreshCategories]);
}
