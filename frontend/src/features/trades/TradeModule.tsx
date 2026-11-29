import { useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { ThemePicker } from '../../ThemePicker';
import { type DocEditorHandle } from '../../DocEditor';
import CategorySidebar from '../../CategorySidebar';
import DocFilterBar from '../../DocFilterBar';
import DocCategoryPills from '../../DocCategoryPills';
import DocListToolbar from '../../DocListToolbar';
import DocEditModal from '../../DocEditModal';
import DocReadModal from '../../DocReadModal';
import { printDocument } from '../../printExport';
import type { Trade, TradeCategory } from '../../api';
import { ALL_SUB_CATEGORIES, docKeys } from '../docs/docQueries';
import { useDocBrowser, useDocCategories } from '../docs/useDocCollection';
import { useDocModal } from '../docs/useDocModal';
import { useDocActions, type DocMessages } from '../docs/useDocActions';
import { DocItemRow, DocListState, DocMetaFields } from '../docs/DocListParts';
import { tradeSource } from './tradeSource';
import { findInList, useOpenFromUrl } from '../search/useOpenFromUrl';
import docList from '../docs/DocList.module.css';

interface TradeModuleProps {
  onGoHome: () => void;
}

const MESSAGES: DocMessages = {
  confirmDeleteCategory: name => `确定删除分类「${name}」？该分类下有记录时无法删除。`,
  categoryNotEmpty: name => `无法删除「${name}」，请先移除该分类下的所有交易记录。`,
  titleRequired: '请填写记录标题',
};

function exportPdf(trade: Trade) {
  printDocument({
    title: trade.title,
    metaParts: [
      trade.categoryName ? `分类：${trade.categoryName}` : '',
      trade.rating > 0 ? `评星：${'★'.repeat(trade.rating)}${'☆'.repeat(5 - trade.rating)}` : '',
      trade.createdAt ? `录入日期：${new Date(trade.createdAt).toLocaleDateString('zh-CN')}` : '',
    ],
    contentHtml: trade.content,
  });
}

export default function TradeModule({ onGoHome }: TradeModuleProps) {
  const categories = useDocCategories<TradeCategory>(tradeSource);
  const browser = useDocBrowser<Trade>(tradeSource);
  const modal = useDocModal<Trade>();
  const actions = useDocActions({
    source: tradeSource,
    categories,
    modal,
    filter: browser.filter,
    setFilter: browser.setFilter,
    messages: MESSAGES,
  });
  const docEditorRef = useRef<DocEditorHandle>(null);
  const queryClient = useQueryClient();
  useOpenFromUrl(
    id => findInList(queryClient, docKeys(tradeSource.scope).list(null), s => tradeSource.list(null, s), id),
    modal.openRead,
  );
  const [dragTrade, setDragTrade] = useState<Trade | null>(null);

  const folderName = browser.filter === null ? undefined : categories.find(c => c.id === browser.filter)?.name;

  const openNew = () =>
    modal.openNew({
      categoryName: folderName ?? '',
      subCategory: browser.subCategory !== ALL_SUB_CATEGORIES ? browser.subCategory : '',
    });

  const dropOnFolder = (cat: TradeCategory) => {
    const trade = dragTrade;
    setDragTrade(null);
    if (trade) void actions.moveToCategory(trade, cat);
  };

  const { form, item: current } = modal;

  return (
    <div className="app-container">
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome} title="返回主页">
            ⌂
          </button>
          <h1 className="app-title">交易记录</h1>
        </div>
        <div className="header-right">
          <ThemePicker />
        </div>
      </header>

      <main className="main-layout">
        <CategorySidebar
          categories={categories}
          filter={browser.filter}
          onSelect={browser.selectFolder}
          onAdd={actions.addCategory}
          onUpdate={actions.updateCategory}
          onDelete={actions.deleteCategory}
          onDropItem={dropOnFolder}
        />

        <div className={docList.mainContent}>
          <div className={docList.listWrap}>
            <DocListToolbar
              title={folderName ?? '全部记录'}
              count={
                browser.isSearch
                  ? browser.searching
                    ? '…'
                    : `${browser.shown.length} 条`
                  : `${browser.shown.length}/${browser.items.length} 条`
              }
            >
              <button className={docList.newBtn} onClick={openNew}>
                + 新增记录
              </button>
            </DocListToolbar>

            <DocFilterBar
              search={browser.search}
              onSearchChange={browser.setSearch}
              searchPlaceholder="全局搜索记录标题 / 内容…"
              starFilter={browser.starFilter}
              onStarFilterChange={browser.setStarFilter}
            />

            {!browser.isSearch && browser.subCategories.length > 1 && (
              <DocCategoryPills
                options={browser.subCategories}
                value={browser.subCategory}
                onChange={browser.setSubCategory}
              />
            )}

            <DocListState
              loading={browser.loading && !browser.isSearch}
              searching={browser.searching}
              empty={browser.shown.length === 0}
              emptyText={browser.isSearch ? '无匹配记录' : '点击「+ 新增记录」开始记录'}
            >
              {browser.shown.map(trade => (
                <DocItemRow
                  key={trade.id}
                  item={trade}
                  onOpen={modal.openRead}
                  onRate={actions.rate}
                  drag={{ draggingId: dragTrade?.id ?? null, onStart: setDragTrade, onEnd: () => setDragTrade(null) }}
                  actions={
                    <button
                      className="chip-edit-btn"
                      style={{ color: 'var(--danger)', marginLeft: 4 }}
                      title="删除"
                      onClick={e => actions.remove(trade, e)}
                    >
                      ✕
                    </button>
                  }
                />
              ))}
            </DocListState>
          </div>
        </div>
      </main>

      {modal.open && modal.mode === 'read' && current && (
        <DocReadModal
          title={current.title}
          categoryTag={
            current.categoryName ? <span className={docList.globalSectorTag}>{current.categoryName}</span> : undefined
          }
          rating={current.rating}
          onRate={n => actions.rate(current, n)}
          metaTags={
            <>
              {current.subCategory && <span className={docList.researchMetaTag}>{current.subCategory}</span>}
              {current.createdAt && (
                <span className={docList.researchMetaDate}>
                  {new Date(current.createdAt).toLocaleDateString('zh-CN')}
                </span>
              )}
            </>
          }
          content={current.content}
          onExportPdf={() => exportPdf(current)}
          onEdit={() => modal.editItem(current)}
          onClose={modal.close}
        />
      )}

      {modal.open && modal.mode === 'edit' && (
        <DocEditModal
          titleValue={form.title}
          onTitleChange={v => modal.setField('title', v)}
          titlePlaceholder="记录标题 *"
          metaFields={
            <DocMetaFields
              idPrefix="trade"
              categories={categories}
              subCategories={browser.subCategories}
              categoryName={form.categoryName}
              onCategoryNameChange={v => modal.setField('categoryName', v)}
              subCategory={form.subCategory}
              onSubCategoryChange={v => modal.setField('subCategory', v)}
              subCategoryPlaceholder="子分类（如：成功 / 失败 / 错过…）"
            />
          }
          rating={form.rating}
          onRatingChange={v => modal.setField('rating', v)}
          content={form.content}
          onContentChange={modal.setContent}
          editorRef={docEditorRef}
          saveLabel="保存记录"
          saving={modal.saving}
          saveError={modal.saveError}
          onSave={actions.save}
          onCancel={modal.cancelEdit}
          onClose={modal.close}
          onDelete={current ? () => actions.remove(current) : undefined}
        />
      )}
    </div>
  );
}
