import { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { getErrorMessage, startLiquiditySync, type SyncMode, type SyncSource } from '../../api';
import { useSyncWatcher } from '../../shared/hooks/useSyncWatcher';
import { parseList, pickEnum, useQueryParams } from '../../shared/hooks/useQueryParams';
import { MacroHeader, MacroTabBar } from '../../shared/ui/macro/MacroHeader';
import { SettingsDrawer } from '../../shared/ui/macro/SettingsDrawer';
import { useToast } from '../../shared/ui/feedback/useFeedback';
import { CUSTOM_PANEL_ID } from '../../shared/charts/customSeries';
import { liqSourceName } from './liquidityUtils';
import { LIQUIDITY_KEY, useLiquidityDashboard, useLiquiditySyncStatus } from './liquidityQueries';
import { OverviewTab } from './tabs/OverviewTab';
import { QeRadarTab } from './tabs/QeRadarTab';
import { RADAR_VIEWS, type RadarView } from './qeRadar/qeRadarUtils';
import { SettingsTab } from './tabs/SettingsTab';
import { TrendsTab } from './tabs/TrendsTab';
import { WeeklyTab } from './tabs/WeeklyTab';
import { presetPanelFor, SCATTER_PANEL } from './trendPanels';
import styles from './Liquidity.module.css';

type TabId = 'overview' | 'qe' | 'trends' | 'weekly';

const TABS: { id: TabId; label: string }[] = [
  { id: 'overview', label: '总览' },
  { id: 'qe', label: '放水雷达' },
  { id: 'trends', label: '趋势图' },
  { id: 'weekly', label: '周报' },
];
const TAB_IDS = TABS.map(t => t.id);

/** The "4 weeks of Fed bill purchases" card has no series of its own; its monthly totals are the closest chart. */
const CARD_TO_SERIES: Record<string, string> = { RMP_4W: 'RMP_MONTHLY' };

interface Props {
  onGoHome: () => void;
}

export default function LiquidityModule({ onGoHome }: Props) {
  const toast = useToast();
  const queryClient = useQueryClient();
  const { params, update } = useQueryParams();
  const [settingsOpen, setSettingsOpen] = useState(false);

  // Old links to the removed scatter tab land on its panel in the trend page.
  const rawTab = params.get('tab');
  const tab = rawTab === 'scatter' ? 'trends' : pickEnum(rawTab, TAB_IDS, 'overview');
  const radarView = pickEnum<RadarView>(params.get('view'), RADAR_VIEWS, 'radar');
  const focusPanel = rawTab === 'scatter' ? SCATTER_PANEL.id : params.get('panel');
  const customCodes = parseList(params.get('custom'));

  const dashboard = useLiquidityDashboard();
  const syncStatus = useLiquiditySyncStatus();
  const running = syncStatus.data?.running ?? false;
  const { markStarted } = useSyncWatcher({
    run: syncStatus.data?.run,
    dataKey: LIQUIDITY_KEY,
    sourceName: liqSourceName,
  });

  async function startSync(mode: SyncMode, source?: SyncSource) {
    try {
      const res = await startLiquiditySync(mode, source);
      markStarted(res.data.runId);
      const scope = source ? ` ${liqSourceName(source)}` : '';
      toast.info(mode === 'FULL' ? `已开始${scope}全量重建，可能需要数分钟` : `已开始${scope}增量同步`);
    } catch (err) {
      toast.error(getErrorMessage(err, '无法开始同步'));
    } finally {
      void queryClient.invalidateQueries({ queryKey: [...LIQUIDITY_KEY, 'sync-status'] });
    }
  }

  function reload() {
    void queryClient.invalidateQueries({ queryKey: LIQUIDITY_KEY });
    toast.info('已重新加载缓存数据');
  }

  function selectTab(id: TabId) {
    update({ tab: id === 'overview' ? null : id, view: null, panel: null, custom: null, range: null });
  }

  /** A card opens the preset panel that already draws it; only indicators without one go to the custom panel. */
  function openTrend(code: string) {
    const series = CARD_TO_SERIES[code] ?? code;
    const panel = presetPanelFor(series);
    update({ tab: 'trends', view: null, panel: panel ?? CUSTOM_PANEL_ID, custom: panel ? null : series });
  }

  return (
    <div className="app-container">
      <MacroHeader
        title="美元流动性监测"
        titleEn="LIQUIDITY MONITOR"
        onGoHome={onGoHome}
        onOpenSettings={() => setSettingsOpen(true)}
        running={running}
        progress={syncStatus.data?.current}
        sourceName={liqSourceName}
        asOf={dashboard.data?.asOf}
        onReload={reload}
        onSync={() => void startSync('INCREMENTAL')}
      />

      <MacroTabBar tabs={TABS} active={tab} onSelect={selectTab} />

      <div className={styles.body}>
        {tab === 'overview' && (
          <OverviewTab
            dashboard={dashboard.data}
            loading={dashboard.isLoading}
            error={dashboard.isError ? getErrorMessage(dashboard.error, '总览加载失败') : null}
            onRetry={() => void dashboard.refetch()}
            onOpenTrend={openTrend}
            onOpenQe={() => selectTab('qe')}
            onRetrySource={source => void startSync('INCREMENTAL', source)}
            syncRunning={running}
          />
        )}
        {tab === 'qe' && (
          <QeRadarTab
            view={radarView}
            onViewChange={v => update({ view: v === 'radar' ? null : v })}
            onOpenTrend={openTrend}
          />
        )}
        {tab === 'trends' && (
          <TrendsTab
            focusPanel={focusPanel}
            customCodes={customCodes}
            onFocusPanel={id => update({ tab: 'trends', panel: id }, { replace: true })}
            onCustomChange={codes => update({ custom: codes.join(',') }, { replace: true })}
          />
        )}
        {tab === 'weekly' && <WeeklyTab />}

        <SettingsDrawer open={settingsOpen} title="流动性监测 · 设置" onClose={() => setSettingsOpen(false)}>
          <SettingsTab fredConfigured={dashboard.data?.fredConfigured ?? false} onStartSync={startSync} />
        </SettingsDrawer>
      </div>
    </div>
  );
}
