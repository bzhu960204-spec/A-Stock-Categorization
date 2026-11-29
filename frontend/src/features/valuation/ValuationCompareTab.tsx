import { useMemo } from 'react';
import type { ValuationCompany, ValuationSnapshot } from '../../api';
import { METRICS, bestMetricValue, fmtNum, latestByTicker, metricValue } from './valuationUtils';
import { GrossMarginValue, RoicValue, type TipHandlers } from './MetricValues';
import styles from './Valuation.module.css';

interface Props extends TipHandlers {
  snapshots: ValuationSnapshot[];
  companies: ValuationCompany[];
  selected: string[];
  onSelectedChange: (next: string[]) => void;
  search: string;
  onSearchChange: (value: string) => void;
}

export function ValuationCompareTab({
  snapshots,
  companies,
  selected,
  onSelectedChange,
  search,
  onSearchChange: setSearch,
  ...tip
}: Props) {
  const cq = search.trim().toLowerCase();
  const filteredCompanies = cq
    ? companies.filter(c => c.ticker.toLowerCase().includes(cq) || c.companyName.toLowerCase().includes(cq))
    : companies;

  const latest = useMemo(() => latestByTicker(snapshots), [snapshots]);
  const compared = selected.map(t => latest[t]).filter((s): s is ValuationSnapshot => s != null);

  const toggle = (ticker: string) =>
    onSelectedChange(selected.includes(ticker) ? selected.filter(t => t !== ticker) : [...selected, ticker]);

  return (
    <>
      <div className={styles.compareSelector}>
        <div className={styles.compareTop}>
          <span className={styles.compareLabel}>选择公司（最新快照对比）：</span>
          {selected.length > 0 && (
            <button className={styles.clearBtn} onClick={() => onSelectedChange([])}>
              清除选择
            </button>
          )}
        </div>
        <div className={styles.compareSearchWrap}>
          <span className={styles.searchIcon}>⌕</span>
          <input
            className={`${styles.searchInput} ${styles.compareSearchInput}`}
            placeholder="输入代码或公司名筛选…"
            value={search}
            onChange={e => setSearch(e.target.value)}
          />
          {search && (
            <button className={styles.searchClear} onClick={() => setSearch('')}>
              ✕
            </button>
          )}
        </div>
        <div className={styles.compareChips}>
          {companies.length === 0 && <span className={styles.compareEmptyHint}>请先在「快照记录」中添加数据</span>}
          {filteredCompanies.length === 0 && companies.length > 0 && (
            <span className={styles.compareEmptyHint}>没有匹配的公司</span>
          )}
          {filteredCompanies.map(c => (
            <button
              key={c.ticker}
              className={`${styles.filterChip}${selected.includes(c.ticker) ? ' active' : ''}`}
              onClick={() => toggle(c.ticker)}
            >
              {c.ticker} · {c.companyName}
            </button>
          ))}
        </div>
      </div>

      {compared.length === 0 ? (
        <div className={styles.empty} style={{ marginTop: 40 }}>
          {companies.length === 0 ? '暂无数据，请先添加估值快照' : '请在上方勾选公司进行对比（支持多选）'}
        </div>
      ) : (
        <div className={styles.tableWrap}>
          <table className={styles.cmpTable}>
            <thead>
              <tr>
                <th className={styles.cmpMetricHeader}>指标</th>
                {compared.map(s => (
                  <th key={s.ticker} className={styles.cmpCompanyHeader}>
                    <div className={styles.cmpTicker}>{s.ticker}</div>
                    <div className={styles.cmpName}>{s.companyName}</div>
                    <div className={styles.cmpDate}>@ {s.snapshotDate}</div>
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {METRICS.map(m => {
                const best = bestMetricValue(compared, m);
                return (
                  <tr key={m.key}>
                    <td className={styles.cmpMetricLabel}>{m.label}</td>
                    {compared.map(s => {
                      const val = metricValue(s, m);
                      const isBest = val != null && val === best;
                      return (
                        <td key={s.ticker} className={`${styles.cmpCell}${isBest ? ` ${styles.best}` : ''}`}>
                          {m.key === 'grossMargin' ? (
                            <GrossMarginValue s={s} {...tip} />
                          ) : m.key === 'ttmRoicY4' ? (
                            <RoicValue s={s} {...tip} />
                          ) : (
                            fmtNum(val, m.isPercent)
                          )}
                        </td>
                      );
                    })}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}
