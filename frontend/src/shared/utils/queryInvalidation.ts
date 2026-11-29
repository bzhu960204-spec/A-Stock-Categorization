import type { Query, QueryClient } from '@tanstack/react-query';

/**
 * C12: editing one manual series must not reload the whole module. A query is affected when it is under {@code root} and
 * is that series' own observation list, a /series query that includes the code, or one of the listed {@code segments}
 * (for example "dashboard" when manual series appear as overview cards). Keys look like [root, segment, ...].
 */
export function affectsSeries(
  query: Pick<Query, 'queryKey'>,
  root: string,
  code: string,
  segments: readonly string[],
): boolean {
  const [head, segment, arg] = query.queryKey;
  if (head !== root || typeof segment !== 'string') return false;
  if (segment === 'observations') return arg === code;
  if (segment === 'series') return Array.isArray(arg) && arg.includes(code);
  return segments.includes(segment);
}

export function invalidateSeries(
  queryClient: QueryClient,
  root: string,
  code: string,
  segments: readonly string[],
): Promise<void> {
  return queryClient.invalidateQueries({ predicate: q => affectsSeries(q, root, code, segments) });
}
