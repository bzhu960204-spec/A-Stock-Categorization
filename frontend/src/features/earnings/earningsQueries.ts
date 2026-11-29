import { useCallback, useEffect, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { earningsRefreshStreamUrl, getEarningsCalendar, getEarningsNote, saveEarningsNote } from '../../api';
import { toEditorHtml } from '../../shared/markdown';
import { normalizeCalendar } from './earningsUtils';

const EARNINGS_KEY = ['earnings-calendar'] as const;
const CALENDAR_KEY = [...EARNINGS_KEY, 'calendar'] as const;
const noteKey = (ticker: string, date: string) => [...EARNINGS_KEY, 'note', ticker, date] as const;

export function useEarningsCalendar() {
  const query = useQuery({
    queryKey: CALENDAR_KEY,
    queryFn: async ({ signal }) => normalizeCalendar((await getEarningsCalendar(signal)).data),
  });
  return {
    data: query.data,
    loading: query.isPending,
    refreshing: query.isFetching,
    error: query.error,
    refetch: query.refetch,
  };
}

/** The note as editor HTML; legacy Markdown notes are converted. A missing note is empty. */
export function useEarningsNote(ticker: string, date: string) {
  const query = useQuery({
    queryKey: noteKey(ticker, date),
    queryFn: async ({ signal }) => {
      try {
        return toEditorHtml((await getEarningsNote(ticker, date, signal)).data.content || '');
      } catch (err) {
        if (signal.aborted) throw err;
        return '';
      }
    },
    // Always edit the latest saved note.
    staleTime: 0,
    gcTime: 0,
  });
  return { content: query.data, loading: query.isPending };
}

export function useSaveEarningsNote() {
  const queryClient = useQueryClient();
  return async (ticker: string, date: string, content: string) => {
    await saveEarningsNote(ticker, date, content);
    queryClient.removeQueries({ queryKey: noteKey(ticker, date) });
  };
}

export interface RefreshProgress {
  active: boolean;
  pct: number;
  text: string;
  sub: string;
}

const IDLE: RefreshProgress = { active: false, pct: 0, text: '', sub: '' };
const DONE_LINGER_MS = 2000;

/**
 * Re-scrapes one month on the backend via an SSE progress stream; the final
 * message carries the whole calendar, which replaces the cached query data.
 * The stream is closed when the component unmounts.
 */
export function useEarningsRefresh() {
  const queryClient = useQueryClient();
  const [progress, setProgress] = useState<RefreshProgress>(IDLE);
  const [fetching, setFetching] = useState(false);
  const [error, setError] = useState('');
  const sourceRef = useRef<EventSource | null>(null);
  const timerRef = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);

  useEffect(
    () => () => {
      sourceRef.current?.close();
      clearTimeout(timerRef.current);
    },
    [],
  );

  const start = useCallback(
    (year: number, month0: number) => {
      if (sourceRef.current) return;
      const month = month0 + 1;
      setFetching(true);
      setError('');
      setProgress({ active: true, pct: 0, text: '正在连接…', sub: '' });
      const source = new EventSource(earningsRefreshStreamUrl(year, month));
      sourceRef.current = source;
      const finish = () => {
        source.close();
        sourceRef.current = null;
      };

      source.onmessage = event => {
        const msg = JSON.parse(event.data);
        if (msg.status === 'start') {
          setProgress({
            active: true,
            pct: 0,
            text: `正在拉取 ${year}年${month}月 财报数据…`,
            sub: `共 ${msg.total} 个交易日`,
          });
        } else if (msg.status === 'progress') {
          const found = msg.found > 0 ? `，找到 ${msg.found} 家大盘股` : '';
          setProgress({
            active: true,
            pct: Math.round((msg.processed / msg.total) * 100),
            text: `已处理 ${msg.processed} / ${msg.total} 个交易日`,
            sub: `当前日期: ${msg.date}${found}`,
          });
        } else if (msg.status === 'done') {
          finish();
          queryClient.setQueryData(CALENDAR_KEY, normalizeCalendar(msg.result));
          setProgress({ active: true, pct: 100, text: `✓ 拉取完成，共 ${msg.totalFound} 家大盘股财报`, sub: '' });
          timerRef.current = setTimeout(() => {
            setProgress(IDLE);
            setFetching(false);
          }, DONE_LINGER_MS);
        }
      };

      source.onerror = () => {
        finish();
        setProgress(IDLE);
        setFetching(false);
        setError('拉取失败，请重试');
      };
    },
    [queryClient],
  );

  return { progress, fetching, error, clearError: () => setError(''), start };
}
