import { useEffect, useRef, useState } from 'react';
import { useSyncWatcher } from '../../shared/hooks/useSyncWatcher';
import { useQueryClient } from '@tanstack/react-query';
import {
  getErrorMessage,
  refreshMvIfStale,
  startMvSync,
  type MvSyncSource,
  type MvWindow,
  type SyncMode,
} from '../../api';
import { parseList, pickEnum, useQueryParams } from '../../shared/hooks/useQueryParams';
import { MacroHeader, MacroTabBar } from '../../shared/ui/macro/MacroHeader';
import { SettingsDrawer } from '../../shared/ui/macro/SettingsDrawer';
import { SplitButton } from '../../shared/ui/macro/SplitButton';
import { useToast } from '../../shared/ui/feedback/useFeedback';
import { CUSTOM_PANEL_ID } from '../../shared/charts/customSeries';
import { downloadTextFile } from '../../shared/utils/download';
import { todayIso } from '../../shared/utils/date';
import { presetPanelFor, PROFIT_PANELS, VALUATION_PANELS } from './mvPanels';
import {
  MV_KEY,
  MV_SYNC_STATUS_KEY,
  mvCatalogOptions,
  mvDashboardOptions,
  mvDecompositionOptions,
  mvMarketsOptions,
  useMvDashboard,
  useMvSyncStatus,
} from './mvQueries';
import { aiSummaryFileName, buildAiSummary } from './mvAiSummary';
import { loadStoredWindow, MV_WINDOWS, sourceName, storeWindow } from './mvUtils';
import { MarketsTab } from './tabs/MarketsTab';
import { OverviewTab } from './tabs/OverviewTab';
import { ProfitabilityTab } from './tabs/ProfitabilityTab';
import { SettingsTab } from './tabs/SettingsTab';
import { ValuationTab } from './tabs/ValuationTab';
import styles from './MarketValuation.module.css';

type TabId = 'overview' | 'valuation' | 'markets' | 'profitability';

const TABS: { id: TabId; label: string }[] = [
  { id: 'overview', label: '总览' },
  { id: 'valuation', label: '估值趋势' },
  { id: 'markets', label: '多市场对比' },
  { id: 'profitability', label: '盈利能力' },
];
const TAB_IDS = TABS.map(t => t.id);

/** Overview cards that belong to the profitability tab; every other card opens the valuation trends. */
const PROFITABILITY_CODES = new Set([
  'SPX_EPS_YOY',
  'FS_EPS_G_Q',
  'FS_EPS_G_NY',
  'FS_FWD_EPS_CHG_13W',
  'SPX_NET_MARGIN',
  'SPX_ROE',
  'PROFIT_GDP',
]);

interface Props {
  onGoHome: () => void;
}

export default function MarketValuationModule({ onGoHome }: Props) {
  const toast = useToast();
  const queryClient = useQueryClient();
  const { params, update } = useQueryParams();
  const tab = pickEnum(params.get('tab'), TAB_IDS, 'overview');
  const focusPanel = params.get('panel');
  const customCodes = parseList(params.get('custom'));
  const [pctWindow, setPctWindow] = useState<MvWindow>(loadStoredWindow);
  // `?drawer=settings` (home badge, desktop notification) opens the settings with the alert list.
  const [settingsOpen, setSettingsOpen] = useState(() => params.get('drawer') === 'settings');
  const [copying, setCopying] = useState(false);

  const dashboard = useMvDashboard(pctWindow);
  const syncStatus = useMvSyncStatus();
  const running = syncStatus.data?.running ?? false;
  const { markStarted } = useSyncWatcher({ run: syncStatus.data?.run, dataKey: MV_KEY, sourceName });
  const refreshAsked = useRef(false);

  // Opening the module refreshes data that is more than a few hours old; the backend decides ("stale") and starts the sync.
  useEffect(() => {
    if (refreshAsked.current) return;
    refreshAsked.current = true;
    refreshMvIfStale()
      .then(res => {
        if (!res.data.triggered) return;
        toast.info('数据已超过 6 小时未更新，正在后台刷新…');
        void queryClient.invalidateQueries({ queryKey: MV_SYNC_STATUS_KEY });
      })
      .catch(() => {
        /* a failed freshness check just means no automatic refresh */
      });
  }, [queryClient, toast]);

  async function startSync(mode: SyncMode, source?: MvSyncSource) {
    try {
      const res = await startMvSync(mode, source);
      markStarted(res.data.runId);
      const scope = source ? ` ${sourceName(source)}` : '';
      toast.info(mode === 'FULL' ? `已开始${scope}全量重建，可能需要数分钟` : `已开始${scope}增量同步`);
    } catch (err) {
      toast.error(getErrorMessage(err, '无法开始同步'));
    } finally {
      void queryClient.invalidateQueries({ queryKey: MV_SYNC_STATUS_KEY });
    }
  }

  function reload() {
    void queryClient.invalidateQueries({ queryKey: MV_KEY });
    toast.info('已重新加载缓存数据');
  }

  function changeWindow(next: MvWindow) {
    setPctWindow(next);
    storeWindow(next);
  }

  function selectTab(id: TabId) {
    update({ tab: id === 'overview' ? null : id, panel: null, custom: null, range: null });
  }

  /** A card opens the preset panel that already draws it; only indicators without one go to the custom panel. */
  function openIndicator(code: string) {
    const target: TabId = PROFITABILITY_CODES.has(code) ? 'profitability' : 'valuation';
    const panel = presetPanelFor(code, target === 'profitability' ? PROFIT_PANELS : VALUATION_PANELS);
    update({ tab: target, panel: panel ?? CUSTOM_PANEL_ID, custom: panel ? null : code });
  }

  /** Builds the Markdown snapshot from the cached queries (fetching the ones this tab has not loaded yet). */
  async function buildSummary(): Promise<{ text: string; date: string } | null> {
    setCopying(true);
    try {
      const [d, markets, decomposition, catalog] = await Promise.all([
        queryClient.ensureQueryData(mvDashboardOptions(pctWindow)),
        queryClient.ensureQueryData(mvMarketsOptions()).catch(() => []),
        queryClient.ensureQueryData(mvDecompositionOptions()).catch(() => []),
        queryClient.ensureQueryData(mvCatalogOptions()).catch(() => []),
      ]);
      return { text: buildAiSummary(d, markets, decomposition, catalog), date: d.asOf ?? todayIso() };
    } catch (err) {
      toast.error(getErrorMessage(err, '摘要生成失败：总览数据未加载'));
      return null;
    } finally {
      setCopying(false);
    }
  }

  async function copySummary() {
    const summary = await buildSummary();
    if (!summary) return;
    try {
      await navigator.clipboard.writeText(summary.text);
      toast.success('已复制，可直接粘贴给 AI');
    } catch {
      toast.error('复制失败（浏览器未授权剪贴板），请改用 ▾ 里的“下载 .md”');
    }
  }

  async function downloadSummary() {
    const summary = await buildSummary();
    if (summary) downloadTextFile(summary.text, aiSummaryFileName(summary.date));
  }

  const data = dashboard.data;
  return (
    <div className="app-container">
      <MacroHeader
        title="美股估值监测"
        titleEn="MARKET VALUATION"
        onGoHome={onGoHome}
        onOpenSettings={() => setSettingsOpen(true)}
        running={running}
        progress={syncStatus.data?.current}
        sourceName={sourceName}
        asOf={data?.asOf}
        onReload={reload}
        onSync={() => void startSync('INCREMENTAL')}
      >
        <div className={styles.windowGroup} role="group" aria-label="分位窗口">
          <span className={styles.muted}>分位窗口</span>
          {MV_WINDOWS.map(w => (
            <button
              key={w.id}
              type="button"
              className={styles.chip}
              data-active={pctWindow === w.id}
              onClick={() => changeWindow(w.id)}
            >
              {w.label}
            </button>
          ))}
        </div>
        <SplitButton
          label="📋 复制给 AI"
          title="复制估值与盈利快照（Markdown），粘贴给 AI 分析"
          disabled={copying}
          onClick={() => void copySummary()}
          items={[{ label: '下载 .md', title: '下载 Markdown 摘要', onClick: () => void downloadSummary() }]}
        />
      </MacroHeader>

      <MacroTabBar tabs={TABS} active={tab} onSelect={selectTab} />

      <div className={styles.body}>
        {tab === 'overview' && (
          <OverviewTab
            dashboard={data}
            loading={dashboard.isLoading}
            error={dashboard.isError ? getErrorMessage(dashboard.error, '总览加载失败') : null}
            onRetry={() => void dashboard.refetch()}
            onOpen={openIndicator}
            onRetrySource={source => void startSync('INCREMENTAL', source)}
            syncRunning={running}
            onOpenAlerts={() => setSettingsOpen(true)}
          />
        )}
        {tab === 'valuation' && (
          <ValuationTab
            focusPanel={focusPanel}
            customCodes={customCodes}
            pctWindow={pctWindow}
            onFocusPanel={id => update({ panel: id }, { replace: true })}
            onCustomChange={codes => update({ custom: codes.join(',') }, { replace: true })}
          />
        )}
        {tab === 'markets' && <MarketsTab pctWindow={pctWindow} />}
        {tab === 'profitability' && (
          <ProfitabilityTab
            focusPanel={focusPanel}
            customCodes={customCodes}
            pctWindow={pctWindow}
            fundamentalsDate={data?.profitability.netMargin.date ?? null}
            onFocusPanel={id => update({ panel: id }, { replace: true })}
            onCustomChange={codes => update({ custom: codes.join(',') }, { replace: true })}
          />
        )}

        <SettingsDrawer open={settingsOpen} title="估值监测 · 设置" onClose={() => setSettingsOpen(false)}>
          <SettingsTab
            fredConfigured={data?.fredConfigured ?? false}
            onStartSync={startSync}
            onRunStarted={markStarted}
          />
        </SettingsDrawer>
      </div>
    </div>
  );
}
