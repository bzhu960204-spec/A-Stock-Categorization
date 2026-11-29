import { Fragment, useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { useNavigate } from 'react-router';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { getErrorMessage, globalSearch, type GlobalSearchHit } from '../../api';
import { modulePath } from '../../app/modules';
import { useDebouncedValue } from '../../shared/hooks/useDebouncedValue';
import { KIND_LABEL, hitPath, highlightParts, matchModules } from './searchUtils';
import styles from './GlobalSearch.module.css';

const DEBOUNCE_MS = 200;
const MODULES_WITH_QUERY = 4;

interface Item {
  key: string;
  path: string;
}

function Highlight({ text, query }: Readonly<{ text: string; query: string }>) {
  return (
    <>
      {highlightParts(text, query).map((part, i) =>
        part.match ? (
          <mark key={i} className={styles.mark}>
            {part.text}
          </mark>
        ) : (
          <Fragment key={i}>{part.text}</Fragment>
        ),
      )}
    </>
  );
}

function HitBody({ hit, query }: Readonly<{ hit: GlobalSearchHit; query: string }>) {
  const meta = [hit.subtitle, hit.location, hit.date].filter(Boolean).join(' · ');
  return (
    <>
      <span className={styles.itemTitle}>
        <Highlight text={hit.title} query={query} />
        {hit.archived && <span className={styles.badge}>已归档</span>}
      </span>
      {meta && (
        <span className={styles.itemMeta}>
          <Highlight text={meta} query={query} />
        </span>
      )}
      {hit.snippet && (
        <span className={styles.itemSnippet}>
          <Highlight text={hit.snippet} query={query} />
        </span>
      )}
    </>
  );
}

/** The Ctrl+K palette: modules plus a debounced search across stocks, reports, ideas, trades and calendar events. */
export default function SearchPalette({ onClose }: Readonly<{ onClose: () => void }>) {
  const navigate = useNavigate();
  const listId = useId();
  const [query, setQuery] = useState('');
  const [active, setActive] = useState(0);
  const activeRef = useRef<HTMLButtonElement | null>(null);
  const trimmed = query.trim();
  const debounced = useDebouncedValue(trimmed, DEBOUNCE_MS);

  const search = useQuery({
    queryKey: ['global-search', debounced],
    queryFn: async ({ signal }) => (await globalSearch(debounced, signal)).data,
    enabled: debounced !== '',
    // Results go stale as soon as anything is edited; this query is cheap.
    staleTime: 0,
    placeholderData: keepPreviousData,
  });

  // Previous results stay visible while the next keyword loads, but never for an emptied box.
  const result = trimmed && debounced ? search.data : undefined;
  const pending = trimmed !== '' && (trimmed !== debounced || search.isFetching);
  const modules = useMemo(() => {
    const all = matchModules(trimmed);
    return trimmed ? all.slice(0, MODULES_WITH_QUERY) : all;
  }, [trimmed]);
  const groups = useMemo(() => result?.groups ?? [], [result]);
  // Highlight with the keyword the results were found for.
  const resultQuery = result?.query ?? '';

  const items = useMemo<Item[]>(
    () => [
      ...modules.map(m => ({ key: `module-${m.id}`, path: modulePath(m.id) })),
      ...groups.flatMap(g => g.hits.map(hit => ({ key: `${g.kind}-${hit.id}`, path: hitPath(g.kind, hit) }))),
    ],
    [modules, groups],
  );
  // Index of each group's first hit in `items`.
  const groupStarts = useMemo(() => {
    const starts: number[] = [];
    let next = modules.length;
    for (const g of groups) {
      starts.push(next);
      next += g.hits.length;
    }
    return starts;
  }, [modules, groups]);
  const activeIndex = items.length === 0 ? -1 : Math.min(active, items.length - 1);
  const activeKey = activeIndex >= 0 ? items[activeIndex].key : undefined;

  useEffect(() => {
    activeRef.current?.scrollIntoView?.({ block: 'nearest' });
  }, [activeKey]);

  // Give focus back to where it was, unless that element went away (e.g. after navigating).
  useEffect(() => {
    const previous = document.activeElement;
    return () => {
      if (previous instanceof HTMLElement && previous.isConnected) previous.focus();
    };
  }, []);

  const go = (path: string) => {
    onClose();
    navigate(path);
  };

  const onKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      onClose();
    } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      if (items.length === 0) return;
      const step = e.key === 'ArrowDown' ? 1 : -1;
      setActive((activeIndex + step + items.length) % items.length);
    } else if (e.key === 'Enter' && !e.nativeEvent.isComposing) {
      e.preventDefault();
      if (activeIndex >= 0) go(items[activeIndex].path);
    }
  };

  const optionProps = (item: Item, index: number) => ({
    id: `${listId}-${item.key}`,
    role: 'option',
    'aria-selected': index === activeIndex,
    className: `${styles.item}${index === activeIndex ? ` ${styles.itemActive}` : ''}`,
    ref: index === activeIndex ? activeRef : undefined,
    onMouseMove: () => {
      if (index !== activeIndex) setActive(index);
    },
    onClick: () => go(item.path),
  });

  const empty = result !== undefined && !pending && groups.length === 0 && modules.length === 0;

  return (
    <div
      className={styles.overlay}
      onMouseDown={e => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className={styles.palette} role="dialog" aria-modal="true" aria-label="全局搜索">
        <div className={styles.inputRow}>
          <span className={styles.inputIcon} aria-hidden>
            🔍
          </span>
          <input
            className={styles.input}
            autoFocus
            role="combobox"
            aria-expanded={items.length > 0}
            aria-controls={listId}
            aria-activedescendant={activeKey ? `${listId}-${activeKey}` : undefined}
            aria-autocomplete="list"
            placeholder="搜索个股、研报、Idea、交易、市场日历，或输入模块名跳转…"
            value={query}
            onChange={e => {
              setQuery(e.target.value);
              setActive(0);
            }}
            onKeyDown={onKeyDown}
            spellCheck={false}
          />
          {pending && <span className={styles.spinner}>搜索中…</span>}
        </div>

        <div className={styles.results} id={listId} role="listbox" aria-label="搜索结果">
          {modules.length > 0 && (
            <div className={styles.group} role="group" aria-label="模块">
              <div className={styles.groupHeader}>模块</div>
              {modules.map((m, i) => {
                return (
                  <button type="button" key={m.id} {...optionProps(items[i], i)}>
                    <span className={styles.itemTitle}>
                      <span className={styles.moduleIcon}>{m.icon}</span>
                      <Highlight text={m.label} query={trimmed} />
                      <span className={styles.moduleEn}>{m.labelEn}</span>
                    </span>
                  </button>
                );
              })}
            </div>
          )}

          {groups.map((g, gi) => (
            <div key={g.kind} className={styles.group} role="group" aria-label={KIND_LABEL[g.kind]}>
              <div className={styles.groupHeader}>
                {KIND_LABEL[g.kind]}
                <span className={styles.groupCount}>
                  {g.total > g.hits.length ? `共 ${g.total} 条，显示前 ${g.hits.length} 条` : `${g.total} 条`}
                </span>
              </div>
              {g.hits.map((hit, hi) => {
                const i = groupStarts[gi] + hi;
                return (
                  <button type="button" key={hit.id} {...optionProps(items[i], i)}>
                    <HitBody hit={hit} query={resultQuery} />
                  </button>
                );
              })}
            </div>
          ))}

          {search.isError && trimmed !== '' && (
            <div className={styles.status}>搜索失败：{getErrorMessage(search.error, '请检查后端是否运行')}</div>
          )}
          {empty && <div className={styles.status}>没有找到「{result.query}」</div>}
        </div>

        <div className={styles.footer}>
          <span>↑ ↓ 选择</span>
          <span>Enter 打开</span>
          <span>Esc 关闭</span>
          <span className={styles.footerHint}>Ctrl+K 随时打开</span>
        </div>
      </div>
    </div>
  );
}
