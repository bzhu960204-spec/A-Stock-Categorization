import { getErrorMessage, MV_SYNC_SOURCES, type MvSyncSource, type SyncMode } from '../../../api';
import { FreshnessTable } from '../../../shared/ui/macro/FreshnessTable';
import { SyncPanel } from '../../../shared/ui/macro/SyncPanel';
import { useMvFreshness, useMvSyncStatus } from '../mvQueries';
import { sourceName } from '../mvUtils';
import { AlertSection } from './AlertSection';
import { FactsetSection } from './FactsetSection';
import { ManualSection } from './ManualSection';
import styles from '../../../shared/ui/macro/Settings.module.css';
import macro from '../../../shared/ui/macro/Macro.module.css';

interface Props {
  fredConfigured: boolean;
  onStartSync: (mode: SyncMode, source?: MvSyncSource) => void;
  onRunStarted: (runId: string) => void;
}

function SyncSection({ onStartSync }: { onStartSync: Props['onStartSync'] }) {
  const { data } = useMvSyncStatus();
  return (
    <SyncPanel
      status={data}
      sources={MV_SYNC_SOURCES.map(s => ({ value: s, label: `${s}（${sourceName(s)}）` }))}
      sourceName={sourceName}
      idleText="空闲（每天自动增量同步一次，打开本页时超过 6 小时未更新也会自动刷新）"
      onStartSync={onStartSync}
      fullRebuildMessage={source =>
        `全量重建会重新拉取${source ? ` ${source} ` : ''}全部历史数据（价格自 1990 年起，multpl 自 1871 年起；FactSet 历史会分批补齐），可能需要数分钟。继续吗？`
      }
    />
  );
}

export function SettingsTab({ fredConfigured, onStartSync, onRunStarted }: Props) {
  return (
    <div className={styles.settings}>
      {!fredConfigured && (
        <div className={macro.notice} data-tone="warn">
          未配置 FRED API Key：FRED 数据源会被跳过，巴菲特指标、实际 ERP、托宾 Q、利润 / GDP 将不可用。请到首页 ⚙
          设置中填写。
        </div>
      )}
      <AlertSection />
      <SyncSection onStartSync={onStartSync} />
      <FreshnessSection />
      <FactsetSection onRunStarted={onRunStarted} />
      <ManualSection />
    </div>
  );
}

function FreshnessSection() {
  const freshness = useMvFreshness();
  return (
    <section className={styles.section}>
      <h3 className={styles.sectionTitle}>序列新鲜度</h3>
      <p className={styles.rowNote}>
        每条已存储序列的最新日期与正常发布滞后（典型滞后 × 1.5）；超过上限的标为"滞后"，通常意味着数据源断更或同步失败。
      </p>
      <FreshnessTable
        rows={freshness.data}
        loading={freshness.isLoading}
        sourceName={sourceName}
        error={freshness.isError ? getErrorMessage(freshness.error, '新鲜度加载失败') : null}
        onRetry={() => void freshness.refetch()}
      />
    </section>
  );
}
