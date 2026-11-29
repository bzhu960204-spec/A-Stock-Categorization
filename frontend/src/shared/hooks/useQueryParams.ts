import { useCallback } from 'react';
import { useSearchParams } from 'react-router';

export type ParamPatch = Record<string, string | null | undefined>;

/** Applies a patch to search params: null / undefined / '' removes the key. Returns a new object. */
export function patchParams(prev: URLSearchParams, patch: ParamPatch): URLSearchParams {
  const next = new URLSearchParams(prev);
  for (const [key, value] of Object.entries(patch)) {
    if (value == null || value === '') next.delete(key);
    else next.set(key, value);
  }
  return next;
}

/** The value when it is one of `allowed`, otherwise the fallback (stale or hand-edited URLs never break a page). */
export function pickEnum<T extends string>(value: string | null, allowed: readonly T[], fallback: T): T {
  return allowed.includes(value as T) ? (value as T) : fallback;
}

/** "A,B" → ['A', 'B'] (empty items dropped). */
export function parseList(value: string | null): string[] {
  return value
    ? value
        .split(',')
        .map(s => s.trim())
        .filter(Boolean)
    : [];
}

/**
 * Page state kept in the URL query (C7), so a refresh or Back restores the tab / sub-view / focused panel.
 * `update` pushes a history entry by default; pass `{ replace: true }` for fine-grained changes.
 */
export function useQueryParams() {
  const [params, setParams] = useSearchParams();
  const update = useCallback(
    (patch: ParamPatch, options?: { replace?: boolean }) =>
      setParams(prev => patchParams(prev, patch), { replace: options?.replace ?? false }),
    [setParams],
  );
  return { params, update };
}
