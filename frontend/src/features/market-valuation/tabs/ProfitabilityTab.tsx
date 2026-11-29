import { useMemo, useState } from 'react';
import { exportMvSeriesCsv, getErrorMessage, type MvCatalogEntry, type MvWindow } from '../../../api';
import { CollapsiblePanel, PanelToc } from '../../../shared/ui/macro/Panels';
import { ExportCsvButton } from '../../../shared/ui/macro/ExportCsvButton';
import { InlineError, SkeletonBlock } from '../../../shared/ui/macro/States';
import { flashPanel, usePanelLayout } from '../../../shared/ui/macro/usePanelLayout';
import { CustomSeriesPanel } from '../../../shared/charts/CustomSeriesPanel';
import { CUSTOM_PANEL_ID } from '../../../shared/charts/customSeries';
import type { ChartEvent } from '../../../shared/charts/TimeSeriesChart';
import { subtractMonths, todayIso } from '../../../shared/utils/date';
import { DecompositionChart, type DecompositionBasis } from '../charts/DecompositionChart';
import { PbRoeScatterChart } from '../charts/PbRoeScatterChart';
import { MV_PICKER_GROUPS, panelCodes, PROFIT_PANELS } from '../mvPanels';
import { useMvCatalog, useMvDecomposition, useMvEvents, useMvScatter, useMvSeries } from '../mvQueries';
import { chartRangeStart, useChartRangeParam } from '../mvUtils';
import { RangeBar, SeriesChart } from '../SeriesPanel';
import styles from '../MarketValuation.module.css';

interface Props {
  focusPanel: string | null;
  /** Indicators without a preset panel, opened from an overview card. */
  customCodes: string[];
  onFocusPanel: (id: string) => void;
  onCustomChange: (codes: string[]) => void;
  pctWindow: MvWindow;
  /** Date of the latest multpl sales / book value per share (they lag by more than a year). */
  fundamentalsDate: string | null;
}

const NO_CATALOG: MvCatalogEntry[] = [];
const NO_CODES: string[] = [];
const NO_EVENTS: ChartEvent[] = [];
const BASES: { id: DecompositionBasis; label: string; note: string }[] = [
  { id: 'ttm', label: 'TTM', note: '盈利项 = 价格 / TTM PE（报告口径）' },
  { id: 'cape', label: 'CAPE', note: '盈利项 = 10 年平滑盈利（价格 / CAPE）' },
  {
    id: 'forward',
    label: '远期',
    note: '盈利项 = FactSet 隐含远期 EPS（最近一期报告，2017 年起）；估值项 = 当日价格 ÷ 该 EPS',
  },
];
/** The parts compound (1 + 盈利)(1 + 估值) = 1 + 总回报, so the stacked bars differ from ◆ by the cross term. */
const DECOMPOSITION_NOTE =
  '◆ 为总回报。两部分按对数拆分，相乘（而不是相加）等于总回报，所以柱高之和与 ◆ 会差一个交叉项，期限越长、涨幅越大差得越多。';
const DECOMPOSITION = { id: 'decomposition', title: '回报拆解：盈利增长 vs 估值扩张' };
const SCATTER = { id: 'pb-roe', title: 'PB–ROE 散点' };
const PRESET_TOC = [...PROFIT_PANELS.map(p => ({ id: p.id, title: p.title })), DECOMPOSITION, SCATTER];

function DecompositionBody() {
  const query = useMvDecomposition();
  const [basis, setBasis] = useState<DecompositionBasis>('ttm');
  const rows = query.data ?? [];
  const hasData = rows.some(r => r[basis] != null);

  return (
    <>
      <div className={styles.rangeBar}>
        {BASES.map(b => (
          <button
            key={b.id}
            type="button"
            className={styles.chip}
            data-active={basis === b.id}
            onClick={() => setBasis(b.id)}
          >
            {b.label}
          </button>
        ))}
        <span className={styles.muted}>{BASES.find(b => b.id === basis)?.note}</span>
      </div>
      {query.isError ? (
        <InlineError message={getErrorMessage(query.error, '回报拆解加载失败')} onRetry={() => void query.refetch()} />
      ) : query.isLoading ? (
        <SkeletonBlock />
      ) : !hasData ? (
        <div className={styles.notice}>该口径暂无数据{basis === 'forward' ? '（FactSet 历史尚未覆盖起点）' : ''}</div>
      ) : (
        <>
          <DecompositionChart rows={rows} basis={basis} />
          <p className={styles.muted}>{DECOMPOSITION_NOTE}</p>
        </>
      )}
    </>
  );
}

function ScatterBody() {
  const query = useMvScatter();
  if (query.isError)
    return (
      <InlineError message={getErrorMessage(query.error, '散点图加载失败')} onRetry={() => void query.refetch()} />
    );
  if (query.isLoading) return <SkeletonBlock />;
  if (!query.data || query.data.length === 0)
    return <div className={styles.notice}>暂无数据（需要 multpl 的 PB 与每股收益 / 净资产）</div>;
  return <PbRoeScatterChart points={query.data} />;
}

export function ProfitabilityTab({
  focusPanel,
  customCodes,
  onFocusPanel,
  onCustomChange,
  pctWindow,
  fundamentalsDate,
}: Props) {
  const today = todayIso();
  const [range, setRange] = useChartRangeParam();
  const [showEvents, setShowEvents] = useState(false);
  const layout = usePanelLayout('mv-profitability-collapsed', focusPanel);

  const from = chartRangeStart(range, today);
  const longRange = from < subtractMonths(today, 240);
  const catalog = useMvCatalog().data ?? NO_CATALOG;
  const byCode = useMemo(() => new Map(catalog.map(c => [c.code, c])), [catalog]);
  const customQuery = useMvSeries(customCodes.length > 0 ? customCodes : NO_CODES, from, today);
  const showCustom = customCodes.length > 0;
  const toc = showCustom ? [{ id: CUSTOM_PANEL_ID, title: '所选指标' }, ...PRESET_TOC] : PRESET_TOC;

  const eventsQuery = useMvEvents(from, today, showEvents);
  const events = useMemo<ChartEvent[]>(
    () => (showEvents ? (eventsQuery.data ?? []).map(e => ({ date: e.eventDate, title: e.title })) : NO_EVENTS),
    [showEvents, eventsQuery.data],
  );

  return (
    <div className={styles.trends}>
      <PanelToc
        items={toc}
        activeId={focusPanel}
        isCollapsed={layout.isCollapsed}
        onSelect={id => (id === focusPanel ? flashPanel(id) : onFocusPanel(id))}
        onExpandAll={layout.expandAll}
        onCollapseAll={() => layout.collapseAll(toc.map(t => t.id))}
      />
      <RangeBar range={range} onChange={setRange}>
        <label className={styles.check}>
          <input type="checkbox" checked={showEvents} onChange={e => setShowEvents(e.target.checked)} />
          叠加市场事件
        </label>
      </RangeBar>
      {fundamentalsDate && (
        <p className={styles.footnote}>
          multpl 每股销售额 / 净资产的最新数据日期为 {fundamentalsDate}（滞后较严重），净利率与 ROE 只到该日期。
        </p>
      )}
      {showCustom && (
        <CustomSeriesPanel
          codes={customCodes}
          onChange={onCustomChange}
          catalog={catalog}
          groups={MV_PICKER_GROUPS}
          query={{ ...customQuery, data: customQuery.data?.series }}
          events={events}
          collapsed={layout.isCollapsed(CUSTOM_PANEL_ID)}
          onToggle={layout.toggle}
          action={
            <ExportCsvButton
              fetchCsv={() => exportMvSeriesCsv(customCodes, from, today)}
              fileName={`valuation-custom-${from}_${today}.csv`}
            />
          }
        />
      )}
      {PROFIT_PANELS.map(def => (
        <CollapsiblePanel
          key={def.id}
          id={def.id}
          title={def.title}
          note={def.note}
          collapsed={layout.isCollapsed(def.id)}
          onToggle={layout.toggle}
          action={
            <ExportCsvButton
              fetchCsv={() => exportMvSeriesCsv(panelCodes(def, byCode, longRange), from, today)}
              fileName={`valuation-${def.id}-${from}_${today}.csv`}
            />
          }
        >
          <SeriesChart def={def} from={from} to={today} pctWindow={pctWindow} catalog={byCode} events={events} />
        </CollapsiblePanel>
      ))}
      <CollapsiblePanel
        id={DECOMPOSITION.id}
        title={DECOMPOSITION.title}
        collapsed={layout.isCollapsed(DECOMPOSITION.id)}
        onToggle={layout.toggle}
        note="总回报 = 盈利贡献 + 估值贡献（对数相加）；图中按各自对数收益换算成百分数，所以柱的高度相加不等于总回报（乘法关系）。"
      >
        <DecompositionBody />
      </CollapsiblePanel>
      <CollapsiblePanel
        id={SCATTER.id}
        title={SCATTER.title}
        collapsed={layout.isCollapsed(SCATTER.id)}
        onToggle={layout.toggle}
        note="等 PE 线满足 PB = PE × ROE / 100。PB / PE = ROE；美股大量回购压缩净资产，PB 与 ROE 会被同时抬高。"
      >
        <ScatterBody />
      </CollapsiblePanel>
    </div>
  );
}
