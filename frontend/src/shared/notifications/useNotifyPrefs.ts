import { useEffect, useState } from 'react';
import { NOTIFY_PREFS_EVENT, readNotifyPrefs, type NotifyPrefs } from './desktopNotify';

/** The current prefs, kept in sync with the settings toggles (same tab: custom event; other tabs: storage event). */
export function useNotifyPrefs(): NotifyPrefs {
  const [prefs, setPrefs] = useState(readNotifyPrefs);
  useEffect(() => {
    const reload = () => setPrefs(readNotifyPrefs());
    window.addEventListener(NOTIFY_PREFS_EVENT, reload);
    window.addEventListener('storage', reload);
    return () => {
      window.removeEventListener(NOTIFY_PREFS_EVENT, reload);
      window.removeEventListener('storage', reload);
    };
  }, []);
  return prefs;
}
