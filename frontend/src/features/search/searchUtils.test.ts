import { describe, expect, it } from 'vitest';
import type { GlobalSearchHit } from '../../api';
import { highlightParts, hitPath, isSearchShortcut, matchModules } from './searchUtils';

const hit = (overrides: Partial<GlobalSearchHit>): GlobalSearchHit => ({
  id: 7,
  title: 't',
  subtitle: null,
  location: null,
  snippet: null,
  match: 'TITLE',
  archived: false,
  date: null,
  ...overrides,
});

describe('hitPath', () => {
  it('opens stocks in their profile, or in the document center for documents and earnings reports', () => {
    expect(hitPath('STOCK', hit({ match: 'PROFILE' }))).toBe('/stocks?open=7');
    expect(hitPath('STOCK', hit({ match: 'INDUSTRY_CHAIN' }))).toBe('/stocks?open=7');
    expect(hitPath('STOCK', hit({ match: 'DOCUMENT' }))).toBe('/stocks?open=7&panel=docs');
    expect(hitPath('STOCK', hit({ match: 'EARNINGS', archived: true }))).toBe('/archive/stocks?open=7&panel=docs');
  });

  it('sends archived reports and ideas to the archive views and events to their day', () => {
    expect(hitPath('REPORT', hit({}))).toBe('/research?open=7');
    expect(hitPath('REPORT', hit({ archived: true }))).toBe('/archive/reports?open=7');
    expect(hitPath('IDEA', hit({}))).toBe('/ideas?open=7');
    expect(hitPath('IDEA', hit({ archived: true }))).toBe('/archive/ideas?open=7');
    expect(hitPath('TRADE', hit({}))).toBe('/trades?open=7');
    expect(hitPath('EVENT', hit({ date: '2026-12-10' }))).toBe('/calendar?date=2026-12-10');
  });
});

describe('highlightParts', () => {
  it('marks every case-insensitive match and keeps the rest', () => {
    expect(highlightParts('HBM 与 hbm', 'hbm')).toEqual([
      { text: 'HBM', match: true },
      { text: ' 与 ', match: false },
      { text: 'hbm', match: true },
    ]);
  });

  it('treats regex characters literally and leaves text alone for an empty query', () => {
    expect(highlightParts('涨 50% (a+b)', '(a+b)')).toEqual([
      { text: '涨 50% ', match: false },
      { text: '(a+b)', match: true },
    ]);
    expect(highlightParts('abc', '  ')).toEqual([{ text: 'abc', match: false }]);
  });
});

describe('matchModules', () => {
  it('lists every module for an empty query and matches Chinese or English names', () => {
    expect(matchModules('').length).toBeGreaterThan(5);
    expect(matchModules('流动').map(m => m.id)).toEqual(['liquidity']);
    expect(matchModules('trade').map(m => m.id)).toEqual(['trades']);
  });
});

describe('isSearchShortcut', () => {
  const key = (k: string, mods: Partial<KeyboardEvent> = {}) => ({
    key: k,
    ctrlKey: false,
    metaKey: false,
    altKey: false,
    shiftKey: false,
    ...mods,
  });

  it('accepts Ctrl+K and ⌘K only', () => {
    expect(isSearchShortcut(key('k', { ctrlKey: true }))).toBe(true);
    expect(isSearchShortcut(key('K', { metaKey: true }))).toBe(true);
    expect(isSearchShortcut(key('k'))).toBe(false);
    expect(isSearchShortcut(key('k', { ctrlKey: true, shiftKey: true }))).toBe(false);
    expect(isSearchShortcut(key('j', { ctrlKey: true }))).toBe(false);
  });
});
