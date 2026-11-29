import { useCallback, useEffect, useRef } from 'react';
import { useSearchParams } from 'react-router';
import { isCancelledError, type QueryClient, type QueryKey } from '@tanstack/react-query';
import { patchParams } from '../../shared/hooks/useQueryParams';
import { useToast } from '../../shared/ui/feedback/useFeedback';

/** Query parameters a module reads once and then drops: set by the Ctrl+K palette. */
export const OPEN_PARAM = 'open';
export const PANEL_PARAM = 'panel';
export const DATE_PARAM = 'date';

/**
 * Handles `?<name>=…` once and removes it (and `alsoClear`) from the URL, so Back / refresh don't repeat it. A new
 * value (e.g. another palette jump while the module stays mounted) is handled again.
 */
export function useConsumeParam(
  name: string,
  handle: (value: string, params: URLSearchParams) => void,
  alsoClear: readonly string[] = NONE,
) {
  const [params, setParams] = useSearchParams();
  const value = params.get(name);
  const handled = useRef<string | null>(null);

  useEffect(() => {
    if (value === null) {
      handled.current = null;
      return;
    }
    if (handled.current === value) return;
    handled.current = value;
    handle(value, params);
    const cleared = Object.fromEntries([name, ...alsoClear].map(k => [k, null]));
    setParams(prev => patchParams(prev, cleared), { replace: true });
  }, [value, params, setParams, handle, name, alsoClear]);
}

const NONE: readonly string[] = [];
const OPEN_CLEARS: readonly string[] = [PANEL_PARAM];

/**
 * `?open=<id>`: looks the item up with `find` (usually in a cached list) and passes it to `open` together with the
 * URL's parameters (e.g. `panel`). Shows a toast when the item no longer exists.
 */
export function useOpenFromUrl<T>(
  find: (id: number) => Promise<T | undefined>,
  open: (item: T, params: URLSearchParams) => void,
) {
  const toast = useToast();
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  // The latest callbacks, read when the lookup finishes.
  const callbacks = useRef({ find, open });
  useEffect(() => {
    callbacks.current = { find, open };
  });

  const handle = useCallback(
    (raw: string, params: URLSearchParams) => {
      const id = Number(raw);
      const lookup = Number.isSafeInteger(id) && id > 0 ? callbacks.current.find(id) : Promise.resolve(undefined);
      void lookup
        .catch(() => undefined)
        .then(item => {
          if (!mounted.current) return;
          if (item === undefined) toast.error('条目不存在或已删除');
          else callbacks.current.open(item, params);
        });
    },
    [toast],
  );

  useConsumeParam(OPEN_PARAM, handle, OPEN_CLEARS);
}

/**
 * Finds an item in a cached list query (fetching the list when it isn't cached yet). The fetch may be shared with the
 * module's own query and get cancelled when that query's observer unmounts (React StrictMode does this on mount); the
 * observer refetches right away, so a cancelled attempt is simply retried.
 */
export async function findInList<T extends { id: number }>(
  queryClient: QueryClient,
  queryKey: QueryKey,
  queryFn: (signal?: AbortSignal) => Promise<T[]>,
  id: number,
): Promise<T | undefined> {
  for (let attempt = 1; ; attempt++) {
    try {
      const list = await queryClient.ensureQueryData({ queryKey, queryFn: ({ signal }) => queryFn(signal) });
      return list.find(item => item.id === id);
    } catch (e) {
      if (!isCancelledError(e) || attempt >= 3) throw e;
    }
  }
}
