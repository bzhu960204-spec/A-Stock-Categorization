import type { DragEvent, ReactNode } from 'react';
import DocRow from '../../DocRow';
import { ALL_SUB_CATEGORIES, docPreview, type DocCategory, type DocItem } from './docQueries';
import docList from './DocList.module.css';

interface DocItemRowProps<T extends DocItem> {
  item: T;
  onOpen: (item: T) => void;
  /** Omit for a read-only rating. */
  onRate?: (item: T, stars: number) => void;
  actions?: ReactNode;
  /** Enables dragging the row onto a folder in the sidebar. */
  drag?: { draggingId: number | null; onStart: (item: T) => void; onEnd: () => void };
}

/** List row for an Idea / Trade document: folder + sub-category tags, preview, rating and date. */
export function DocItemRow<T extends DocItem>({ item, onOpen, onRate, actions, drag }: Readonly<DocItemRowProps<T>>) {
  return (
    <DocRow
      draggable={!!drag}
      dragging={drag?.draggingId === item.id}
      onDragStart={
        drag
          ? (e: DragEvent) => {
              drag.onStart(item);
              e.dataTransfer.effectAllowed = 'move';
            }
          : undefined
      }
      onDragEnd={drag?.onEnd}
      onClick={() => onOpen(item)}
      tags={
        <>
          {item.categoryName && <span className={docList.globalSectorTag}>{item.categoryName}</span>}
          {item.subCategory && (
            <span className="doc-category-pill active" style={{ fontSize: '0.68rem', padding: '1px 8px' }}>
              {item.subCategory}
            </span>
          )}
        </>
      }
      title={item.title}
      preview={docPreview(item.content)}
      rating={item.rating}
      onRate={onRate ? n => onRate(item, n) : undefined}
      date={new Date(item.createdAt).toLocaleDateString('zh-CN')}
      actions={actions}
    />
  );
}

interface DocListStateProps {
  loading: boolean;
  searching?: boolean;
  empty: boolean;
  emptyText: string;
  children: ReactNode;
}

/** Loading / searching / empty placeholders around a document list. */
export function DocListState({ loading, searching, empty, emptyText, children }: Readonly<DocListStateProps>) {
  if (loading) return <div className={docList.researchEmptyState}>加载中…</div>;
  if (searching) return <div className={docList.researchEmptyState}>搜索中…</div>;
  if (empty) return <div className={docList.researchEmptyState}>{emptyText}</div>;
  return <div className={docList.list}>{children}</div>;
}

interface DocMetaFieldsProps {
  /** Prefix for the datalist ids, unique per module. */
  idPrefix: string;
  categories: readonly DocCategory[];
  subCategories: readonly string[];
  categoryName: string;
  onCategoryNameChange: (value: string) => void;
  subCategory: string;
  onSubCategoryChange: (value: string) => void;
  subCategoryPlaceholder: string;
}

/** Folder (free text, auto-created on save) and sub-category inputs of the edit modal. */
export function DocMetaFields({
  idPrefix,
  categories,
  subCategories,
  categoryName,
  onCategoryNameChange,
  subCategory,
  onSubCategoryChange,
  subCategoryPlaceholder,
}: Readonly<DocMetaFieldsProps>) {
  return (
    <>
      <input
        className={docList.modalMetaInput}
        placeholder="文件夹分类（可直接输入新分类名）"
        list={`${idPrefix}-category-list`}
        value={categoryName}
        onChange={e => onCategoryNameChange(e.target.value)}
      />
      <datalist id={`${idPrefix}-category-list`}>
        {categories.map(cat => (
          <option key={cat.id} value={cat.name} />
        ))}
      </datalist>
      <input
        className={docList.modalMetaInput}
        placeholder={subCategoryPlaceholder}
        list={`${idPrefix}-subcategory-list`}
        value={subCategory}
        onChange={e => onSubCategoryChange(e.target.value)}
      />
      <datalist id={`${idPrefix}-subcategory-list`}>
        {subCategories
          .filter(c => c !== ALL_SUB_CATEGORIES)
          .map(c => (
            <option key={c} value={c} />
          ))}
      </datalist>
    </>
  );
}
