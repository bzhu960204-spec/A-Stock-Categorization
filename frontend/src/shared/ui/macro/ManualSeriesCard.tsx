import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getErrorMessage, type ObservationRow } from '../../../api';
import { useConfirm, useToast } from '../feedback/useFeedback';
import { todayIso } from '../../utils/date';
import { parseObservationLines } from '../../utils/observations';
import { invalidateSeries } from '../../utils/queryInvalidation';
import styles from './Settings.module.css';

/** The server returns at most this many of the newest rows; the table pages through them. */
const MAX_ROWS = 500;
const PAGE_SIZE = 20;

/** How one module stores manual observations; both modules expose the same endpoints under their own prefix. */
export interface ManualSeriesApi {
  /** Root of the module's query keys (e.g. "liquidity"); the observation list lives under [root, "observations", code]. */
  root: string;
  /** Query-key segments that show manual series and must reload after an edit (C12: nothing else does). */
  affected: readonly string[];
  fetchLatest: (code: string, limit: number) => Promise<ObservationRow[]>;
  save: (code: string, points: { date: string; value: number }[]) => Promise<unknown>;
  deleteObservation: (code: string, date: string) => Promise<unknown>;
  deleteSeries: (code: string) => Promise<unknown>;
  /** Called after the series itself is deleted (catalog, series list). */
  onSeriesDeleted: () => Promise<unknown>;
  /** Optional "钉到总览" (V-U5); the module refreshes its own queries. */
  setPinned?: (code: string, pinned: boolean) => Promise<unknown>;
}

interface Props {
  series: { code: string; name: string; unit: string; description: string | null; pinned?: boolean };
  api: ManualSeriesApi;
  formatValue: (value: number, unit: string) => string;
  bulkPlaceholder: string;
}

interface Editing {
  date: string;
  newDate: string;
  value: string;
}

/**
 * One manual series in a settings drawer (C2, V-U5): single and bulk entry (Excel rows paste straight in), the newest 500 rows in
 * pages of 20 with in-place editing, the latest value in the header and, where supported, pinning to the overview.
 */
export function ManualSeriesCard({ series, api, formatValue, bulkPlaceholder }: Props) {
  const toast = useToast();
  const confirm = useConfirm();
  const queryClient = useQueryClient();
  const [date, setDate] = useState(todayIso());
  const [value, setValue] = useState('');
  const [bulk, setBulk] = useState('');
  const [busy, setBusy] = useState(false);
  const [page, setPage] = useState(0);
  const [editing, setEditing] = useState<Editing | null>(null);

  const latest = useQuery({
    queryKey: [api.root, 'observations', series.code],
    queryFn: () => api.fetchLatest(series.code, MAX_ROWS),
  });
  const rows = latest.data ?? [];
  const pages = Math.max(1, Math.ceil(rows.length / PAGE_SIZE));
  const current = Math.min(page, pages - 1);
  const visible = rows.slice(current * PAGE_SIZE, (current + 1) * PAGE_SIZE);
  const newest = rows[0];

  async function run(action: () => Promise<unknown>, success?: string): Promise<boolean> {
    setBusy(true);
    try {
      await action();
      await invalidateSeries(queryClient, api.root, series.code, api.affected);
      if (success) toast.success(success);
      return true;
    } catch (err) {
      toast.error(getErrorMessage(err, '操作失败，请重试。'));
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function addOne() {
    const v = Number(value);
    if (!date || value.trim() === '' || !Number.isFinite(v)) {
      toast.error('请填写日期和有效数值');
      return;
    }
    if (await run(() => api.save(series.code, [{ date, value: v }]), '已保存')) setValue('');
  }

  async function addBulk() {
    const parsed = parseObservationLines(bulk);
    if (parsed.errors.length > 0) {
      toast.error(parsed.errors.slice(0, 3).join('；'));
      return;
    }
    if (parsed.points.length === 0) {
      toast.error('没有可保存的行');
      return;
    }
    if (await run(() => api.save(series.code, parsed.points), `已保存 ${parsed.points.length} 条`)) setBulk('');
  }

  /** A changed date moves the observation: the new one is saved first, then the old one is deleted. */
  async function saveEdit() {
    if (!editing) return;
    const v = Number(editing.value);
    if (!editing.newDate || editing.value.trim() === '' || !Number.isFinite(v)) {
      toast.error('请填写日期和有效数值');
      return;
    }
    const moved = editing.newDate !== editing.date;
    if (moved && rows.some(([d]) => d === editing.newDate)
        && !await confirm({ message: `${editing.newDate} 已有数值，确定覆盖？`, confirmText: '覆盖', danger: true })) return;
    const ok = await run(async () => {
      await api.save(series.code, [{ date: editing.newDate, value: v }]);
      if (moved) await api.deleteObservation(series.code, editing.date);
    }, '已更新');
    if (ok) setEditing(null);
  }

  async function removeSeries() {
    const ok = await confirm({
      message: `确定删除手动序列「${series.name}」及其全部观测值？此操作不可恢复。`, confirmText: '删除', danger: true,
    });
    if (ok) await run(async () => { await api.deleteSeries(series.code); await api.onSeriesDeleted(); }, '已删除');
  }

  return (
    <div className={styles.manualCard}>
      <div className={styles.manualHead}>
        <strong>{series.name}</strong>
        <span className={styles.muted}>{series.code} · {series.unit}</span>
        <span className={styles.muted}>{newest ? `最新 ${formatValue(newest[1], series.unit)}（${newest[0]}）` : '暂无数据'}</span>
        {api.setPinned && (
          <label className={styles.muted} title="在总览显示这条序列的卡片">
            <input type="checkbox" checked={series.pinned ?? false} disabled={busy}
                   onChange={e => void run(() => api.setPinned!(series.code, e.target.checked), e.target.checked ? '已钉到总览' : '已取消钉选')} />
            {' '}钉到总览
          </label>
        )}
        <button type="button" className="cancel-btn" onClick={() => void removeSeries()} disabled={busy}>删除序列</button>
      </div>
      {series.description && <p className={styles.panelNote}>{series.description}</p>}
      <div className={styles.inlineForm}>
        <input className={styles.input} type="date" value={date} onChange={e => setDate(e.target.value)} />
        <input className={styles.inputNarrow} type="number" step="any" placeholder="数值" value={value}
               onChange={e => setValue(e.target.value)} onKeyDown={e => { if (e.key === 'Enter') void addOne(); }} />
        <button type="button" className="confirm-btn" onClick={() => void addOne()} disabled={busy}>录入</button>
      </div>
      <textarea className={styles.textarea} rows={3} value={bulk} onChange={e => setBulk(e.target.value)} placeholder={bulkPlaceholder} />
      <div className={styles.btnRow}>
        <button type="button" className="cancel-btn" onClick={() => void addBulk()} disabled={busy || !bulk.trim()}>批量保存</button>
        <span className={styles.muted}>可直接粘贴 Excel 的两列（日期、数值）；支持 2026/1/5 等日期、千分位和 %，首行表头会自动跳过。</span>
      </div>
      <div className={styles.tableScroll}>
        <table className={styles.table}>
          <thead><tr><th>日期（共 {rows.length}{rows.length >= MAX_ROWS ? '+' : ''} 条）</th><th className={styles.num}>数值</th><th /></tr></thead>
          <tbody>
            {visible.map(([d, v]) => (editing?.date === d ? (
              <tr key={d}>
                <td>
                  <input className={styles.input} type="date" value={editing.newDate} aria-label="日期"
                         onChange={e => setEditing({ ...editing, newDate: e.target.value })} />
                </td>
                <td className={styles.num}>
                  <input className={styles.inputNarrow} type="number" step="any" value={editing.value} aria-label="数值" autoFocus
                         onChange={e => setEditing({ ...editing, value: e.target.value })}
                         onKeyDown={e => { if (e.key === 'Enter') void saveEdit(); if (e.key === 'Escape') setEditing(null); }} />
                </td>
                <td className={styles.rowActions}>
                  <button type="button" className="confirm-btn" disabled={busy} onClick={() => void saveEdit()}>保存</button>
                  <button type="button" className="cancel-btn" disabled={busy} onClick={() => setEditing(null)}>取消</button>
                </td>
              </tr>
            ) : (
              <tr key={d}>
                <td>{d}</td>
                <td className={styles.num}>{formatValue(v, series.unit)}</td>
                <td className={styles.rowActions}>
                  <button type="button" className="cancel-btn" disabled={busy}
                          onClick={() => setEditing({ date: d, newDate: d, value: String(v) })}>编辑</button>
                  <button type="button" className="cancel-btn" disabled={busy}
                          onClick={() => void run(() => api.deleteObservation(series.code, d))}>删除</button>
                </td>
              </tr>
            )))}
            {!latest.isLoading && rows.length === 0 && <tr><td colSpan={3} className={styles.muted}>暂无观测值</td></tr>}
          </tbody>
        </table>
      </div>
      {pages > 1 && (
        <div className={styles.btnRow}>
          <button type="button" className="cancel-btn" disabled={current === 0} onClick={() => setPage(current - 1)}>上一页</button>
          <span className={styles.muted}>第 {current + 1} / {pages} 页</span>
          <button type="button" className="cancel-btn" disabled={current >= pages - 1} onClick={() => setPage(current + 1)}>下一页</button>
        </div>
      )}
    </div>
  );
}
