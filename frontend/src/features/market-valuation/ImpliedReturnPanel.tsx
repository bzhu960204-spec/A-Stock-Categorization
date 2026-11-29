import { getErrorMessage } from '../../api';
import { InfoPopover } from '../../shared/ui/macro/InfoPopover';
import { InlineError } from '../../shared/ui/macro/States';
import { formatSignedPercent } from './mvFormat';
import { useMvImpliedReturn } from './mvQueries';
import styles from './MarketValuation.module.css';

/** CAPE-implied 10-year return: the earnings-yield rule of thumb and the historical regression (design §12). */
export function ImpliedReturnPanel() {
  const { data, isError, error, refetch } = useMvImpliedReturn();
  if (isError)
    return <InlineError message={getErrorMessage(error, '隐含回报加载失败')} onRetry={() => void refetch()} />;
  if (!data || data.cape == null) return null;
  const range =
    data.regressionLow != null && data.regressionHigh != null
      ? `${formatSignedPercent(data.regressionLow)} ~ ${formatSignedPercent(data.regressionHigh)}`
      : null;
  return (
    <section className={styles.panel} aria-label="隐含 10 年回报">
      <h3 className={styles.panelTitle}>
        CAPE 隐含的未来 10 年回报（年化）
        <InfoPopover
          content={{
            title: 'CAPE 隐含 10 年回报',
            what: data.notes[0] ?? '',
            why: data.notes[1] ?? null,
            direction: data.notes[2] ?? null,
            details: [
              `CAPE ${data.cape.toFixed(2)}（${data.date ?? '—'}）`,
              data.regressionMonths != null
                ? `回归样本：${data.regressionFrom?.slice(0, 7)} ~ ${data.regressionTo?.slice(0, 7)} 每月，n = ${data.regressionMonths}`
                : '',
              '实际全收益：multpl 通胀调整后的价格（PE × EPS）+ 股息再投资',
            ].filter(Boolean),
          }}
        />
      </h3>
      <div className={styles.implied}>
        <div>
          <div className={styles.impliedValue}>
            {formatSignedPercent(data.earningsYield)} <span className={styles.impliedLabel}>实际</span>
          </div>
          <div className={styles.impliedLabel}>
            盈利收益率 1 / CAPE
            {data.earningsYieldNominal != null &&
              `；+ 通胀预期 ${data.breakevenInflation?.toFixed(2)}% ≈ 名义 ${formatSignedPercent(data.earningsYieldNominal)}`}
          </div>
        </div>
        {data.regression != null && (
          <div>
            <div className={styles.impliedValue}>
              {formatSignedPercent(data.regression)} <span className={styles.impliedLabel}>实际</span>
            </div>
            <div className={styles.impliedLabel}>
              历史回归{range && `（±1σ：${range}）`}
              {data.regressionR2 != null && `，R² ${data.regressionR2.toFixed(2)}`}
            </div>
          </div>
        )}
        {data.historicalMean != null && (
          <div>
            <div className={styles.impliedValue}>
              {formatSignedPercent(data.historicalMean)} <span className={styles.impliedLabel}>实际</span>
            </div>
            <div className={styles.impliedLabel}>对照：样本期 10 年实际回报均值</div>
          </div>
        )}
      </div>
    </section>
  );
}
