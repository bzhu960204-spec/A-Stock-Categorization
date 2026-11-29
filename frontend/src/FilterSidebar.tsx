import { useState } from 'react';
import { KNOWN_MARKETS, MARKET_LABEL } from './constants';
import type { Category } from './api';
import styles from './features/stocks/StockList.module.css';

interface FilterSidebarProps {
  marketFilters: Set<string>;
  onToggleMarket: (m: string) => void;
  onClearMarkets: () => void;
  categories: Category[];
  selectedCategoryIds: Set<number>;
  filterMode: 'union' | 'intersection';
  onFilterModeChange: (mode: 'union' | 'intersection') => void;
  onOpenCategoryFilter: () => void;
  onClearCategories: () => void;
  onAddCategory: () => void;
  starFilter: number | null;
  onStarFilterChange: (v: number | null) => void;
}

interface CollapsibleSectionProps {
  title: string;
  badge?: React.ReactNode;
  children: React.ReactNode;
}

function CollapsibleSection({ title, badge, children }: Readonly<CollapsibleSectionProps>) {
  const [collapsed, setCollapsed] = useState(false);
  const toggle = () => setCollapsed(c => !c);
  return (
    <div className={styles.sidebarSection}>
      <div
        className={`${styles.sectionHeader} ${styles.sectionHeaderCollapsible}`}
        role="button"
        tabIndex={0}
        onClick={toggle}
        onKeyDown={e => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            toggle();
          }
        }}
      >
        <h3>
          {title}
          {badge}
        </h3>
        <span className={styles.collapseChevron}>{collapsed ? '▸' : '▾'}</span>
      </div>
      {!collapsed && children}
    </div>
  );
}

export function FilterSidebar({
  marketFilters,
  onToggleMarket,
  onClearMarkets,
  categories,
  selectedCategoryIds,
  filterMode,
  onFilterModeChange,
  onOpenCategoryFilter,
  onClearCategories,
  onAddCategory,
  starFilter,
  onStarFilterChange,
}: Readonly<FilterSidebarProps>) {
  return (
    <aside className={styles.glassSidebar}>
      {/* Market filter — multi-select, collapsible */}
      <CollapsibleSection
        title="市场"
        badge={marketFilters.size > 0 ? <span className={styles.filterBadge}>{marketFilters.size}</span> : null}
      >
        <div className={styles.marketFilterGroupMulti}>
          {KNOWN_MARKETS.map(m => (
            <button
              type="button"
              key={m}
              className={`${styles.marketFilterChip} ${marketFilters.has(m) ? 'active' : ''}`}
              onClick={() => onToggleMarket(m)}
            >
              {MARKET_LABEL[m]}
            </button>
          ))}
        </div>
        {marketFilters.size > 0 && (
          <div className={styles.sidebarFilterFooter} style={{ paddingTop: 6 }}>
            <span className={styles.filterActiveLabel}>已选 {marketFilters.size} 个</span>
            <button type="button" className={styles.clearFilterBtn} onClick={onClearMarkets}>
              清除
            </button>
          </div>
        )}
      </CollapsibleSection>

      {/* Category filter — popup modal */}
      <div className={styles.sidebarSection}>
        <div className={styles.sectionHeader}>
          <h3>
            分类标签
            {selectedCategoryIds.size > 0 && <span className={styles.filterBadge}>{selectedCategoryIds.size}</span>}
          </h3>
          <div className={styles.sectionHeaderRight}>
            <button type="button" className="small-btn" onClick={onAddCategory}>
              +
            </button>
          </div>
        </div>
        <div className={styles.catFilterTriggerArea}>
          <button
            type="button"
            className={`${styles.catFilterTriggerBtn} ${selectedCategoryIds.size > 0 ? styles.hasSelection : ''}`}
            onClick={onOpenCategoryFilter}
          >
            {selectedCategoryIds.size === 0 ? (
              <span className={styles.cftPlaceholder}>点击选择分类…</span>
            ) : (
              <span className={styles.cftTags}>
                {Array.from(selectedCategoryIds)
                  .slice(0, 3)
                  .map(id => {
                    const cat = categories.find(c => c.id === id);
                    if (!cat) return null;
                    return (
                      <span
                        key={id}
                        className={styles.cftTag}
                        style={{ '--chip-color': cat.color || '#6366f1' } as React.CSSProperties}
                      >
                        <span className={styles.cftTagDot} />
                        {cat.name}
                      </span>
                    );
                  })}
                {selectedCategoryIds.size > 3 && (
                  <span className={styles.cftMore}>+{selectedCategoryIds.size - 3}</span>
                )}
              </span>
            )}
            <span className={styles.cftIcon}>⊞</span>
          </button>
          {selectedCategoryIds.size > 0 && (
            <button type="button" className={styles.cftClearBtn} onClick={onClearCategories} title="清除筛选">
              ✕
            </button>
          )}
        </div>
        {selectedCategoryIds.size > 0 && (
          <div className={styles.catFilterModeRow}>
            <button
              type="button"
              className={`${styles.modeBtn} ${filterMode === 'union' ? 'active' : ''}`}
              onClick={() => onFilterModeChange('union')}
              title="包含任意一个选中的分类"
            >
              任一
            </button>
            <button
              type="button"
              className={`${styles.modeBtn} ${filterMode === 'intersection' ? 'active' : ''}`}
              onClick={() => onFilterModeChange('intersection')}
              title="同时包含所有选中的分类"
            >
              全部
            </button>
          </div>
        )}
      </div>

      {/* Star rating filter — collapsible, below categories */}
      <CollapsibleSection
        title="研究价值"
        badge={starFilter !== null ? <span className={styles.filterBadge}>{'★'.repeat(starFilter)}</span> : null}
      >
        <div className={styles.starFilterGroup}>
          <button
            type="button"
            className={`${styles.starFilterBtn} ${starFilter === null ? 'active' : ''}`}
            onClick={() => onStarFilterChange(null)}
          >
            全部
          </button>
          {[1, 2, 3, 4, 5].map(n => (
            <button
              type="button"
              key={n}
              className={`${styles.starFilterBtn} ${starFilter === n ? 'active' : ''}`}
              onClick={() => onStarFilterChange(starFilter === n ? null : n)}
              title={`至少 ${n} 星`}
            >
              {'★'.repeat(n)}
              {'☆'.repeat(5 - n)}
            </button>
          ))}
        </div>
      </CollapsibleSection>
    </aside>
  );
}
