import { useEffect, useState } from 'react';
import styles from './Macro.module.css';

export const panelDomId = (id: string) => `panel-${id}`;

/** Scrolls a panel into view and replays its highlight flash (works for repeated clicks on the same panel too). */
export function flashPanel(id: string) {
  const el = document.getElementById(panelDomId(id));
  if (!el) return;
  // The sticky TOC wraps onto extra rows on narrow screens; keep the panel title clear of it.
  const toc = document.querySelector<HTMLElement>(`.${styles.toc}`);
  if (toc) el.style.scrollMarginTop = `${toc.offsetHeight + 12}px`;
  el.scrollIntoView({ behavior: 'smooth', block: 'start' });
  el.classList.remove(styles.flash);
  void el.offsetWidth; // restart the CSS animation
  el.classList.add(styles.flash);
  el.addEventListener('animationend', () => el.classList.remove(styles.flash), { once: true });
}

function readList(key: string): string[] {
  try {
    const parsed: unknown = JSON.parse(localStorage.getItem(key) ?? '[]');
    return Array.isArray(parsed) ? parsed.filter((x): x is string => typeof x === 'string') : [];
  } catch {
    return [];
  }
}

/**
 * Collapsed panels (remembered per page in localStorage) plus URL-driven focus: the focused panel is expanded,
 * scrolled to and flashed whenever `focusId` changes, including on a reload with `?panel=` in the URL.
 */
export function usePanelLayout(storageKey: string, focusId: string | null) {
  const [collapsed, setCollapsed] = useState<string[]>(() => readList(storageKey));
  const [appliedFocus, setAppliedFocus] = useState<string | null>(null);

  if (focusId !== appliedFocus) {
    setAppliedFocus(focusId);
    if (focusId && collapsed.includes(focusId)) setCollapsed(collapsed.filter(c => c !== focusId));
  }

  useEffect(() => {
    localStorage.setItem(storageKey, JSON.stringify(collapsed));
  }, [storageKey, collapsed]);

  useEffect(() => {
    if (!focusId) return;
    const raf = requestAnimationFrame(() => flashPanel(focusId));
    return () => cancelAnimationFrame(raf);
  }, [focusId]);

  return {
    isCollapsed: (id: string) => collapsed.includes(id),
    toggle: (id: string) => setCollapsed(prev => (prev.includes(id) ? prev.filter(c => c !== id) : [...prev, id])),
    collapseAll: (ids: string[]) => setCollapsed(ids),
    expandAll: () => setCollapsed([]),
  };
}
