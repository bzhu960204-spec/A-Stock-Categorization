// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { StrictMode, useEffect, type ReactNode } from 'react';
import { QueryClient, QueryClientProvider, useQuery, useQueryClient } from '@tanstack/react-query';
import { MemoryRouter, useLocation } from 'react-router';
import { act, cleanup, fireEvent, render, renderHook, screen, waitFor } from '@testing-library/react';
import type { GlobalSearchResponse } from '../../api';
import { GlobalSearch } from './GlobalSearch';
import { findInList, useOpenFromUrl } from './useOpenFromUrl';

const RESPONSE: GlobalSearchResponse = {
  query: 'hbm',
  groups: [
    {
      kind: 'IDEA',
      total: 12,
      hits: [
        {
          id: 5,
          title: 'HBM 扩产',
          subtitle: 'AI',
          location: null,
          snippet: '…关于 HBM 的判断…',
          match: 'TITLE',
          archived: false,
          date: '2026-11-01',
        },
      ],
    },
    {
      kind: 'STOCK',
      total: 1,
      hits: [
        {
          id: 9,
          title: '海力士',
          subtitle: '000660',
          location: '文档《HBM 调研》',
          snippet: null,
          match: 'DOCUMENT',
          archived: true,
          date: null,
        },
      ],
    },
  ],
};

const { globalSearch, toast } = vi.hoisted(() => ({
  globalSearch: vi.fn(async (q: string) => ({ data: { ...RESPONSE, query: q } })),
  toast: { error: vi.fn() },
}));
vi.mock('../../api', () => ({
  globalSearch: (q: string) => globalSearch(q),
  getErrorMessage: (_e: unknown, fallback: string) => fallback,
}));
vi.mock('../../shared/ui/feedback/useFeedback', () => ({ useToast: () => toast }));

let location = '';
function LocationProbe() {
  const loc = useLocation();
  useEffect(() => {
    location = loc.pathname + loc.search;
  }, [loc]);
  return null;
}

function Providers({ children, url = '/' }: { children: ReactNode; url?: string }) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return (
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[url]}>
        {children}
        <LocationProbe />
      </MemoryRouter>
    </QueryClientProvider>
  );
}

const ctrlK = () => fireEvent.keyDown(window, { key: 'k', ctrlKey: true });

afterEach(() => {
  cleanup();
  document.body.innerHTML = '';
  vi.clearAllMocks();
});

describe('GlobalSearch', () => {
  it('opens on Ctrl+K, searches, and navigates to the selected result with the keyboard', async () => {
    render(
      <Providers>
        <GlobalSearch />
      </Providers>,
    );
    ctrlK();
    const input = await screen.findByRole('combobox');
    expect(screen.getByRole('dialog', { name: '全局搜索' })).toBeTruthy();

    fireEvent.change(input, { target: { value: 'hbm' } });
    await screen.findByText('海力士');
    expect(globalSearch).toHaveBeenCalledWith('hbm');
    expect(screen.getByText('共 12 条，显示前 1 条')).toBeTruthy();
    expect(screen.getByText('已归档')).toBeTruthy();

    // No module matches "hbm", so the first option is the idea; the second is the archived stock (documents).
    const options = screen.getAllByRole('option');
    expect(options).toHaveLength(2);
    expect(options[0].getAttribute('aria-selected')).toBe('true');
    fireEvent.keyDown(input, { key: 'ArrowDown' });
    expect(options[1].getAttribute('aria-selected')).toBe('true');
    fireEvent.keyDown(input, { key: 'Enter' });

    expect(location).toBe('/archive/stocks?open=9&panel=docs');
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('lists the modules for an empty query and closes on Escape', async () => {
    render(
      <Providers>
        <GlobalSearch />
      </Providers>,
    );
    ctrlK();
    const input = await screen.findByRole('combobox');
    expect(screen.getAllByRole('option').length).toBeGreaterThan(5);
    fireEvent.change(input, { target: { value: '流动' } });
    expect(screen.getAllByRole('option')).toHaveLength(1);
    fireEvent.keyDown(input, { key: 'Escape' });
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(globalSearch).not.toHaveBeenCalledWith('');
  });

  it('stays closed while a dialog is open or the editor has focus', async () => {
    render(
      <Providers>
        <GlobalSearch />
        <div contentEditable data-testid="editor" />
      </Providers>,
    );
    fireEvent.keyDown(screen.getByTestId('editor'), { key: 'k', ctrlKey: true });

    const overlay = document.createElement('div');
    overlay.className = 'modal-overlay';
    document.body.appendChild(overlay);
    ctrlK();
    // Give a lazily loaded palette the chance to appear.
    await act(() => new Promise(r => setTimeout(r, 50)));
    expect(screen.queryByRole('dialog')).toBeNull();

    overlay.remove();
    // CSS-module dialogs, e.g. the Idea / trade editor.
    const moduleOverlay = document.createElement('div');
    moduleOverlay.className = '_modalOverlay_1iqss_901';
    document.body.appendChild(moduleOverlay);
    ctrlK();
    await act(() => new Promise(r => setTimeout(r, 50)));
    expect(screen.queryByRole('dialog')).toBeNull();

    moduleOverlay.remove();
    ctrlK();
    await screen.findByRole('dialog');
  });
});

describe('useOpenFromUrl', () => {
  it('opens the item named in the URL once, then removes open and panel from the URL', async () => {
    const open = vi.fn();
    const find = vi.fn(async (id: number) => (id === 5 ? { id: 5 } : undefined));
    renderHook(() => useOpenFromUrl(find, open), {
      wrapper: ({ children }) => <Providers url="/stocks?open=5&panel=docs&tab=x">{children}</Providers>,
    });

    await waitFor(() => expect(open).toHaveBeenCalledTimes(1));
    expect(open.mock.calls[0][0]).toEqual({ id: 5 });
    expect((open.mock.calls[0][1] as URLSearchParams).get('panel')).toBe('docs');
    expect(location).toBe('/stocks?tab=x');
    expect(find).toHaveBeenCalledTimes(1);
  });

  it('tells when the item no longer exists', async () => {
    const open = vi.fn();
    renderHook(() => useOpenFromUrl(async () => undefined, open), {
      wrapper: ({ children }) => <Providers url="/ideas?open=404">{children}</Providers>,
    });
    await waitFor(() => expect(toast.error).toHaveBeenCalledWith('条目不存在或已删除'));
    expect(open).not.toHaveBeenCalled();
    expect(location).toBe('/ideas');
  });

  it('finds the item in a list the module is loading itself, also under StrictMode', async () => {
    // The list request honours its abort signal, so StrictMode's unmount cancels the shared fetch once.
    const list = (signal?: AbortSignal) =>
      new Promise<{ id: number }[]>((resolve, reject) => {
        const timer = setTimeout(() => resolve([{ id: 5 }]), 20);
        signal?.addEventListener('abort', () => {
          clearTimeout(timer);
          reject(new DOMException('aborted', 'AbortError'));
        });
      });
    const open = vi.fn();
    function Module() {
      const client = useQueryClient();
      useQuery({ queryKey: ['docs', 'list'], queryFn: ({ signal }) => list(signal) });
      useOpenFromUrl(id => findInList(client, ['docs', 'list'], list, id), open);
      return null;
    }
    render(
      <StrictMode>
        <Providers url="/ideas?open=5">
          <Module />
        </Providers>
      </StrictMode>,
    );
    await waitFor(() => expect(open).toHaveBeenCalledWith({ id: 5 }, expect.any(URLSearchParams)));
    expect(toast.error).not.toHaveBeenCalled();
  });
});
