import type { GlobalSearchGroup, GlobalSearchHit } from '../../api';
import { MODULE_GROUPS, type Module } from '../../app/moduleCatalog';
import { modulePath } from '../../app/modules';
import { DATE_PARAM, OPEN_PARAM, PANEL_PARAM } from './useOpenFromUrl';

export type SearchKind = GlobalSearchGroup['kind'];

export const KIND_LABEL: Record<SearchKind, string> = {
  STOCK: '个股',
  REPORT: '研报',
  IDEA: 'Idea',
  TRADE: '交易记录',
  EVENT: '市场日历',
};

/** Fired by buttons that open the palette (the palette itself lives at the app root). */
export const OPEN_SEARCH_EVENT = 'global-search:open';

export function openGlobalSearch() {
  window.dispatchEvent(new Event(OPEN_SEARCH_EVENT));
}

const ALL_MODULES: Module[] = MODULE_GROUPS.flatMap(g => g.modules);

/** Modules whose name matches the query; every module for an empty query. */
export function matchModules(query: string): Module[] {
  const q = query.trim().toLowerCase();
  if (!q) return ALL_MODULES;
  return ALL_MODULES.filter(m => [m.label, m.labelEn, m.id].some(s => s.toLowerCase().includes(q)));
}

/** Where a result leads: its module (or archive view) with the item to open. */
export function hitPath(kind: SearchKind, hit: GlobalSearchHit): string {
  const open = `${OPEN_PARAM}=${hit.id}`;
  switch (kind) {
    case 'STOCK': {
      // Documents and earnings reports live in the stock's document center; everything else in its profile.
      const docs = hit.match === 'DOCUMENT' || hit.match === 'EARNINGS' ? `&${PANEL_PARAM}=docs` : '';
      return `${hit.archived ? '/archive/stocks' : modulePath('stocks')}?${open}${docs}`;
    }
    case 'REPORT':
      return `${hit.archived ? '/archive/reports' : modulePath('research')}?${open}`;
    case 'IDEA':
      return `${hit.archived ? '/archive/ideas' : modulePath('ideas')}?${open}`;
    case 'TRADE':
      return `${modulePath('trades')}?${open}`;
    case 'EVENT':
      return hit.date ? `${modulePath('calendar')}?${DATE_PARAM}=${hit.date}` : modulePath('calendar');
  }
}

export interface TextPart {
  text: string;
  match: boolean;
}

const escapeRegExp = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

/** Splits `text` into plain and matching parts (case-insensitive), so matches can be highlighted without innerHTML. */
export function highlightParts(text: string, query: string): TextPart[] {
  const q = query.trim();
  if (!q || !text) return [{ text, match: false }];
  // With one capture group, split() puts the matches at the odd indexes.
  return text
    .split(new RegExp(`(${escapeRegExp(q)})`, 'gi'))
    .map((part, i) => ({ text: part, match: i % 2 === 1 }))
    .filter(part => part.text !== '');
}

/** Ctrl+K, or ⌘K on macOS. */
export function isSearchShortcut(e: Pick<KeyboardEvent, 'key' | 'ctrlKey' | 'metaKey' | 'altKey' | 'shiftKey'>) {
  return (e.ctrlKey || e.metaKey) && !e.altKey && !e.shiftKey && e.key.toLowerCase() === 'k';
}

/**
 * The palette navigates away, so it stays closed while something may hold unsaved input: focus in the editor or a
 * textarea, or any open dialog / drawer. Dialogs use the global `modal-overlay` class or a CSS-module class named
 * `…Overlay` / `overlay` (the local name survives in the generated class name, e.g. `_formOverlay_13tcj_589`).
 */
const OPEN_DIALOG = '.modal-overlay, [aria-modal="true"], [class*="verlay"]';

export function searchBlocked(target: EventTarget | null, doc: Document = document): boolean {
  if (
    target instanceof HTMLElement &&
    (target.isContentEditable || target.closest('textarea, [contenteditable]:not([contenteditable="false"])'))
  )
    return true;
  return doc.querySelector(OPEN_DIALOG) !== null;
}
