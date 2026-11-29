import { useState } from 'react';
import { useQueryClient, type QueryClient } from '@tanstack/react-query';
import {
  createMvManualSeries,
  deleteMvManualSeries,
  deleteMvObservation,
  getErrorMessage,
  getMvObservations,
  pinMvManualSeries,
  saveMvObservations,
} from '../../../api';
import { useToast } from '../../../shared/ui/feedback/useFeedback';
import { ManualSeriesCard, type ManualSeriesApi } from '../../../shared/ui/macro/ManualSeriesCard';
import { MV_KEY, useMvManualSeries } from '../mvQueries';
import { formatMvValue } from '../mvFormat';
import { MANUAL_PRESETS, MV_MANUAL_CODE_PATTERN } from '../mvUtils';
import styles from '../../../shared/ui/macro/Settings.module.css';

/** Manual series appear in the custom trend panels and the freshness table, and pinned ones on the overview (V-U5). */
const MANUAL_AFFECTED = ['freshness', 'dashboard'] as const;
const BULK_PLACEHOLDER = '批量录入：每行 日期,数值（也可直接粘贴 Excel 两列）\n2026-09-30,14.9\n2026/6/30\t13.8';

/** Creating or deleting a series changes the catalog and the series list; nothing else reads manual series. */
function invalidateManualList(queryClient: QueryClient) {
  return Promise.all(
    ['catalog', 'manual-series', 'freshness', 'dashboard'].map(segment =>
      queryClient.invalidateQueries({ queryKey: [...MV_KEY, segment] }),
    ),
  );
}

function useManualApi(): ManualSeriesApi {
  const queryClient = useQueryClient();
  return {
    root: MV_KEY[0],
    affected: MANUAL_AFFECTED,
    fetchLatest: (code, limit) => getMvObservations(code, limit).then(r => r.data),
    save: saveMvObservations,
    deleteObservation: deleteMvObservation,
    deleteSeries: deleteMvManualSeries,
    onSeriesDeleted: () => invalidateManualList(queryClient),
    setPinned: (code, pinned) => pinMvManualSeries(code, pinned).then(() => invalidateManualList(queryClient)),
  };
}

export function ManualSection() {
  const toast = useToast();
  const queryClient = useQueryClient();
  const api = useManualApi();
  const { data } = useMvManualSeries();
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [unit, setUnit] = useState('%');
  const [description, setDescription] = useState('');
  const [busy, setBusy] = useState(false);

  const normalized = code.trim().toUpperCase();
  const codeValid = MV_MANUAL_CODE_PATTERN.test(normalized);
  const existing = new Set((data ?? []).map(s => s.code));
  const missingPresets = MANUAL_PRESETS.filter(p => !existing.has(p.code));

  async function create(payload: { code: string; name: string; unit: string; description?: string }) {
    setBusy(true);
    try {
      await createMvManualSeries(payload);
      await invalidateManualList(queryClient);
      toast.success('已创建');
      return true;
    } catch (err) {
      toast.error(getErrorMessage(err, '创建失败，请重试。'));
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function submit() {
    if (
      await create({
        code: normalized,
        name: name.trim(),
        unit: unit.trim(),
        description: description.trim() || undefined,
      })
    ) {
      setCode('');
      setName('');
      setDescription('');
    }
  }

  return (
    <section className={styles.section}>
      <h3 className={styles.sectionTitle}>手动序列</h3>
      <p className={styles.panelNote}>
        没有免费来源的数据（如纳指 100 的 ROE /
        净利率、回购收益率）在这里手工录入，会出现在趋势图的自定义面板里；勾选「钉到总览」后在总览显示卡片，也可以在「估值提醒」里为它设阈值。代码必须以
        M_ 开头。
      </p>
      {missingPresets.length > 0 && (
        <div className={styles.btnRow}>
          <span className={styles.muted}>一键添加：</span>
          {missingPresets.map(p => (
            <button
              key={p.code}
              type="button"
              className="cancel-btn"
              disabled={busy}
              title={p.description}
              onClick={() => create({ code: p.code, name: p.name, unit: p.unit, description: p.description })}
            >
              + {p.name}
            </button>
          ))}
        </div>
      )}
      <div className={styles.inlineForm}>
        <input
          className={styles.input}
          placeholder="代码，如 M_SPX_FCF_YIELD"
          value={code}
          onChange={e => setCode(e.target.value)}
        />
        <input className={styles.input} placeholder="名称" value={name} onChange={e => setName(e.target.value)} />
        <input className={styles.inputNarrow} placeholder="单位" value={unit} onChange={e => setUnit(e.target.value)} />
        <input
          className={styles.input}
          placeholder="说明（可选）"
          value={description}
          onChange={e => setDescription(e.target.value)}
        />
        <button
          type="button"
          className="confirm-btn"
          onClick={submit}
          disabled={busy || !codeValid || !name.trim() || !unit.trim()}
        >
          新建序列
        </button>
      </div>
      {code.trim() !== '' && !codeValid && (
        <div className={styles.fieldError}>代码需以 M_ 开头，只含大写字母、数字、下划线</div>
      )}
      {data?.map(series => (
        <ManualSeriesCard
          key={series.code}
          series={series}
          api={api}
          formatValue={formatMvValue}
          bulkPlaceholder={BULK_PLACEHOLDER}
        />
      ))}
    </section>
  );
}
