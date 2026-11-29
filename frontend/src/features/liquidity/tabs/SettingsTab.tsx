import { useState } from 'react';
import { useQueryClient, type QueryClient } from '@tanstack/react-query';
import {
  createLiquidityManualSeries,
  deleteLiquidityManualSeries,
  deleteLiquidityObservation,
  getErrorMessage,
  getLiquidityObservations,
  resetLiquidityThreshold,
  saveLiquidityObservations,
  saveLiquidityThreshold,
  SYNC_SOURCES,
  type LiquidityThresholdView,
  type SyncMode,
  type SyncSource,
  type ThresholdDirection,
} from '../../../api';
import { useToast } from '../../../shared/ui/feedback/useFeedback';
import { FreshnessTable } from '../../../shared/ui/macro/FreshnessTable';
import { ManualSeriesCard, type ManualSeriesApi } from '../../../shared/ui/macro/ManualSeriesCard';
import { SyncPanel } from '../../../shared/ui/macro/SyncPanel';
import {
  LIQUIDITY_KEY,
  useLiquidityFreshness,
  useLiquidityManualSeries,
  useLiquiditySyncStatus,
  useLiquidityThresholds,
  useQeEngineParams,
} from '../liquidityQueries';
import { formatValue, liqSourceName, MANUAL_CODE_PATTERN } from '../liquidityUtils';
import styles from '../../../shared/ui/macro/Settings.module.css';
import macro from '../../../shared/ui/macro/Macro.module.css';

interface Props {
  fredConfigured: boolean;
  onStartSync: (mode: SyncMode, source?: SyncSource) => void;
}

const SOURCE_LABEL: Partial<Record<SyncSource, string>> = { FEDTEXT: 'FEDTEXT（联储文本）' };

// ---------- sync ----------

function SyncSection({ onStartSync }: { onStartSync: Props['onStartSync'] }) {
  const { data } = useLiquiditySyncStatus();
  return (
    <SyncPanel
      status={data}
      sources={SYNC_SOURCES.map(s => ({ value: s, label: SOURCE_LABEL[s] ?? s }))}
      sourceName={liqSourceName}
      idleText="空闲（每天 09:30 / 22:30 自动增量同步）"
      onStartSync={onStartSync}
      fullRebuildMessage={source =>
        `全量重建会重新拉取${source ? ` ${source} ` : ''}2007 年至今的全部历史数据，可能需要数分钟（单个数据源最长 15 分钟后会自动中止）；写入后会删除该源本次没有返回的旧观测值（如已改名的序列）。继续吗？`
      }
    />
  );
}

// ---------- thresholds ----------

function ThresholdRow({ view }: { view: LiquidityThresholdView }) {
  const toast = useToast();
  const queryClient = useQueryClient();
  const [direction, setDirection] = useState<ThresholdDirection>(view.rule.direction);
  const [yellow, setYellow] = useState(String(view.rule.yellow));
  const [red, setRed] = useState(String(view.rule.red));
  const [enabled, setEnabled] = useState(view.rule.enabled);
  const [busy, setBusy] = useState(false);

  const changed =
    direction !== view.rule.direction ||
    Number(yellow) !== view.rule.yellow ||
    Number(red) !== view.rule.red ||
    enabled !== view.rule.enabled;
  const valid =
    yellow.trim() !== '' && red.trim() !== '' && Number.isFinite(Number(yellow)) && Number.isFinite(Number(red));

  const refresh = () => queryClient.invalidateQueries({ queryKey: LIQUIDITY_KEY });

  async function run(action: () => Promise<unknown>, success: string) {
    setBusy(true);
    try {
      await action();
      await refresh();
      toast.success(success);
    } catch (err) {
      toast.error(getErrorMessage(err, '保存失败，请重试。'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <tr>
      <td>
        {view.name}
        <div className={styles.rowNote}>
          {view.code} · {view.unit}
        </div>
      </td>
      <td>
        <select
          className={styles.input}
          value={direction}
          onChange={e => setDirection(e.target.value as ThresholdDirection)}
        >
          <option value="HIGHER_IS_WORSE">越高越差</option>
          <option value="LOWER_IS_WORSE">越低越差</option>
        </select>
      </td>
      <td>
        <input
          className={styles.inputNarrow}
          type="number"
          step="any"
          value={yellow}
          onChange={e => setYellow(e.target.value)}
        />
      </td>
      <td>
        <input
          className={styles.inputNarrow}
          type="number"
          step="any"
          value={red}
          onChange={e => setRed(e.target.value)}
        />
      </td>
      <td>
        <input type="checkbox" checked={enabled} onChange={e => setEnabled(e.target.checked)} aria-label="启用" />
      </td>
      <td className={styles.rowActions}>
        <button
          type="button"
          className="confirm-btn"
          disabled={busy || !changed || !valid}
          onClick={() =>
            run(
              () => saveLiquidityThreshold(view.code, { direction, yellow: Number(yellow), red: Number(red), enabled }),
              '阈值已保存',
            )
          }
        >
          保存
        </button>
        {view.customized && (
          <button
            type="button"
            className="cancel-btn"
            disabled={busy}
            onClick={() => run(() => resetLiquidityThreshold(view.code), '已恢复默认')}
          >
            恢复默认
          </button>
        )}
      </td>
    </tr>
  );
}

function ThresholdSection() {
  const { data } = useLiquidityThresholds();
  return (
    <section className={styles.section}>
      <h3 className={styles.sectionTitle}>状态灯阈值</h3>
      <p className={styles.panelNote}>
        阈值含边界：越高越差时，值 ≥ 红色阈值为红、≥
        黄色阈值为黄；越低越差则相反。综合状态取五个核心指标（SOFR−IORB、TGCR−IORB、SOFR 99 分位−IORB、准备金比例、SRF
        用量）中最差的一个。
      </p>
      <div className={styles.tableScroll}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th>指标</th>
              <th>方向</th>
              <th>黄色</th>
              <th>红色</th>
              <th>启用</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {data?.map(view => (
              // The key includes the stored rule so the row re-initialises after a save or reset.
              <ThresholdRow key={`${view.code}:${JSON.stringify(view.rule)}`} view={view} />
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

/** The radar's fixed parameters (L-D8): read-only, changing one needs a code change. */
function EngineParamsSection() {
  const query = useQeEngineParams();
  const data = query.data;
  return (
    <section className={styles.section}>
      <h3 className={styles.sectionTitle}>放水雷达固定参数（只读）</h3>
      <p className={styles.panelNote}>
        下列参数写在代码里，不随上面的阈值表变化；修改需要改代码。L2 / L3 / L4 的金额门槛见上表的
        SOMA_13W、SOMA_LONG_13W、QE_OPS_28D 等行。
      </p>
      {query.isError && <div className={styles.fieldError}>{getErrorMessage(query.error, '参数加载失败')}</div>}
      {data && (
        <>
          <div className={styles.tableScroll}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th>参数</th>
                  <th className={styles.num}>值</th>
                  <th>说明</th>
                </tr>
              </thead>
              <tbody>
                {data.params.map(p => (
                  <tr key={p.key}>
                    <td>
                      {p.label}
                      <div className={styles.rowNote}>{p.key}</div>
                    </td>
                    <td className={styles.num}>
                      {p.value} {p.unit}
                    </td>
                    <td>{p.description}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className={styles.rowNote}>
            升级可能性按组计数：
            {Object.entries(data.likelihoodGroups)
              .map(([group, codes]) => `${group}（${codes.join('、')}）`)
              .join('；')}
            。
          </div>
          <ul className={styles.rowNote}>
            {data.likelihoodRule.map(r => (
              <li key={r}>{r}</li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

// ---------- manual series ----------

/** Manual series show up as overview cards, in the weekly report and in custom trend panels. */
const MANUAL_AFFECTED = ['dashboard', 'freshness', 'weekly'] as const;

function useManualApi(): ManualSeriesApi {
  const queryClient = useQueryClient();
  return {
    root: LIQUIDITY_KEY[0],
    affected: MANUAL_AFFECTED,
    fetchLatest: (code, limit) => getLiquidityObservations(code, limit).then(r => r.data),
    save: saveLiquidityObservations,
    deleteObservation: deleteLiquidityObservation,
    deleteSeries: deleteLiquidityManualSeries,
    onSeriesDeleted: () => invalidateManualList(queryClient),
  };
}

/** Creating or deleting a series changes the catalog, the series list and the overview cards. */
function invalidateManualList(queryClient: QueryClient) {
  return Promise.all(
    ['catalog', 'manual-series', 'dashboard', 'freshness'].map(segment =>
      queryClient.invalidateQueries({ queryKey: [...LIQUIDITY_KEY, segment] }),
    ),
  );
}

const ORCL_CDS = {
  code: 'CDS_ORCL_5Y',
  name: '甲骨文 5 年期 CDS',
  unit: 'bp',
  description: '手动录入（无免费数据源）',
};
const BULK_PLACEHOLDER = '批量录入：每行 YYYY-MM-DD,数值\n2026-11-18,305\n2026-11-19,257';

function ManualSection() {
  const toast = useToast();
  const queryClient = useQueryClient();
  const api = useManualApi();
  const { data } = useLiquidityManualSeries();
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [unit, setUnit] = useState('bp');
  const [description, setDescription] = useState('');
  const [busy, setBusy] = useState(false);

  const normalized = code.trim().toUpperCase();
  const codeValid = MANUAL_CODE_PATTERN.test(normalized);
  const hasOrcl = data?.some(s => s.code === ORCL_CDS.code) ?? false;

  async function create(payload: { code: string; name: string; unit: string; description?: string }) {
    setBusy(true);
    try {
      await createLiquidityManualSeries(payload);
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
      <h3 className={styles.sectionTitle}>手动序列（如 CDS）</h3>
      <p className={styles.panelNote}>
        没有免费接口的数据在这里手工录入，会与内置序列一起出现在趋势图和周报里。代码必须以 M_ 或 CDS_ 开头。
      </p>
      <div className={styles.inlineForm}>
        <input
          className={styles.input}
          placeholder="代码，如 CDS_ORCL_5Y"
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
        {!hasOrcl && (
          <button type="button" className="cancel-btn" onClick={() => create(ORCL_CDS)} disabled={busy}>
            添加甲骨文 5Y CDS
          </button>
        )}
      </div>
      {code.trim() !== '' && !codeValid && (
        <div className={styles.fieldError}>代码需以 M_ 或 CDS_ 开头，只含大写字母、数字、下划线</div>
      )}
      {data?.map(series => (
        <ManualSeriesCard
          key={series.code}
          series={series}
          api={api}
          formatValue={formatValue}
          bulkPlaceholder={BULK_PLACEHOLDER}
        />
      ))}
    </section>
  );
}

export function SettingsTab({ fredConfigured, onStartSync }: Props) {
  return (
    <div className={styles.settings}>
      {!fredConfigured && (
        <div className={macro.notice} data-tone="warn">
          未配置 FRED API Key：FRED 数据源（IORB、准备金、银行总资产、高收益债利差）会被跳过。请到首页 ⚙ 设置中填写。
        </div>
      )}
      <SyncSection onStartSync={onStartSync} />
      <FreshnessSection />
      <ThresholdSection />
      <EngineParamsSection />
      <ManualSection />
    </div>
  );
}

function FreshnessSection() {
  const freshness = useLiquidityFreshness();
  return (
    <section className={styles.section}>
      <h3 className={styles.sectionTitle}>序列新鲜度</h3>
      <p className={styles.rowNote}>
        每条已存储序列的最新日期与正常发布滞后；超过上限的标为"滞后"，通常意味着数据源断更或同步失败。
      </p>
      <FreshnessTable
        rows={freshness.data}
        loading={freshness.isLoading}
        sourceName={liqSourceName}
        error={freshness.isError ? getErrorMessage(freshness.error, '新鲜度加载失败') : null}
        onRetry={() => void freshness.refetch()}
      />
    </section>
  );
}
