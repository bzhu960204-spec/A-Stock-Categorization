// @vitest-environment jsdom
import { afterEach, describe, expect, it } from 'vitest';
import type { ReactNode } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act, cleanup, renderHook, waitFor } from '@testing-library/react';
import type { DocCategory, DocItem, DocSource } from './docQueries';
import { useDocBrowser } from './useDocCollection';

const doc = (id: number, title: string, subCategory: string | null = null): DocItem => ({
  id,
  categoryId: null,
  categoryName: null,
  subCategory,
  title,
  content: '',
  rating: 0,
  createdAt: '2026-01-01',
});

function deferred<T>() {
  let resolve!: (v: T) => void;
  const promise = new Promise<T>(r => {
    resolve = r;
  });
  return { promise, resolve };
}

function makeSource(overrides: Partial<DocSource<DocItem, DocCategory>>): DocSource<DocItem, DocCategory> {
  const unused = () => Promise.reject(new Error('not used'));
  return {
    scope: 'test-docs',
    getCategories: async () => [],
    list: async () => [],
    search: async () => [],
    createCategory: unused,
    updateCategory: unused,
    deleteCategory: unused,
    create: unused,
    update: unused,
    rate: unused,
    remove: unused,
    ...overrides,
  };
}

function wrapper({ children }: { children: ReactNode }) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>;
}

afterEach(() => {
  cleanup();
});

describe('useDocBrowser', () => {
  it('never shows a slow response for an older keyword as the current search result', async () => {
    const slow = deferred<DocItem[]>();
    const signals: AbortSignal[] = [];
    const source = makeSource({
      search: (keyword, signal) => {
        signals.push(signal!);
        return keyword === 'a' ? slow.promise : Promise.resolve([doc(2, 'ab-result')]);
      },
    });
    const { result } = renderHook(() => useDocBrowser(source), { wrapper });

    act(() => result.current.setSearch('a'));
    await waitFor(() => expect(signals).toHaveLength(1));
    act(() => result.current.setSearch('ab'));
    // While the new keyword is debouncing/loading the old results must not be presented as current.
    expect(result.current.searching).toBe(true);

    await waitFor(() => expect(result.current.shown.map(d => d.title)).toEqual(['ab-result']));
    expect(result.current.searching).toBe(false);
    expect(signals[0].aborted).toBe(true);
    await act(async () => {
      slow.resolve([doc(1, 'a-result')]);
    });
    expect(result.current.shown.map(d => d.title)).toEqual(['ab-result']);
  });

  it('applies the sub-category pill to the folder list but not to the global search', async () => {
    const source = makeSource({
      list: async () => [doc(1, 'x', '成功'), doc(2, 'y', '失败')],
      search: async () => [doc(1, 'x', '成功'), doc(2, 'y', '失败')],
    });
    const { result } = renderHook(() => useDocBrowser(source), { wrapper });
    await waitFor(() => expect(result.current.shown).toHaveLength(2));

    act(() => result.current.setSubCategory('失败'));
    expect(result.current.shown.map(d => d.title)).toEqual(['y']);

    act(() => result.current.setSearch('q'));
    await waitFor(() => expect(result.current.searching).toBe(false));
    expect(result.current.shown).toHaveLength(2);
  });

  it('falls back to 全部 when the selected sub-category no longer exists in the folder', async () => {
    let items = [doc(1, 'x', '成功'), doc(2, 'y', '失败')];
    const source = makeSource({ list: async () => items });
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const { result } = renderHook(() => useDocBrowser(source), {
      wrapper: ({ children }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>,
    });
    await waitFor(() => expect(result.current.shown).toHaveLength(2));
    act(() => result.current.setSubCategory('失败'));
    expect(result.current.shown.map(d => d.title)).toEqual(['y']);

    // The last "失败" item was deleted elsewhere; the list is refetched after the write.
    items = [doc(1, 'x', '成功')];
    await act(() => client.invalidateQueries());
    await waitFor(() => expect(result.current.subCategory).toBe('全部'));
    expect(result.current.shown.map(d => d.title)).toEqual(['x']);
  });
});
