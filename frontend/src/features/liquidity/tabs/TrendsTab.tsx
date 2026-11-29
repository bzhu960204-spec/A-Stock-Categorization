import { useMemo, useState } from 'react';
import { exportLiquiditySeriesCsv, getErrorMessage, type LiquidityCatalogEntry } from '../../../api';
import { CollapsiblePanel, PanelToc } from '../../../shared/ui/macro/Panels';
import { ExportCsvButton } from '../../../shared/ui/macro/ExportCsvButton';
import { InlineError, SkeletonBlock } from '../../../shared/ui/macro/States';
import { flashPanel, usePanelLayout } from '../../../shared/ui/macro/usePanelLayout';
import { CustomSeriesPanel } from '../../../shared/charts/CustomSeriesPanel';
import { CUSTOM_PANEL_ID } from '../../../shared/charts/customSeries';
import { ReserveScatterChart } from '../charts/ReserveScatterChart';
import { TimeSeriesChart, type ChartEvent } from '../../../shared/charts/TimeSeriesChart';
import { useLiquidityCatalog, useLiquidityEvents, useLiquidityScatter, useLiquiditySeries } from '../liquidityQueries';
import { useQueryParams } from '../../../shared/hooks/useQueryParams';
import {
  formatValue,
  parseTrendRange,
  RANGE_PRESETS,
  rangeStart,
  todayIso,
  trendRangeParam,
  type RangePreset,
  type TrendRange,
} from '../liquidityUtils';
import { buildPanelSeries, panelCodes, PANELS, SCATTER_PANEL, TREND_TOC, type PanelDef } from '../trendPanels';
import styles from '../Liquidity.module.css';

interface Props {
  /** Panel to scroll to and flash (`?panel=`). */
  focusPanel: string | null;
  /** Indicators of the custom panel (`?custom=`). */
  customCodes: string[];
  onFocusPanel: (id: string) => void;
  onCustomChange: (codes: string[]) => void;
}

const NO_CODES: string[] = [];
const NO_CATALOG: LiquidityCatalogEntry[] = [];
const CUSTOM_GROUPS = [
  ['RATE', '利率'],
  ['SPREAD', '利差（bp）'],
  ['STOCK', '存量'],
  ['FACILITY', '联储工具'],
  ['CREDIT', '信用'],
  ['PRESSURE', '压力'],
  ['POLICY', '政策'],
  ['BALANCE_SHEET', '资产负债表'],
  ['MANUAL', '手动序列'],
] as const;
const TOC = [{ id: CUSTOM_PANEL_ID, title: '自定义' }, ...TREND_TOC];
const ALL_PANEL_IDS = TOC.map(t => t.id);

function PresetChart({
  def,
  from,
  to,
  catalog,
  manualCodes,
  events,
}: {
  def: PanelDef;
  from: string;
  to: string;
  catalog: Map<string, LiquidityCatalogEntry>;
  manualCodes: string[];
  events: ChartEvent[];
}) {
  const codes = useMemo(() => panelCodes(def, manualCodes), [def, manualCodes]);
  const query = useLiquiditySeries(codes, from, to);
  const series = useMemo(
    () => (query.data ? buildPanelSeries(def, query.data, catalog, manualCodes) : []),
    [def, query.data, catalog, manualCodes],
  );

  if (query.isError)
    return <InlineError message={getErrorMessage(query.error, '加载失败')} onRetry={() => void query.refetch()} />;
  if (query.isLoading) return <SkeletonBlock />;
  if (series.length === 0)
    return <div className={styles.notice}>该区间内暂无数据（可能需要先配置 FRED Key 或录入手动序列）</div>;
  return <TimeSeriesChart series={series} markLines={def.markLines} events={events} label={def.title} />;
}

/** The reserve scatter covers its own fixed history (2018-04 onwards), so it ignores the range bar. */
function ScatterChart() {
  const query = useLiquidityScatter();
  const data = query.data;
  if (query.isError)
    return (
      <InlineError message={getErrorMessage(query.error, '散点图加载失败')} onRetry={() => void query.refetch()} />
    );
  if (query.isLoading || !data) return <SkeletonBlock />;
  if (data.length === 0)
    return (
      <div className={styles.notice}>
        暂无数据：散点图需要准备金与银行总资产（FRED），请先配置 FRED API Key 并同步。
      </div>
    );
  const latest = data[data.length - 1];
  return (
    <>
      <p className={styles.panelNote}>
        横轴越往左，系统准备金越稀缺；纵轴越高，回购利率相对 IORB 越贵。最新一周（周三 {latest.weekEnd}）： 准备金比例{' '}
        {formatValue(latest.ratio, '%')}，TGCR − IORB {formatValue(latest.tgcrIorb, 'bp')}。
      </p>
      <ReserveScatterChart points={data} />
      <p className={styles.footnote}>
        近似口径，仅供参考：高盛原图横轴用「周内最小值」，这里只有周度准备金（周均值），ON RRP 取当周日度均值。纵轴截取
        −20 ~ +25bp，更极端的个别周（如 2018–2019 年）不显示。不随上方区间切换。
      </p>
    </>
  );
}

export function TrendsTab({ focusPanel, customCodes, onFocusPanel, onCustomChange }: Props) {
  const today = todayIso();
  const { params, update } = useQueryParams();
  const range = parseTrendRange(params.get('range'));
  const preset = range.preset;
  const [showEvents, setShowEvents] = useState(false);
  const layout = usePanelLayout('liq-trends-collapsed', focusPanel);

  const from = range.preset === 'CUSTOM' ? range.from : rangeStart(range.preset, today);
  const to = range.preset === 'CUSTOM' ? range.to : today;
  const validRange = from <= to;

  /** The range lives in `?range=` so a refresh, Back or a shared link keeps it (L-F2). */
  function setRange(next: TrendRange) {
    update({ range: trendRangeParam(next) }, { replace: true });
  }
  const setPreset = (p: RangePreset | 'CUSTOM') =>
    setRange(p === 'CUSTOM' ? { preset: 'CUSTOM', from, to } : { preset: p });
  const setCustomFrom = (value: string) => setRange({ preset: 'CUSTOM', from: value, to });
  const setCustomTo = (value: string) => setRange({ preset: 'CUSTOM', from, to: value });
  const customFrom = from;
  const customTo = to;

  const catalog = useLiquidityCatalog().data ?? NO_CATALOG;
  const catalogByCode = useMemo(() => new Map(catalog.map(c => [c.code, c])), [catalog]);
  const manualCodes = useMemo(() => catalog.filter(c => c.kind === 'MANUAL').map(c => c.code), [catalog]);
  const customQuery = useLiquiditySeries(customCodes.length > 0 ? customCodes : NO_CODES, from, to);

  const eventsQuery = useLiquidityEvents(from, to, showEvents && validRange);
  const events = useMemo<ChartEvent[]>(
    () => (showEvents ? (eventsQuery.data ?? []).map(e => ({ date: e.eventDate, title: e.title })) : []),
    [showEvents, eventsQuery.data],
  );

  function selectPanel(id: string) {
    if (id === focusPanel) flashPanel(id);
    else onFocusPanel(id);
  }

  return (
    <div className={styles.trends}>
      <PanelToc
        items={TOC}
        activeId={focusPanel}
        isCollapsed={layout.isCollapsed}
        onSelect={selectPanel}
        onExpandAll={layout.expandAll}
        onCollapseAll={() => layout.collapseAll(ALL_PANEL_IDS)}
      />
      <div className={styles.rangeBar}>
        {RANGE_PRESETS.map(p => (
          <button
            key={p.id}
            type="button"
            className={styles.chip}
            data-active={preset === p.id}
            onClick={() => setPreset(p.id)}
          >
            {p.label}
          </button>
        ))}
        <button
          type="button"
          className={styles.chip}
          data-active={preset === 'CUSTOM'}
          onClick={() => setPreset('CUSTOM')}
        >
          自定义
        </button>
        {preset === 'CUSTOM' && (
          <>
            <input
              type="date"
              className={styles.input}
              value={customFrom}
              max={customTo}
              onChange={e => setCustomFrom(e.target.value)}
            />
            <span className={styles.muted}>~</span>
            <input
              type="date"
              className={styles.input}
              value={customTo}
              min={customFrom}
              onChange={e => setCustomTo(e.target.value)}
            />
          </>
        )}
        <label className={styles.check}>
          <input type="checkbox" checked={showEvents} onChange={e => setShowEvents(e.target.checked)} />
          叠加市场事件
        </label>
      </div>

      {!validRange ? (
        <div className={styles.notice} data-tone="warn">
          起始日期不能晚于结束日期
        </div>
      ) : (
        <>
          <CustomSeriesPanel
            codes={customCodes}
            onChange={onCustomChange}
            catalog={catalog}
            groups={CUSTOM_GROUPS}
            query={customQuery}
            events={events}
            collapsed={layout.isCollapsed(CUSTOM_PANEL_ID)}
            onToggle={layout.toggle}
            action={
              <ExportCsvButton
                fetchCsv={() => exportLiquiditySeriesCsv(customCodes, from, to)}
                fileName={`liquidity-custom-${from}_${to}.csv`}
              />
            }
          />
          {PANELS.flatMap(def => {
            const panel = (
              <CollapsiblePanel
                key={def.id}
                id={def.id}
                title={def.title}
                note={def.note}
                collapsed={layout.isCollapsed(def.id)}
                onToggle={layout.toggle}
                action={
                  <ExportCsvButton
                    fetchCsv={() => exportLiquiditySeriesCsv(panelCodes(def, manualCodes), from, to)}
                    fileName={`liquidity-${def.id}-${from}_${to}.csv`}
                  />
                }
              >
                <PresetChart
                  def={def}
                  from={from}
                  to={to}
                  catalog={catalogByCode}
                  manualCodes={manualCodes}
                  events={events}
                />
              </CollapsiblePanel>
            );
            if (def.id !== SCATTER_PANEL.after) return [panel];
            return [
              panel,
              <CollapsiblePanel
                key={SCATTER_PANEL.id}
                id={SCATTER_PANEL.id}
                title={SCATTER_PANEL.title}
                height={420}
                collapsed={layout.isCollapsed(SCATTER_PANEL.id)}
                onToggle={layout.toggle}
              >
                <ScatterChart />
              </CollapsiblePanel>,
            ];
          })}
        </>
      )}
    </div>
  );
}
