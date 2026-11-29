import { useMemo } from 'react';
import type { LineSeriesOption } from 'echarts/charts';
import { getErrorMessage, type MvReturnBand, type MvWindow } from '../../api';
import { EChart } from '../../shared/charts/EChart';
import { useChartPalette } from '../../shared/charts/chartPalette';
import type { ECOption } from '../../shared/charts/echartsCore';
import { downloadCsv } from '../../shared/utils/csv';
import { InlineError } from '../../shared/ui/macro/States';
import { forwardCell, historyCsvRows, splitHistory } from './mvHistory';
import { useMvTemperatureHistory } from './mvQueries';
import { windowLabel } from './mvUtils';
import styles from './MarketValuation.module.css';

type MarkAreaData = NonNullable<NonNullable<LineSeriesOption['markArea']>['data']>;

/** The thermometer's levels as background bands; hues as the percentile scale (TemperatureBar). */
const LEVEL_BANDS: { from: number; to: number; color: string }[] = [
  { from: 0, to: 20, color: '#059669' },
  { from: 20, to: 40, color: '#84b52a' },
  { from: 40, to: 60, color: '#888888' },
  { from: 60, to: 80, color: '#e8870e' },
  { from: 80, to: 95, color: '#e11d48' },
  { from: 95, to: 100, color: '#9f1239' },
];

function ReturnTable({ title, bands, note }: { title: string; bands: MvReturnBand[]; note: string }) {
  const horizons = bands[0]?.forward.map(f => f.years) ?? [];
  return (
    <div>
      <h4 className={styles.subTitle}>{title}</h4>
      <div className={styles.tableScroll}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th>分档</th>
              <th className={styles.num}>月数</th>
              {horizons.map(y => (
                <th key={y} className={styles.num}>
                  未来 {y} 年
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {bands.map(b => (
              <tr key={b.label} data-current={b.current || undefined}>
                <td>
                  {b.label}
                  {b.current && (
                    <span className={styles.badge} data-kind="estimate">
                      当前
                    </span>
                  )}
                </td>
                <td className={styles.num}>{b.months}</td>
                {b.forward.map(f => {
                  const cell = forwardCell(f);
                  return (
                    <td key={f.years} className={styles.num} title={cell.title}>
                      {cell.text}
                      {f.n > 0 && <span className={styles.rowNote}> ({f.n})</span>}
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className={styles.footnote}>{note}</p>
    </div>
  );
}

/** Month-end thermometer since 1990 and the real returns that followed each band (V-U3); fetched only while open. */
export function TemperatureHistory({ pctWindow }: { pctWindow: MvWindow }) {
  const palette = useChartPalette();
  const history = useMvTemperatureHistory(pctWindow, true);
  const data = history.data;

  const option = useMemo<ECOption | null>(() => {
    if (!data) return null;
    const { conclusive, reference } = splitHistory(data.points);
    const bands: MarkAreaData = LEVEL_BANDS.map(b => [
      { yAxis: b.from, itemStyle: { color: b.color, opacity: 0.08 } },
      { yAxis: b.to },
    ]);
    return {
      animation: false,
      grid: { left: 8, right: 16, top: 30, bottom: 56, containLabel: true },
      legend: { top: 0, data: ['温度', '参考值（有效分量 < 3）'] },
      tooltip: {
        trigger: 'axis',
        confine: true,
        valueFormatter: v => (typeof v === 'number' ? v.toFixed(1) : '—'),
      },
      xAxis: { type: 'time' },
      yAxis: { type: 'value', min: 0, max: 100, interval: 20 },
      dataZoom: [{ type: 'inside' }, { type: 'slider', height: 18, bottom: 8 }],
      series: [
        {
          name: '温度',
          type: 'line',
          showSymbol: false,
          connectNulls: false,
          data: conclusive,
          lineStyle: { width: 2, color: palette.series[0] },
          itemStyle: { color: palette.series[0] },
          markArea: { silent: true, data: bands },
          markLine: {
            silent: true,
            symbol: 'none',
            animation: false,
            lineStyle: { color: palette.textMuted, type: 'dashed', width: 1 },
            label: { color: palette.textMuted, fontSize: 10 },
            data: [
              { yAxis: 80, label: { formatter: '80 昂贵' } },
              { yAxis: 20, label: { formatter: '20 极便宜' } },
            ],
          },
        },
        {
          name: '参考值（有效分量 < 3）',
          type: 'line',
          showSymbol: false,
          connectNulls: false,
          data: reference,
          lineStyle: { width: 1.5, type: 'dashed', color: palette.textMuted },
          itemStyle: { color: palette.textMuted },
        },
      ],
    };
  }, [data, palette]);

  if (history.isError) {
    return (
      <InlineError
        message={getErrorMessage(history.error, '温度历史加载失败')}
        onRetry={() => void history.refetch()}
      />
    );
  }
  if (!data || !option) return <div className={styles.muted}>正在按月回算温度（首次约 10 秒）…</div>;

  return (
    <div className={styles.history}>
      <div className={styles.historyHead}>
        <span className={styles.muted}>月末温度（{windowLabel(data.window)}滚动窗口，1990 年起）</span>
        <button
          type="button"
          className={styles.toggleLink}
          onClick={() => downloadCsv(historyCsvRows(data.points), `valuation-temperature-${data.window}.csv`)}
        >
          导出 CSV
        </button>
      </div>
      <EChart option={option} height={240} label="估值温度历史" />
      <div className={styles.historyTables}>
        <ReturnTable
          title="温度分档 → 随后的年化实际全收益"
          bands={data.bands}
          note="只统计结论有效的月份（约 2004 年起）；括号内为有完整期限的月数。样本短、相邻月份高度重叠，仅供参考。"
        />
        <ReturnTable
          title={`CAPE 分位（前 20 年）→ 随后的年化实际全收益，1891 年起${data.capePercentile != null ? `；当前分位 ${Math.round(data.capePercentile)}` : ''}`}
          bands={data.capeBands}
          note="长历史交叉验证：只看 CAPE 一项，样本覆盖 130 多年。"
        />
      </div>
      <ul className={styles.historyNotes}>
        {data.notes.map(n => (
          <li key={n}>{n}</li>
        ))}
        {data.returnsThrough && (
          <li>回报数据截至 {data.returnsThrough.slice(0, 7)}（multpl 盈利数据约滞后 2 个月）。</li>
        )}
      </ul>
    </div>
  );
}
