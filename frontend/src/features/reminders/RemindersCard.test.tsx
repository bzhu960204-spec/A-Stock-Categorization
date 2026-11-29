// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useEffect, type ReactNode } from 'react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import type { EarningsCalendarData, EarningsEntry, MarketEvent, StockSummary } from '../../api';
import { RemindersCard } from './RemindersCard';
import EarningsCalendarModule from '../earnings/EarningsCalendarModule';

const entry = (id: number, ticker: string, entryDate: string): EarningsEntry => ({
  id,
  ticker,
  name: `${ticker} Inc`,
  entryDate,
  reportTime: '盘后',
  marketCap: '~1T',
  marketCapRaw: 1e12,
  sp500: true,
  sector: 'Tech',
  epsForecast: '$1.00',
  epsActual: '',
  surprise: '',
  numEstimates: 10,
  confirmed: true,
  reported: false,
  createdAt: '',
});

const api = vi.hoisted(() => ({
  events: [] as MarketEvent[],
  calendar: { calendar: {}, monthsFetched: {}, watchlist: [] } as EarningsCalendarData,
  stocks: [] as StockSummary[],
  fail: false,
}));
vi.mock('../../api', () => ({
  getMarketEventsInRange: vi.fn(async () => {
    if (api.fail) throw new Error('down');
    return { data: api.events };
  }),
  getEarningsCalendar: vi.fn(async () => {
    if (api.fail) throw new Error('down');
    return { data: api.calendar };
  }),
  getStocks: vi.fn(async () => ({ data: api.stocks })),
  getErrorMessage: (_e: unknown, fallback: string) => fallback,
  earningsRefreshStreamUrl: () => '',
}));
vi.mock('../../shared/ui/feedback/useFeedback', () => ({ useToast: () => ({ error: vi.fn(), success: vi.fn() }) }));

let location = '';
function LocationProbe() {
  const loc = useLocation();
  useEffect(() => {
    location = loc.pathname + loc.search;
  }, [loc]);
  return null;
}

function renderAt(url: string, element: ReactNode) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[url]}>
        <Routes>
          <Route path="*" element={element} />
        </Routes>
        <LocationProbe />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date(2026, 10, 27, 10, 0)); // Fri 2026-11-27
  api.fail = false;
  api.events = [
    {
      id: 1,
      title: 'FOMC 会议',
      eventDate: '2026-11-28',
      description: null,
      category: null,
      importance: 'HIGH',
      createdAt: '',
      updatedAt: '',
    },
  ];
  api.calendar = {
    calendar: { '2026-12-02': [entry(7, 'NVDA', '2026-12-02'), entry(8, 'CRM', '2026-12-02')] },
    monthsFetched: { '2026-11': '2026-11-20T10:00:00' },
    watchlist: [],
  };
  api.stocks = [
    {
      id: 3,
      code: 'NVDA',
      name: '英伟达',
      notes: null,
      market: 'US',
      researchValue: 5,
      recommender: null,
      archived: false,
      archivedAt: null,
      categories: [],
    },
  ];
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

describe('RemindersCard', () => {
  it('lists upcoming events and my earnings, and links into the calendars', async () => {
    renderAt('/', <RemindersCard />);

    const event = await screen.findByRole('button', { name: /FOMC 会议/ });
    expect(event.textContent).toContain('明天');
    const earnings = await screen.findByRole('button', { name: /NVDA/ });
    expect(earnings.textContent).toContain('英伟达');
    expect(earnings.textContent).toContain('盘后');
    expect(screen.queryByText(/CRM/)).toBeNull();
    expect(screen.getByText(/共 2 家大盘股/)).toBeTruthy();
    expect(screen.getByText(/12 月财报数据未拉取/)).toBeTruthy();

    fireEvent.click(event);
    await waitFor(() => expect(location).toBe('/calendar?date=2026-11-28'));
    fireEvent.click(screen.getByRole('button', { name: /NVDA/ }));
    await waitFor(() => expect(location).toBe('/earnings-calendar?date=2026-12-02'));
  });

  it('says so when nothing is coming up', async () => {
    api.events = [];
    api.calendar = { calendar: {}, monthsFetched: { '2026-11': 'x', '2026-12': 'y' }, watchlist: [] };
    renderAt('/', <RemindersCard />);

    expect(await screen.findByText(/没有市场事件或关注的财报/)).toBeTruthy();
    expect(screen.queryByText(/大盘股/)).toBeNull();
    expect(screen.queryByText(/未拉取/)).toBeNull();
  });

  it('renders nothing when the requests fail', async () => {
    api.fail = true;
    const { container } = renderAt('/', <RemindersCard />);

    await waitFor(() => expect(container.querySelector('section')).toBeNull());
    await new Promise(r => setTimeout(r, 50));
    expect(container.querySelector('section')).toBeNull();
  });
});

describe('EarningsCalendarModule ?date=', () => {
  it('opens that month with the day selected and drops the parameter', async () => {
    renderAt('/earnings-calendar?date=2026-12-02', <EarningsCalendarModule onGoHome={() => {}} />);

    expect(await screen.findByText(/12月2日/)).toBeTruthy();
    expect(screen.getAllByText(/NVDA/).length).toBeGreaterThan(0);
    await waitFor(() => expect(location).toBe('/earnings-calendar'));
  });
});
