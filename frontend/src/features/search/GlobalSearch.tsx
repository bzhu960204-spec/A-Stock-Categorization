import { lazy, Suspense, useEffect, useState } from 'react';
import { OPEN_SEARCH_EVENT, isSearchShortcut, searchBlocked } from './searchUtils';

const SearchPalette = lazy(() => import('./SearchPalette'));

/** Mounted once at the app root: Ctrl+K (⌘K) or `openGlobalSearch()` opens the search palette on any page. */
export function GlobalSearch() {
  const [open, setOpen] = useState(false);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (!isSearchShortcut(e)) return;
      if (open) {
        e.preventDefault();
        setOpen(false);
        return;
      }
      if (searchBlocked(e.target)) return;
      e.preventDefault();
      setOpen(true);
    };
    const onOpen = () => {
      if (!searchBlocked(null)) setOpen(true);
    };
    window.addEventListener('keydown', onKeyDown);
    window.addEventListener(OPEN_SEARCH_EVENT, onOpen);
    return () => {
      window.removeEventListener('keydown', onKeyDown);
      window.removeEventListener(OPEN_SEARCH_EVENT, onOpen);
    };
  }, [open]);

  if (!open) return null;
  return (
    <Suspense fallback={null}>
      <SearchPalette onClose={() => setOpen(false)} />
    </Suspense>
  );
}
