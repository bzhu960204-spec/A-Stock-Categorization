import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import type { StockSummary } from './api';
import styles from './features/stocks/StockList.module.css';
import shared from './features/stocks/StocksShared.module.css';

interface RowActionsProps {
  stock: StockSummary;
  archivedView: boolean;
  onAssign: (stock: StockSummary) => void;
  onTimeline: (stock: StockSummary) => void;
  onDocument: (stock: StockSummary) => void;
  onDelete: (stock: StockSummary) => void;
  onArchive?: (stock: StockSummary) => void;
  onUnarchive?: (stock: StockSummary) => void;
}

function RowActions({
  stock,
  archivedView,
  onAssign,
  onTimeline,
  onDocument,
  onDelete,
  onArchive,
  onUnarchive,
}: Readonly<RowActionsProps>) {
  const [open, setOpen] = useState(false);
  const btnRef = useRef<HTMLButtonElement>(null);
  const menuRef = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState<{ top: number; right: number }>({ top: 0, right: 0 });

  useLayoutEffect(() => {
    if (!open || !btnRef.current) return;
    const rect = btnRef.current.getBoundingClientRect();
    setPos({ top: rect.bottom + 4, right: window.innerWidth - rect.right });
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const close = () => setOpen(false);
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false);
    };
    const onDown = (e: MouseEvent) => {
      const t = e.target as Node;
      if (menuRef.current?.contains(t) || btnRef.current?.contains(t)) return;
      setOpen(false);
    };
    document.addEventListener('keydown', onKey);
    document.addEventListener('mousedown', onDown);
    window.addEventListener('scroll', close, true);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('keydown', onKey);
      document.removeEventListener('mousedown', onDown);
      window.removeEventListener('scroll', close, true);
      window.removeEventListener('resize', close);
    };
  }, [open]);

  const run = (fn: () => void) => {
    setOpen(false);
    fn();
  };

  return (
    <>
      <button
        type="button"
        className={`${styles.actionBtn} document`}
        title="研究日志"
        onClick={() => onDocument(stock)}
      >
        📄
      </button>
      <button type="button" className={styles.actionBtn} title="设置分类" onClick={() => onAssign(stock)}>
        🏷️
      </button>
      <button
        ref={btnRef}
        type="button"
        className={`${styles.actionBtn}${open ? ' active' : ''}`}
        title="更多操作"
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={() => setOpen(v => !v)}
      >
        ⋯
      </button>
      {open &&
        createPortal(
          <div ref={menuRef} className={styles.rowActionsMenu} role="menu" style={{ top: pos.top, right: pos.right }}>
            <button
              type="button"
              className={styles.rowMenuItem}
              role="menuitem"
              onClick={() => run(() => onTimeline(stock))}
            >
              <span className={styles.rowMenuIcon}>⏱️</span>查看时间线
            </button>
            {archivedView ? (
              <button
                type="button"
                className={styles.rowMenuItem}
                role="menuitem"
                onClick={() => run(() => onUnarchive?.(stock))}
              >
                <span className={styles.rowMenuIcon}>♻️</span>恢复（取消归档）
              </button>
            ) : (
              <button
                type="button"
                className={styles.rowMenuItem}
                role="menuitem"
                onClick={() => run(() => onArchive?.(stock))}
              >
                <span className={styles.rowMenuIcon}>📥</span>归档
              </button>
            )}
            <button
              type="button"
              className={`${styles.rowMenuItem} danger`}
              role="menuitem"
              onClick={() => run(() => onDelete(stock))}
            >
              <span className={styles.rowMenuIcon}>🗑️</span>删除
            </button>
          </div>,
          document.body,
        )}
    </>
  );
}

interface StockTableProps {
  stocks: StockSummary[];
  onOpenProfile: (stock: StockSummary) => void;
  onEditBasicInfo: (stock: StockSummary) => void;
  onSetResearchValue: (stock: StockSummary, newVal: number) => void;
  onAssign: (stock: StockSummary) => void;
  onTimeline: (stock: StockSummary) => void;
  onDocument: (stock: StockSummary) => void;
  onDelete: (stock: StockSummary) => void;
  onArchive?: (stock: StockSummary) => void;
  onUnarchive?: (stock: StockSummary) => void;
  archivedView?: boolean;
}

export function StockTable({
  stocks,
  onOpenProfile,
  onEditBasicInfo,
  onSetResearchValue,
  onAssign,
  onTimeline,
  onDocument,
  onDelete,
  onArchive,
  onUnarchive,
  archivedView = false,
}: Readonly<StockTableProps>) {
  if (stocks.length === 0) {
    return (
      <div className={styles.emptyState}>
        <p>{archivedView ? '归档区暂无股票' : '暂无股票数据'}</p>
        {!archivedView && <p className={styles.emptySub}>点击"添加股票"开始</p>}
      </div>
    );
  }

  return (
    <table className={styles.glassTable}>
      <thead>
        <tr>
          <th>代码</th>
          <th>名称</th>
          <th>备注</th>
          <th>研究价值</th>
          <th>操作</th>
        </tr>
      </thead>
      <tbody>
        {stocks.map(stock => (
          <tr key={stock.id} className="stock-row" onClick={() => onOpenProfile(stock)}>
            <td
              className={`${styles.stockCode} ${styles.clickableCode}`}
              title="点击编辑基本信息"
              onClick={e => {
                e.stopPropagation();
                onEditBasicInfo(stock);
              }}
            >
              <span className={`${shared.marketBadge} market-badge-${(stock.market || 'CN').toLowerCase()}`}>
                {stock.market || 'CN'}
              </span>
              {stock.code}
            </td>
            <td className={styles.stockName}>
              <div className={styles.stockNameMain}>{stock.name}</div>
              {stock.categories && stock.categories.length > 0 && (
                <div className={styles.stockCatDots}>
                  {stock.categories.map(cat => (
                    <span
                      key={cat.id}
                      className={styles.catDot}
                      title={cat.name}
                      style={{ background: cat.color || '#6366f1' } as React.CSSProperties}
                    />
                  ))}
                </div>
              )}
            </td>
            <td className={styles.stockNotes}>{stock.notes || '-'}</td>
            <td className={styles.stockResearch} onClick={e => e.stopPropagation()}>
              <div className="star-rating-inline">
                {[1, 2, 3, 4, 5].map(n => (
                  <span
                    key={n}
                    className={`star-btn ${(stock.researchValue ?? 0) >= n ? 'filled' : ''}`}
                    onClick={() => onSetResearchValue(stock, (stock.researchValue ?? 0) === n ? 0 : n)}
                    title={`设为 ${n} 星`}
                  >
                    {(stock.researchValue ?? 0) >= n ? '★' : '☆'}
                  </span>
                ))}
              </div>
            </td>
            <td className={styles.stockActions} onClick={e => e.stopPropagation()}>
              <RowActions
                stock={stock}
                archivedView={archivedView}
                onAssign={onAssign}
                onTimeline={onTimeline}
                onDocument={onDocument}
                onDelete={onDelete}
                onArchive={onArchive}
                onUnarchive={onUnarchive}
              />
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
