import { useMemo, useState, type ReactNode } from 'react';
import { getErrorMessage } from '../../api';
import { CollapsiblePanel } from '../ui/macro/Panels';
import { InlineError, SkeletonBlock } from '../ui/macro/States';
import {
  buildCustomChart,
  CUSTOM_MODES,
  CUSTOM_PANEL_ID,
  MAX_CUSTOM_SERIES,
  wouldAddThirdUnit,
  type CustomCatalogEntry,
  type CustomMode,
} from './customSeries';
import { TimeSeriesChart, type ChartEvent } from './TimeSeriesChart';
import styles from '../ui/macro/Macro.module.css';

interface PickerEntry extends CustomCatalogEntry {
  group: string;
  description?: string | null;
}

interface SeriesQuery {
  data: Record<string, [string, number][]> | undefined;
  isLoading: boolean;
  isError: boolean;
  error: unknown;
  refetch: () => unknown;
}

interface Props {
  codes: string[];
  onChange: (codes: string[]) => void;
  catalog: PickerEntry[];
  groups: readonly (readonly [string, string])[];
  /** The caller's series query for `codes`. */
  query: SeriesQuery;
  events: ChartEvent[];
  collapsed: boolean;
  onToggle: (id: string) => void;
  /** Shown in the title line, e.g. the CSV export of the selected series. */
  action?: ReactNode;
}

/** "Pick any indicators" panel shared by both trend pages (L-U5: no third unit in raw mode; z-score / % change modes). */
export function CustomSeriesPanel({
  codes,
  onChange,
  catalog,
  groups,
  query,
  events,
  collapsed,
  onToggle,
  action,
}: Props) {
  const [open, setOpen] = useState(false);
  const [mode, setMode] = useState<CustomMode>('raw');
  const byCode = useMemo(() => new Map(catalog.map(c => [c.code, c])), [catalog]);
  const selectedUnits = codes.map(c => byCode.get(c)?.unit ?? '');
  const chart = useMemo(
    () => (query.data ? buildCustomChart(codes, query.data, byCode, mode) : null),
    [query.data, codes, byCode, mode],
  );

  function toggle(code: string) {
    if (codes.includes(code)) onChange(codes.filter(c => c !== code));
    else if (codes.length < MAX_CUSTOM_SERIES) onChange([...codes, code]);
  }

  function disabledReason(item: PickerEntry): string | null {
    if (codes.includes(item.code)) return null;
    if (codes.length >= MAX_CUSTOM_SERIES) return `最多选 ${MAX_CUSTOM_SERIES} 个`;
    if (mode === 'raw' && wouldAddThirdUnit(item.unit, selectedUnits))
      return '原值模式最多两种单位；切换到 z-score 或变化率可以混合任意单位';
    return null;
  }

  const note =
    mode === 'raw'
      ? `任选最多 ${MAX_CUSTOM_SERIES} 个指标，按单位自动分配左右两个轴（最多两种单位，会引入第三种单位的选项已置灰）。`
      : CUSTOM_MODES.find(m => m.id === mode)?.title;

  return (
    <CollapsiblePanel
      id={CUSTOM_PANEL_ID}
      title="自定义面板"
      note={note}
      collapsed={collapsed}
      onToggle={onToggle}
      lazy={false}
      action={codes.length > 0 ? action : undefined}
    >
      <div className={styles.customBar}>
        <button type="button" className="cancel-btn" onClick={() => setOpen(v => !v)}>
          {open ? '收起指标列表' : '选择指标'}
        </button>
        <span className={styles.muted}>
          已选 {codes.length}/{MAX_CUSTOM_SERIES}
        </span>
        {codes.length > 0 && (
          <button type="button" className="cancel-btn" onClick={() => onChange([])}>
            清空
          </button>
        )}
        <span className={styles.modeGroup} role="group" aria-label="显示模式">
          {CUSTOM_MODES.map(m => (
            <button
              key={m.id}
              type="button"
              className={styles.modeChip}
              data-active={mode === m.id}
              title={m.title}
              onClick={() => setMode(m.id)}
            >
              {m.label}
            </button>
          ))}
        </span>
      </div>
      {open && (
        <div className={styles.picker}>
          {groups.map(([group, label]) => {
            const items = catalog.filter(c => c.group === group);
            if (items.length === 0) return null;
            return (
              <div key={group}>
                <div className={styles.pickerGroupTitle}>{label}</div>
                {items.map(item => {
                  const reason = disabledReason(item);
                  return (
                    <label
                      key={item.code}
                      className={styles.check}
                      data-disabled={reason != null}
                      title={reason ?? item.description ?? undefined}
                    >
                      <input
                        type="checkbox"
                        checked={codes.includes(item.code)}
                        onChange={() => toggle(item.code)}
                        disabled={reason != null}
                      />
                      {item.name} <span className={styles.muted}>{item.unit}</span>
                    </label>
                  );
                })}
              </div>
            );
          })}
        </div>
      )}
      {codes.length === 0 ? (
        <div className={styles.notice}>请选择要绘制的指标</div>
      ) : query.isError ? (
        <InlineError
          message={getErrorMessage(query.error, '自定义面板加载失败')}
          onRetry={() => void query.refetch()}
        />
      ) : query.isLoading ? (
        <SkeletonBlock />
      ) : !chart ? (
        <div className={styles.notice} data-tone="warn">
          所选指标包含超过两种单位，请切换到 z-score / 变化率模式，或取消部分指标。
        </div>
      ) : chart.series.length === 0 ? (
        <div className={styles.notice}>该区间内暂无数据</div>
      ) : (
        <>
          <TimeSeriesChart series={chart.series} events={events} label="自定义面板" />
          {chart.skipped.length > 0 && (
            <p className={styles.muted}>
              未显示（该模式下无法计算）：{chart.skipped.map(c => byCode.get(c)?.name ?? c).join('、')}
            </p>
          )}
        </>
      )}
    </CollapsiblePanel>
  );
}
