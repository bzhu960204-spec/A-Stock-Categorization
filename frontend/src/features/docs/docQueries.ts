/**
 * Shared data layer for the "folder + documents" modules (Idea, Trade):
 * query keys, the backend contract each module provides, and the pure
 * client-side filters applied on top of the fetched list.
 */

export interface DocCategory {
  id: number;
  name: string;
  archived?: boolean;
}

/** Common shape of the generated Idea / Trade response types; nullable fields are always present (as null). */
export interface DocItem {
  id: number;
  categoryId: number | null;
  categoryName: string | null;
  subCategory: string | null;
  title: string;
  content: string | null;
  rating: number;
  createdAt: string;
}

/** Full update body (the update endpoints replace every field); assignable to the generated `DocEntryPayload`. */
export interface DocPayload {
  categoryId: number | null;
  subCategory?: string | null;
  title: string;
  content: string | null;
  rating: number;
}

/** Backend calls a document module provides; reads accept an AbortSignal so superseded requests are cancelled. */
export interface DocSource<T extends DocItem, C extends DocCategory> {
  /** Query-key namespace, e.g. 'ideas'. */
  scope: string;
  getCategories: (signal?: AbortSignal) => Promise<C[]>;
  list: (categoryId: number | null, signal?: AbortSignal) => Promise<T[]>;
  search: (keyword: string, signal?: AbortSignal) => Promise<T[]>;
  createCategory: (name: string) => Promise<C>;
  updateCategory: (id: number, name: string) => Promise<unknown>;
  deleteCategory: (id: number) => Promise<unknown>;
  create: (payload: DocPayload) => Promise<T>;
  update: (id: number, payload: DocPayload) => Promise<T>;
  rate: (id: number, rating: number) => Promise<T>;
  remove: (id: number) => Promise<unknown>;
}

/**
 * Item lists (folder lists, search results, archive) live under `[scope, 'items']`
 * so cache patches by id never touch the categories query.
 */
export function docKeys(scope: string) {
  const items = [scope, 'items'] as const;
  return {
    items,
    list: (categoryId: number | null) => [...items, 'list', categoryId] as const,
    search: (keyword: string) => [...items, 'search', keyword] as const,
    archived: [...items, 'archived'] as const,
    categories: [scope, 'categories'] as const,
  };
}

export const ALL_SUB_CATEGORIES = '全部';

/** "全部" followed by the distinct sub-categories in list order. */
export function subCategoryOptions(items: readonly DocItem[]): string[] {
  const seen = new Set<string>();
  for (const item of items) if (item.subCategory) seen.add(item.subCategory);
  return [ALL_SUB_CATEGORIES, ...seen];
}

export function filterDocs<T extends DocItem>(items: readonly T[], subCategory: string, minRating: number): T[] {
  return items.filter(
    item =>
      (subCategory === ALL_SUB_CATEGORIES || (item.subCategory || '') === subCategory) &&
      (minRating <= 0 || item.rating >= minRating),
  );
}

/** Plain-text preview of a rich-text body for list rows. */
export function docPreview(html: string | null | undefined): string {
  if (!html) return '';
  return html
    .replace(/<[^>]*>/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 120);
}

/** Free-text folder name → existing category id, creating the folder when it doesn't exist yet. */
export async function resolveCategoryId<C extends DocCategory>(
  name: string,
  categories: readonly C[],
  create: (name: string) => Promise<C>,
): Promise<{ id: number | null; created: boolean }> {
  const trimmed = name.trim();
  if (!trimmed) return { id: null, created: false };
  const existing = categories.find(c => c.name === trimmed);
  if (existing) return { id: existing.id, created: false };
  return { id: (await create(trimmed)).id, created: true };
}

/** Full update payload for an existing item (the update endpoints replace every field). */
export function toPayload(item: DocItem, overrides: Partial<DocPayload> = {}): DocPayload {
  return {
    title: item.title,
    content: item.content,
    categoryId: item.categoryId,
    subCategory: item.subCategory,
    rating: item.rating,
    ...overrides,
  };
}
