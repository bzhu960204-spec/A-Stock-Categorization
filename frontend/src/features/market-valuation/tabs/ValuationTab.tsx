import { useMemo, useState } from 'react';
import { exportMvSeriesCsv, type MvCatalogEntry, type MvWindow } from '../../../api';
import { CollapsiblePanel, PanelToc } from '../../../shared/ui/macro/Panels';
import { ExportCsvButton } from '../../../shared/ui/macro/ExportCsvButton';
import { flashPanel, usePanelLayout } from '../../../shared/ui/macro/usePanelLayout';
import { CustomSeriesPanel } from '../../../shared/charts/CustomSeriesPanel';
import { CUSTOM_PANEL_ID } from '../../../shared/charts/customSeries';
import type { ChartEvent } from '../../../shared/charts/TimeSeriesChart';
import { subtractMonths, todayIso } from '../../../shared/utils/date';
import { panelCodes, VALUATION_PANELS, MV_PICKER_GROUPS } from '../mvPanels';
import { useMvCatalog, useMvEvents, useMvSeries } from '../mvQueries';
import { chartRangeStart, useChartRangeParam } from '../mvUtils';
import { RangeBar, SeriesChart } from '../SeriesPanel';
import styles from '../MarketValuation.module.css';

interface Props {
  focusPanel: string | null;
  customCodes: string[];
  onFocusPanel: (id: string) => void;
  onCustomChange: (codes: string[]) => void;
  pctWindow: MvWindow;
}

const NO_CATALOG: MvCatalogEntry[] = [];
const NO_CODES: string[] = [];
const TOC = [{ id: CUSTOM_PANEL_ID, title: '自定义' }, ...VALUATION_PANELS.map(p => ({ id: p.id, title: p.title }))];
const ALL_PANEL_IDS = TOC.map(t => t.id);

export function ValuationTab({ focusPanel, customCodes, onFocusPanel, onCustomChange, pctWindow }: Props) {
  const today = todayIso();
  const [range, setRange] = useChartRangeParam();
  const [showEvents, setShowEvents] = useState(false);
  const layout = usePanelLayout('mv-valuation-collapsed', focusPanel);

  const from = chartRangeStart(range, today);
  const longRange = from < subtractMonths(today, 240);
  const catalog = useMvCatalog().data ?? NO_CATALOG;
  const byCode = useMemo(() => new Map(catalog.map(c => [c.code, c])), [catalog]);
  const customQuery = useMvSeries(customCodes.length > 0 ? customCodes : NO_CODES, from, today);

  const eventsQuery = useMvEvents(from, today, showEvents);
  const events = useMemo<ChartEvent[]>(
    () => (showEvents ? (eventsQuery.data ?? []).map(e => ({ date: e.eventDate, title: e.title })) : []),
    [showEvents, eventsQuery.data],
  );

  return (
    <div className={styles.trends}>
      <PanelToc
        items={TOC}
        activeId={focusPanel}
        isCollapsed={layout.isCollapsed}
        onSelect={id => (id === focusPanel ? flashPanel(id) : onFocusPanel(id))}
        onExpandAll={layout.expandAll}
        onCollapseAll={() => layout.collapseAll(ALL_PANEL_IDS)}
      />
      <RangeBar range={range} onChange={setRange}>
        <label className={styles.check}>
          <input type="checkbox" checked={showEvents} onChange={e => setShowEvents(e.target.checked)} />
          叠加市场事件
        </label>
      </RangeBar>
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
      {VALUATION_PANELS.map(def => (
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
    </div>
  );
}
