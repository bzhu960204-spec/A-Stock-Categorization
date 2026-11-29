import { useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { getErrorMessage, retryMvFactsetReport, saveMvFactsetManual, type MvFactsetReport } from '../../../api';
import { useToast } from '../../../shared/ui/feedback/useFeedback';
import { addDays } from '../../../shared/utils/date';
import { factsetEta, needsManualPe } from '../mvFactset';
import { MV_KEY, MV_SYNC_STATUS_KEY, useMvFactsetReports, useMvSyncStatus } from '../mvQueries';
import styles from '../../../shared/ui/macro/Settings.module.css';

const STATUS_TEXT: Record<MvFactsetReport['status'], string> = {
  PARSED: '已解析',
  PARSE_FAILED: '解析失败',
  NOT_FOUND: '未找到',
  MANUAL: '手动录入',
};
type Filter = 'ALL' | 'PROBLEM' | MvFactsetReport['status'];
const FILTERS: { id: Filter; label: string }[] = [
  { id: 'ALL', label: '全部' },
  { id: 'PROBLEM', label: '有问题' },
  { id: 'PARSED', label: '已解析' },
  { id: 'PARSE_FAILED', label: '解析失败' },
  { id: 'NOT_FOUND', label: '未找到' },
  { id: 'MANUAL', label: '手动录入' },
];
/** A filter other than "all" looks further back, so older problem weeks can be found. */
const LIMIT_ALL = 30;
const LIMIT_FILTERED = 200;

/** A parsed week lists the fields it lacked by name; other weeks show the server's message. */
function rowInfo(r: MvFactsetReport, names: Map<string, string>): string {
  if (r.status === 'PARSED' && r.missingFields) {
    return (
      '缺少：' +
      r.missingFields
        .split(',')
        .map(c => names.get(c) ?? c)
        .join('、')
    );
  }
  return r.message ?? '';
}

const matches = (r: MvFactsetReport, filter: Filter) =>
  filter === 'ALL' ||
  (filter === 'PROBLEM' ? (r.status !== 'PARSED' && r.status !== 'MANUAL') || needsManualPe(r) : r.status === filter);

/** The manual fallback of one week (V-U6): the forward PE is written to FS_FWD_PE on the report date. */
function ManualPeForm({ report, onDone }: { report: MvFactsetReport; onDone: () => void }) {
  const toast = useToast();
  const queryClient = useQueryClient();
  const [pe, setPe] = useState('');
  const [reportDate, setReportDate] = useState(report.reportDate ?? report.weekFriday);
  const [saving, setSaving] = useState(false);

  async function save() {
    const v = Number(pe);
    if (pe.trim() === '' || !Number.isFinite(v)) {
      toast.error('请填写远期 PE');
      return;
    }
    setSaving(true);
    try {
      await saveMvFactsetManual(report.weekFriday, v, report.reportDate ? undefined : reportDate);
      await queryClient.invalidateQueries({ queryKey: MV_KEY });
      toast.success(`已录入 ${report.weekFriday} 这一周的远期 PE`);
      onDone();
    } catch (err) {
      toast.error(getErrorMessage(err, '保存失败'));
    } finally {
      setSaving(false);
    }
  }

  return (
    <span className={styles.inlineForm}>
      {!report.reportDate && (
        <input
          className={styles.input}
          type="date"
          value={reportDate}
          aria-label="报告日期"
          min={addDays(report.weekFriday, -6)}
          max={report.weekFriday}
          onChange={e => setReportDate(e.target.value)}
          title="报告发布日期（通常是周五，节假日可能提前到周四）"
        />
      )}
      <input
        className={styles.inputNarrow}
        type="number"
        step="0.1"
        placeholder="远期 PE"
        value={pe}
        autoFocus
        aria-label="远期 PE"
        onChange={e => setPe(e.target.value)}
        onKeyDown={e => {
          if (e.key === 'Enter') void save();
          if (e.key === 'Escape') onDone();
        }}
      />
      <button type="button" className="confirm-btn" disabled={saving} onClick={() => void save()}>
        保存
      </button>
      <button type="button" className="cancel-btn" disabled={saving} onClick={onDone}>
        取消
      </button>
    </span>
  );
}

/** Ticks every few seconds while FactSet is syncing, so the remaining time stays current between status polls. */
function useNow(active: boolean): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!active) return;
    const id = window.setInterval(() => setNow(Date.now()), 5000);
    return () => window.clearInterval(id);
  }, [active]);
  return now;
}

/** {@code onRunStarted} hands the retry's run id to the module's sync watcher, so its outcome is toasted like any other sync (C3). */
export function FactsetSection({ onRunStarted }: { onRunStarted: (runId: string) => void }) {
  const toast = useToast();
  const queryClient = useQueryClient();
  const [filter, setFilter] = useState<Filter>('ALL');
  const { data } = useMvFactsetReports(filter === 'ALL' ? LIMIT_ALL : LIMIT_FILTERED);
  const status = useMvSyncStatus().data;
  const running = status?.running ?? false;
  const [retrying, setRetrying] = useState<string | null>(null);
  const [manualWeek, setManualWeek] = useState<string | null>(null);
  const now = useNow(status?.current?.source === 'FACTSET');
  const eta = factsetEta(status?.current, now);

  async function retry(weekFriday: string) {
    setRetrying(weekFriday);
    try {
      const res = await retryMvFactsetReport(weekFriday);
      onRunStarted(res.data.runId);
      toast.info(`已开始重试 ${weekFriday} 这一周的 FactSet 报告`);
    } catch (err) {
      toast.error(getErrorMessage(err, '无法开始重试'));
    } finally {
      setRetrying(null);
      void queryClient.invalidateQueries({ queryKey: MV_SYNC_STATUS_KEY });
      void queryClient.invalidateQueries({ queryKey: [...MV_KEY, 'factset-reports'] });
    }
  }

  const alerts = (data?.fieldStats ?? []).filter(s => s.alert);
  const fieldNames = new Map((data?.fieldStats ?? []).map(s => [s.code, s.name]));
  const reports = (data?.reports ?? []).filter(r => matches(r, filter));

  return (
    <section className={styles.section}>
      <h3 className={styles.sectionTitle}>FactSet 周报簿记</h3>
      <p className={styles.panelNote}>
        FactSet Earnings Insight 每周五发布，历史会随同步分批补齐（每次最多处理一批）。
        {data && `已处理 ${data.processedWeeks} / 共 ${data.totalWeeks} 周。`}
        解析失败或缺少远期 PE 的周可以「手动录入」：写入远期 PE 序列，该周之后不再自动下载（「重试」仍可重新读取
        PDF，成功后覆盖手动值）。
      </p>
      {eta && (
        <div
          className={styles.progress}
          role="progressbar"
          aria-valuenow={eta.pct}
          aria-valuemin={0}
          aria-valuemax={100}
          aria-label="FactSet 回补进度"
        >
          <div className={styles.progressTrack}>
            <div className={styles.progressFill} style={{ width: `${eta.pct}%` }} />
          </div>
          <span className={styles.muted}>
            FactSet 回补 {status?.current?.step ?? 0} / {status?.current?.steps ?? 0} 周（{eta.pct}%）
            {eta.remaining && `，预计剩余 ${eta.remaining}`}（单轮最多 12 分钟，其余下次继续）
          </span>
        </div>
      )}
      {data?.fieldStats && data.fieldStats.length > 0 && (
        <>
          <p className={styles.panelNote}>
            字段命中率（最近 {data.fieldStats[0].weeks} 份已解析报告）：报告措辞一变，对应字段会连续缺失。
            {alerts.length > 0 ? (
              <span className={styles.runFailed}>
                {' '}
                ⚠ {alerts.map(a => `${a.name}已连续 ${a.missStreak} 周未解析到`).join('；')}，可能需要更新解析规则。
              </span>
            ) : (
              ' 目前没有异常。'
            )}
          </p>
          <div className={styles.tableScroll}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th>字段</th>
                  <th className={styles.num}>命中</th>
                  <th>最近命中</th>
                  <th className={styles.num}>连续缺失</th>
                  <th>说明</th>
                </tr>
              </thead>
              <tbody>
                {data.fieldStats.map(s => (
                  <tr key={s.code}>
                    <td title={s.code}>{s.name}</td>
                    <td className={styles.num}>
                      {s.hits} / {s.weeks}
                    </td>
                    <td>{s.lastHit ?? '—'}</td>
                    <td
                      className={styles.num}
                      data-log-status={s.alert ? 'FAILED' : s.missStreak > 0 ? 'SKIPPED' : undefined}
                    >
                      {s.missStreak > 0 ? `${s.missStreak} 周` : '—'}
                    </td>
                    <td className={styles.muted}>
                      {s.alert ? '⚠ 连续缺失过久' : s.seasonal ? '季节性字段，非财报季缺失属正常' : ''}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
      <div className={styles.btnRow} role="group" aria-label="按状态筛选">
        <span className={styles.muted}>筛选：</span>
        {FILTERS.map(f => (
          <button
            key={f.id}
            type="button"
            className={filter === f.id ? 'confirm-btn' : 'cancel-btn'}
            onClick={() => setFilter(f.id)}
          >
            {f.label}
          </button>
        ))}
        {filter !== 'ALL' && <span className={styles.muted}>（在最近 {LIMIT_FILTERED} 周中查找）</span>}
      </div>
      <div className={styles.tableScroll}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th>周五</th>
              <th>文件</th>
              <th>状态</th>
              <th>季度</th>
              <th>信息</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {reports.map(r => (
              <tr key={r.weekFriday}>
                <td>{r.weekFriday}</td>
                <td className={styles.rowNote}>{r.fileName ?? '—'}</td>
                <td
                  data-log-status={
                    r.status === 'PARSED' || r.status === 'MANUAL'
                      ? 'SUCCESS'
                      : r.status === 'PARSE_FAILED'
                        ? 'FAILED'
                        : 'SKIPPED'
                  }
                >
                  {STATUS_TEXT[r.status] ?? r.status}
                </td>
                <td>{r.fiscalQuarter ?? '—'}</td>
                <td className={styles.logMessage} title={r.message ?? undefined}>
                  {rowInfo(r, fieldNames)}
                </td>
                <td className={styles.rowActions}>
                  {manualWeek === r.weekFriday ? (
                    <ManualPeForm report={r} onDone={() => setManualWeek(null)} />
                  ) : (
                    <>
                      {needsManualPe(r) && (
                        <button type="button" className="cancel-btn" onClick={() => setManualWeek(r.weekFriday)}>
                          手动录入
                        </button>
                      )}
                      {r.status !== 'PARSED' && (
                        <button
                          type="button"
                          className="cancel-btn"
                          disabled={running || retrying != null}
                          onClick={() => void retry(r.weekFriday)}
                        >
                          {retrying === r.weekFriday ? '重试中…' : '重试'}
                        </button>
                      )}
                    </>
                  )}
                </td>
              </tr>
            ))}
            {data && reports.length === 0 && (
              <tr>
                <td colSpan={6} className={styles.muted}>
                  {data.reports.length === 0 ? '暂无簿记（FactSet 尚未同步）' : '没有符合条件的周'}
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </section>
  );
}
