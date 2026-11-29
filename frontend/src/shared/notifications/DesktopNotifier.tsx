import { useEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getMvAlerts, getQeAlerts } from '../../api';
import {
  notificationsSupported,
  pickNew,
  readNotified,
  saveNotified,
  type NotifyPrefs,
  type NotifySource,
} from './desktopNotify';
import { useNotifyPrefs } from './useNotifyPrefs';

const POLL_MS = 5 * 60_000;

interface NotifyAlert {
  id: number;
  alertType: string;
  title: string;
  detail: string | null;
  acknowledged: boolean;
}

interface Channel {
  source: NotifySource;
  fetch: () => Promise<NotifyAlert[]>;
  wanted: (a: NotifyAlert) => boolean;
  heading: string;
  url: string;
}

const CHANNELS: Record<keyof NotifyPrefs, Channel> = {
  // Only stage changes: likelihood and text hits are informational.
  liquidityStage: {
    source: 'qe',
    fetch: () => getQeAlerts(true, 20).then(r => r.data),
    wanted: a => a.alertType === 'STAGE_CHANGE',
    heading: '放水雷达',
    url: '/liquidity?tab=qe&view=alerts',
  },
  valuation: {
    source: 'mv',
    fetch: () => getMvAlerts(true, 20).then(r => r.data),
    wanted: () => true,
    heading: '美股估值',
    url: '/market-valuation?drawer=settings',
  },
};

function useChannel(channel: Channel, enabled: boolean) {
  const { data } = useQuery({
    queryKey: ['desktop-notify', channel.source],
    queryFn: channel.fetch,
    enabled,
    refetchInterval: POLL_MS,
    // Keep polling while the tab is in the background: that is when a notification is useful.
    refetchIntervalInBackground: true,
    retry: false,
  });
  useEffect(() => {
    if (!enabled || !data) return;
    const { show, lastId } = pickNew(data, readNotified()[channel.source], channel.wanted);
    saveNotified(channel.source, lastId);
    for (const a of show) {
      const n = new Notification(`${channel.heading}：${a.title}`, {
        body: a.detail ?? undefined,
        tag: `${channel.source}-${a.id}`,
      });
      n.onclick = () => {
        window.focus();
        window.location.assign(channel.url);
        n.close();
      };
    }
  }, [data, enabled, channel]);
}

/**
 * Mounted once at the app root: polls the unread alerts every 5 minutes while desktop notifications are on and shows each new
 * one once. Turning a kind on never replays older alerts.
 */
export function DesktopNotifier() {
  const prefs = useNotifyPrefs();
  const granted = notificationsSupported() && Notification.permission === 'granted';
  useChannel(CHANNELS.liquidityStage, granted && prefs.liquidityStage);
  useChannel(CHANNELS.valuation, granted && prefs.valuation);
  return null;
}
