import type { ValuationSnapshot } from '../../api';
import { avgGrossMargin, avgNetIncome, fmtNum } from './valuationUtils';
import styles from './Valuation.module.css';

interface Props {
  snapshot: ValuationSnapshot;
  onClose: () => void;
  onEdit: () => void;
  onDelete: () => void;
}

type PeriodValue = { label: string; val: number | null | undefined };

function PeriodSection({ title, values, average }: { title: string; values: PeriodValue[]; average?: number | null }) {
  if (!values.some(v => v.val != null)) return null;
  return (
    <div className={styles.detailSection}>
      <div className={styles.detailSectionTitle}>{title}</div>
      <div className={styles.detailQuarters}>
        {values.map(q => (
          <div key={q.label} className={styles.detailQuarter}>
            <div className={styles.detailQuarterLabel}>{q.label}</div>
            <div className={styles.detailQuarterValue}>{fmtNum(q.val, true)}</div>
          </div>
        ))}
        {average !== undefined && (
          <div className={`${styles.detailQuarter} ${styles.detailQuarterAvg}`}>
            <div className={styles.detailQuarterLabel}>季均</div>
            <div className={styles.detailQuarterValue}>{fmtNum(average, true)}</div>
          </div>
        )}
      </div>
    </div>
  );
}

export function ValuationDetailModal({ snapshot: s, onClose, onEdit, onDelete }: Props) {
  const metrics = [
    { label: 'PE',               value: fmtNum(s.pe) },
    { label: 'PS',               value: fmtNum(s.ps) },
    { label: 'NTM PE',           value: fmtNum(s.ntmPe) },
    { label: 'NTM PS',           value: fmtNum(s.ntmPs) },
    { label: 'FCF Mul',          value: fmtNum(s.fcfMultiple) },
    { label: 'Fwd FCF Mul',      value: fmtNum(s.fwdFcfMultiple) },
    { label: '毛利率',           value: fmtNum(s.grossMargin, true) },
    { label: '净利率',           value: fmtNum(s.netMargin, true) },
    { label: 'Non-GAAP 净利率',  value: fmtNum(s.nonGaapNetMargin, true) },
    { label: 'TTM ROIC',         value: fmtNum(s.ttmRoicY4, true) },
  ];

  return (
    <div className={styles.formOverlay} onClick={onClose}>
      <div className={styles.detailModal} onClick={e => e.stopPropagation()}>
        <div className={styles.detailHeader}>
          <div className={styles.detailId}>
            <span className={styles.detailTicker}>{s.ticker}</span>
            <span className={styles.detailCompany}>{s.companyName}</span>
          </div>
          <span className={styles.detailDate}>{s.snapshotDate}</span>
        </div>

        <div className={styles.detailMetrics}>
          {metrics.map(m => (
            <div key={m.label} className={styles.detailMetric}>
              <div className={styles.detailMetricLabel}>{m.label}</div>
              <div className={styles.detailMetricValue}>{m.value}</div>
            </div>
          ))}
        </div>

        <PeriodSection
          title="过去四季度毛利率"
          values={[
            { label: 'Q1（最早）', val: s.grossMarginQ1 },
            { label: 'Q2',        val: s.grossMarginQ2 },
            { label: 'Q3',        val: s.grossMarginQ3 },
            { label: 'Q4（最新）', val: s.grossMarginQ4 },
          ]}
          average={avgGrossMargin(s)}
        />

        <PeriodSection
          title="过去四季度净利率"
          values={[
            { label: 'Q1（最早）', val: s.netMarginQ1 },
            { label: 'Q2',        val: s.netMarginQ2 },
            { label: 'Q3',        val: s.netMarginQ3 },
            { label: 'Q4（最新）', val: s.netMarginQ4 },
          ]}
          average={avgNetIncome(s)}
        />

        <PeriodSection
          title="近四年 TTM ROIC（Y1=最早，Y4=最新）"
          values={[
            { label: 'Y1（最早）', val: s.ttmRoicY1 },
            { label: 'Y2',        val: s.ttmRoicY2 },
            { label: 'Y3',        val: s.ttmRoicY3 },
            { label: 'Y4（最新）', val: s.ttmRoicY4 },
          ]}
        />

        {s.notes && (
          <div className={styles.detailSection}>
            <div className={styles.detailSectionTitle}>备注</div>
            <div className={styles.detailNotes}>{s.notes}</div>
          </div>
        )}

        <div className={styles.formActions}>
          <button className={`${styles.actionBtn} danger`} onClick={onDelete}>删除</button>
          <div style={{ flex: 1 }} />
          <button className="cancel-btn" onClick={onClose}>关闭</button>
          <button className="confirm-btn" onClick={onEdit}>编辑</button>
        </div>
      </div>
    </div>
  );
}
