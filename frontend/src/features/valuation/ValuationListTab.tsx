import type { ValuationSnapshot } from '../../api';
import { FILTER_KEYS, fmtNum, type FilterRule, type SortKey } from './valuationUtils';
import type { SnapshotListState } from './useSnapshotListState';
import { GrossMarginValue, NetMarginAvgValue, RoicValue, type TipHandlers } from './MetricValues';
import styles from './Valuation.module.css';

interface Props extends TipHandlers {
  snapshots: ValuationSnapshot[];
  list: SnapshotListState;
  onOpen: (s: ValuationSnapshot) => void;
  onEdit: (s: ValuationSnapshot) => void;
  onDelete: (s: ValuationSnapshot) => void;
}

const SORT_COLUMNS: { key: SortKey; label: string }[] = [
  { key: 'pe', label: 'PE' },
  { key: 'ps', label: 'PS' },
  { key: 'ntmPe', label: 'NTM PE' },
  { key: 'ntmPs', label: 'NTM PS' },
  { key: 'fcfMultiple', label: 'FCF Mul' },
  { key: 'fwdFcfMultiple', label: 'Fwd FCF Mul' },
  { key: 'avgGrossMargin', label: '毛利率(季均)' },
  { key: 'nonGaapNetMargin', label: 'NG 净利率' },
  { key: 'avgMargin', label: '净利率(季均)' },
  { key: 'ttmRoicY4', label: 'TTM ROIC' },
];

export function ValuationListTab({ snapshots, list, onOpen, onEdit, onDelete, ...tip }: Props) {
  const { searchQuery, setSearchQuery, rules, logic, sort, visible } = list;

  const sortIcon = (key: SortKey) =>
    sort.key !== key ? (
      <span className={styles.sortIcon}>⇅</span>
    ) : (
      <span className={`${styles.sortIcon} active`}>{sort.dir === 'asc' ? '↑' : '↓'}</span>
    );

  return (
    <>
      <div className={styles.searchBar}>
        <span className={styles.searchIcon}>⌕</span>
        <input
          className={styles.searchInput}
          placeholder="搜索股票代码、公司名称或备注…"
          value={searchQuery}
          onChange={e => setSearchQuery(e.target.value)}
        />
        {searchQuery && (
          <button className={styles.searchClear} onClick={() => setSearchQuery('')}>
            ✕
          </button>
        )}
        <span className={styles.searchCount}>
          {visible.length} / {snapshots.length} 条
        </span>
        <button className={styles.filterAddBtn} onClick={list.addRule}>
          ⧹ 筛选
        </button>
      </div>

      {rules.length > 0 && (
        <div className={styles.filterBar}>
          {rules.map((f, i) => (
            <div key={f.id} className={styles.filterRow}>
              {i === 0 ? (
                <span className={styles.filterWhere}>满足</span>
              ) : (
                <button className={styles.filterLogicBtn} onClick={list.toggleLogic}>
                  {logic}
                </button>
              )}
              <select
                className={styles.filterSelect}
                value={f.key}
                onChange={e => list.updateRule(f.id, { key: e.target.value as FilterRule['key'] })}
              >
                {FILTER_KEYS.map(k => (
                  <option key={k.key} value={k.key}>
                    {k.label}
                  </option>
                ))}
              </select>
              <select
                className={`${styles.filterSelect} ${styles.filterOp}`}
                value={f.op}
                onChange={e => list.updateRule(f.id, { op: e.target.value as FilterRule['op'] })}
              >
                <option value="<">&lt;</option>
                <option value="<=">&le;</option>
                <option value="=">=</option>
                <option value=">=">&ge;</option>
                <option value=">">&gt;</option>
              </select>
              <input
                className={styles.filterInput}
                type="number"
                step="any"
                placeholder="数字"
                value={f.value}
                onChange={e => list.updateRule(f.id, { value: e.target.value })}
              />
              <button className={styles.filterRemove} onClick={() => list.removeRule(f.id)}>
                ✕
              </button>
            </div>
          ))}
          <button className={styles.filterClear} onClick={list.clearRules}>
            清除全部
          </button>
        </div>
      )}

      <div className={styles.tableWrap}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th className={styles.thSort} onClick={() => list.toggleSort('snapshotDate')}>
                快照日期{sortIcon('snapshotDate')}
              </th>
              <th>代码</th>
              {SORT_COLUMNS.map(c => (
                <th key={c.key} className={styles.thSort} onClick={() => list.toggleSort(c.key)}>
                  {c.label}
                  {sortIcon(c.key)}
                </th>
              ))}
              <th className={styles.thActions}></th>
            </tr>
          </thead>
          <tbody>
            {visible.length === 0 && (
              <tr>
                <td colSpan={13} className={styles.empty}>
                  {snapshots.length === 0
                    ? '暂无数据，点击右上角「+ 添加快照」开始记录'
                    : `没有匹配「${searchQuery}」的记录`}
                </td>
              </tr>
            )}
            {visible.map(s => (
              <tr key={s.id} className={`${styles.row} ${styles.rowClickable}`} onClick={() => onOpen(s)}>
                <td className={styles.date}>{s.snapshotDate}</td>
                <td>
                  <strong>{s.ticker}</strong>
                </td>
                <td className={styles.num}>{fmtNum(s.pe)}</td>
                <td className={styles.num}>{fmtNum(s.ps)}</td>
                <td className={styles.num}>{fmtNum(s.ntmPe)}</td>
                <td className={styles.num}>{fmtNum(s.ntmPs)}</td>
                <td className={styles.num}>{fmtNum(s.fcfMultiple)}</td>
                <td className={styles.num}>{fmtNum(s.fwdFcfMultiple)}</td>
                <td className={styles.num}>
                  <GrossMarginValue s={s} {...tip} />
                </td>
                <td className={styles.num}>{fmtNum(s.nonGaapNetMargin, true)}</td>
                <td className={styles.num}>
                  <NetMarginAvgValue s={s} {...tip} />
                </td>
                <td className={styles.num}>
                  <RoicValue s={s} {...tip} />
                </td>
                <td className={styles.tdActions} onClick={e => e.stopPropagation()}>
                  <div className={styles.rowActions}>
                    <button className={styles.actionIconBtn} title="编辑" onClick={() => onEdit(s)}>
                      ✎
                    </button>
                    <button className={`${styles.actionIconBtn} danger`} title="删除" onClick={() => onDelete(s)}>
                      ✕
                    </button>
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
