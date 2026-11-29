import { useMemo, type ReactNode } from 'react';
import { getErrorMessage, type MvCatalogEntry, type MvWindow } from '../../api';
import { InlineError, SkeletonBlock } from '../../shared/ui/macro/States';
import { subtractMonths } from '../../shared/utils/date';
import { TimeSeriesChart, type ChartEvent } from '../../shared/charts/TimeSeriesChart';
import { buildPanel, panelCodes, type PanelDef } from './mvPanels';
import { useMvSeries } from './mvQueries';
import { CHART_RANGES, type ChartRange } from './mvUtils';
import styles from './MarketValuation.module.css';

export function PanelShell({ title, note, children }: { title: string; note?: string; children: ReactNode }) {
  return (
    <section className={styles.panel}>
      <h3 className={styles.panelTitle}>{title}</h3>
      {note && <p className={styles.panelNote}>{note}</p>}
      {children}
    </section>
  );
}

export function RangeBar({
  range,
  onChange,
  children,
}: {
  range: ChartRange;
  onChange: (range: ChartRange) => void;
  children?: ReactNode;
}) {
  return (
    <div className={styles.rangeBar}>
      {CHART_RANGES.map(r => (
        <button
          key={r.id}
          type="button"
          className={styles.chip}
          data-active={range === r.id}
          onClick={() => onChange(r.id)}
        >
          {r.label}
        </button>
      ))}
      {children}
    </div>
  );
}

interface Props {
  def: PanelDef;
  from: string;
  to: string;
  pctWindow: MvWindow;
  catalog: Map<string, MvCatalogEntry>;
  events: ChartEvent[];
}

/** One preset chart: fetches its own series and overlays the window statistics when the panel asks for them. */
export function SeriesChart({ def, from, to, pctWindow, catalog, events }: Props) {
  const longRange = from < subtractMonths(to, 240);
  const codes = useMemo(() => panelCodes(def, catalog, longRange), [def, catalog, longRange]);
  const query = useMvSeries(codes, from, to, def.statsCode ? pctWindow : undefined);
  const built = useMemo(
    () => (query.data ? buildPanel(def, query.data, catalog, longRange, pctWindow) : null),
    [def, query.data, catalog, longRange, pctWindow],
  );

  if (query.isError)
    return (
      <InlineError
        message={getErrorMessage(query.error, `${def.title} 加载失败`)}
        onRetry={() => void query.refetch()}
      />
    );
  if (query.isLoading || !built) return <SkeletonBlock />;
  if (built.series.length === 0)
    return <div className={styles.notice}>该区间内暂无数据（可能仍在初始化，或需要先配置 FRED Key）</div>;
  return (
    <TimeSeriesChart series={built.series} markLines={built.markLines} events={events} label={def.title} endLabels />
  );
}
