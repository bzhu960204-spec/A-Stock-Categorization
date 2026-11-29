import { useState } from 'react';
import { forgetNotified, notificationsSupported, saveNotifyPrefs, SOURCE_OF, type NotifyPrefs } from './desktopNotify';
import { useNotifyPrefs } from './useNotifyPrefs';

/** One "桌面通知" checkbox for a settings page; switching it on asks the browser for permission first. */
export function DesktopNotifyToggle({ kind, label }: { kind: keyof NotifyPrefs; label: string }) {
  const prefs = useNotifyPrefs();
  const [permission, setPermission] = useState<NotificationPermission>(() =>
    notificationsSupported() ? Notification.permission : 'denied',
  );

  if (!notificationsSupported()) return <span>（当前浏览器不支持桌面通知）</span>;

  async function toggle(on: boolean) {
    if (on && Notification.permission !== 'granted') {
      const result = await Notification.requestPermission();
      setPermission(result);
      if (result !== 'granted') return;
    }
    if (on) forgetNotified(SOURCE_OF[kind]);
    saveNotifyPrefs({ ...prefs, [kind]: on });
  }

  const blocked = permission === 'denied';
  return (
    <label
      title={
        blocked
          ? '浏览器已拒绝通知权限，请在地址栏的网站设置里允许通知'
          : '只在本浏览器生效；页面在后台也会每 5 分钟检查一次'
      }
    >
      <input
        type="checkbox"
        checked={prefs[kind] && permission === 'granted'}
        disabled={blocked}
        onChange={e => void toggle(e.target.checked)}
      />{' '}
      {label}
      {blocked && '（已被浏览器阻止）'}
    </label>
  );
}
