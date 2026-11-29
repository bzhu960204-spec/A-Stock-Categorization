import { useMemo, useRef, useState, type MouseEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { ThemePicker } from '../../ThemePicker';
import { type DocEditorHandle } from '../../DocEditor';
import CategorySidebar from '../../CategorySidebar';
import DocFilterBar from '../../DocFilterBar';
import DocCategoryPills from '../../DocCategoryPills';
import DocListToolbar from '../../DocListToolbar';
import DocEditModal from '../../DocEditModal';
import { getErrorMessage, type Idea, type IdeaCategory } from '../../api';
import { useConfirm, useToast } from '../../shared/ui/feedback/useFeedback';
import { ALL_SUB_CATEGORIES } from '../docs/docQueries';
import { useDocBrowser, useDocCache, useDocCategories } from '../docs/useDocCollection';
import { useDocModal } from '../docs/useDocModal';
import { useDocActions, type DocMessages } from '../docs/useDocActions';
import { DocItemRow, DocListState, DocMetaFields } from '../docs/DocListParts';
import { IdeaReadModal } from './IdeaReadModal';
import { IdeaAttachmentsSection } from './IdeaAttachmentsSection';
import {
  findIdea,
  ideaSource,
  useArchivedIdeas,
  useIdeaArchive,
  useIdeaAttachments,
  useIdeaComments,
} from './ideaQueries';
import { useOpenFromUrl } from '../search/useOpenFromUrl';
import docList from '../docs/DocList.module.css';

interface IdeaModuleProps {
  onGoHome: () => void;
  /** Archive-center view: lists archived ideas / folders and offers restore instead of archive. */
  forceArchived?: boolean;
}

const MESSAGES: DocMessages = {
  confirmDeleteCategory: name => `确定删除分类「${name}」？该分类下有 Idea 时无法删除。`,
  categoryNotEmpty: name => `无法删除「${name}」，请先移除该分类下的所有 Idea。`,
  titleRequired: '请填写 Idea 标题',
};

export default function IdeaModule({ onGoHome, forceArchived = false }: IdeaModuleProps) {
  const confirm = useConfirm();
  const toast = useToast();
  const allCategories = useDocCategories<IdeaCategory>(ideaSource);
  const browser = useDocBrowser<Idea>(ideaSource, { enabled: !forceArchived });
  const { archived, loading: loadingArchived } = useArchivedIdeas(forceArchived);
  const modal = useDocModal<Idea>();
  const actions = useDocActions({
    source: ideaSource,
    categories: allCategories,
    modal,
    filter: browser.filter,
    setFilter: browser.setFilter,
    messages: MESSAGES,
  });
  const archiveOps = useIdeaArchive();
  const cache = useDocCache(ideaSource.scope);
  const docEditorRef = useRef<DocEditorHandle>(null);
  const [dragIdea, setDragIdea] = useState<Idea | null>(null);

  const queryClient = useQueryClient();
  useOpenFromUrl(id => findIdea(queryClient, id, forceArchived), modal.openRead);

  const current = modal.item;
  const attachments = useIdeaAttachments(modal.open ? (current?.id ?? null) : null);
  const comments = useIdeaComments(modal.open ? (current?.id ?? null) : null);

  // The archive view lists archived folders plus folders that still hold archived ideas.
  const categories = useMemo(() => {
    if (!forceArchived) return allCategories.filter(c => !c.archived);
    const withArchived = new Set(archived.map(i => i.categoryId));
    return allCategories.filter(c => c.archived || withArchived.has(c.id));
  }, [forceArchived, allCategories, archived]);
  const shownArchived = useMemo(
    () => (browser.filter === null ? archived : archived.filter(i => i.categoryId === browser.filter)),
    [archived, browser.filter],
  );

  const folderName = browser.filter === null ? undefined : allCategories.find(c => c.id === browser.filter)?.name;

  /** Runs an archive / restore operation, closing the modal if it showed the affected idea. */
  const runArchiveOp = async (op: () => Promise<unknown>, idea: Idea | null, failMessage: string) => {
    try {
      await op();
    } catch (err) {
      toast.error(getErrorMessage(err, failMessage));
      return false;
    }
    if (idea && current?.id === idea.id) modal.close();
    return true;
  };

  const archiveIdea = (idea: Idea, e?: MouseEvent) => {
    e?.stopPropagation();
    return runArchiveOp(() => archiveOps.archive(idea), idea, '归档失败，请重试。');
  };

  const unarchiveIdea = (idea: Idea, e?: MouseEvent) => {
    e?.stopPropagation();
    return runArchiveOp(() => archiveOps.unarchive(idea), idea, '恢复失败，请重试。');
  };

  const archiveFolder = async (cat: IdeaCategory) => {
    if (
      !(await confirm({
        message: `归档整个文件夹「${cat.name}」？该文件夹及其下所有 Idea 都会被归档隐藏。`,
        confirmText: '归档',
      }))
    )
      return;
    if (
      (await runArchiveOp(() => archiveOps.archiveFolder(cat), null, '归档失败，请重试。')) &&
      browser.filter === cat.id
    ) {
      browser.setFilter(null);
    }
  };

  const unarchiveFolder = async (cat: IdeaCategory) => {
    if (
      (await runArchiveOp(() => archiveOps.unarchiveFolder(cat), null, '恢复失败，请重试。')) &&
      browser.filter === cat.id
    ) {
      browser.setFilter(null);
    }
  };

  const deleteArchived = async (idea: Idea, e?: MouseEvent) => {
    e?.stopPropagation();
    if (
      !(await confirm({
        message: `彻底删除「${idea.title}」？此操作不可恢复。`,
        confirmText: '彻底删除',
        danger: true,
      }))
    )
      return;
    try {
      await ideaSource.remove(idea.id);
    } catch (err) {
      toast.error(getErrorMessage(err, '删除失败，请重试。'));
      return;
    }
    if (current?.id === idea.id) modal.close();
    await cache.refreshItems();
  };

  const deleteComment = async (id: number) => {
    if (!(await confirm({ message: '确定删除该评论？', confirmText: '删除', danger: true }))) return;
    try {
      await comments.remove(id);
    } catch (err) {
      toast.error(getErrorMessage(err, '删除评论失败。'));
    }
  };

  const openNew = () =>
    modal.openNew({
      categoryName: folderName ?? '',
      subCategory: browser.subCategory !== ALL_SUB_CATEGORIES ? browser.subCategory : '',
    });

  const dropOnFolder = (cat: IdeaCategory) => {
    const idea = dragIdea;
    setDragIdea(null);
    if (idea) void actions.moveToCategory(idea, cat);
  };

  const { form } = modal;

  let title: string;
  let count: string;
  if (forceArchived) {
    title = folderName ? `📥 ${folderName} · 已归档` : '📥 已归档 Idea';
    count = loadingArchived ? '…' : `${shownArchived.length} 条`;
  } else {
    title = folderName ?? '全部 Idea';
    count = browser.isSearch
      ? browser.searching
        ? '…'
        : `${browser.shown.length} 条`
      : `${browser.shown.length}/${browser.items.length} 条`;
  }

  return (
    <div className="app-container">
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome} title="返回主页">
            ⌂
          </button>
          <h1 className="app-title">Idea Vault</h1>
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
          onArchiveFolder={!forceArchived ? archiveFolder : undefined}
          onRestoreFolder={forceArchived ? unarchiveFolder : undefined}
          onDropItem={!forceArchived ? dropOnFolder : undefined}
        />

        <div className={docList.mainContent}>
          <div className={docList.listWrap}>
            <DocListToolbar title={title} count={count}>
              {!forceArchived && (
                <button className={docList.newBtn} onClick={openNew}>
                  + 新增 Idea
                </button>
              )}
            </DocListToolbar>

            {forceArchived ? (
              <DocListState loading={loadingArchived} empty={shownArchived.length === 0} emptyText="归档区暂无 Idea">
                {shownArchived.map(idea => (
                  <DocItemRow
                    key={idea.id}
                    item={idea}
                    onOpen={modal.openRead}
                    actions={
                      <>
                        <button
                          className="chip-edit-btn"
                          title="恢复（取消归档）"
                          style={{ marginLeft: 4 }}
                          onClick={e => unarchiveIdea(idea, e)}
                        >
                          ♻️
                        </button>
                        <button
                          className="chip-edit-btn"
                          style={{ color: 'var(--danger)' }}
                          title="彻底删除"
                          onClick={e => deleteArchived(idea, e)}
                        >
                          ✕
                        </button>
                      </>
                    }
                  />
                ))}
              </DocListState>
            ) : (
              <>
                <DocFilterBar
                  search={browser.search}
                  onSearchChange={browser.setSearch}
                  searchPlaceholder="全局搜索 Idea 标题 / 内容…"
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
                  emptyText={browser.isSearch ? '无匹配 Idea' : '点击「+ 新增 Idea」开始记录'}
                >
                  {browser.shown.map(idea => (
                    <DocItemRow
                      key={idea.id}
                      item={idea}
                      onOpen={modal.openRead}
                      onRate={actions.rate}
                      drag={{ draggingId: dragIdea?.id ?? null, onStart: setDragIdea, onEnd: () => setDragIdea(null) }}
                      actions={
                        <>
                          <button
                            className="chip-edit-btn"
                            style={{ marginLeft: 4 }}
                            title="归档"
                            onClick={e => archiveIdea(idea, e)}
                          >
                            📥
                          </button>
                          <button
                            className="chip-edit-btn"
                            style={{ color: 'var(--danger)', marginLeft: 4 }}
                            title="删除"
                            onClick={e => actions.remove(idea, e)}
                          >
                            ✕
                          </button>
                        </>
                      }
                    />
                  ))}
                </DocListState>
              </>
            )}
          </div>
        </div>
      </main>

      {modal.open && modal.mode === 'read' && current && (
        <IdeaReadModal
          idea={current}
          attachments={attachments.attachments}
          comments={comments.comments}
          onClose={modal.close}
          onRate={n => actions.rate(current, n)}
          onEdit={() => modal.editItem(current)}
          headerExtra={
            current.archived ? (
              <button className="icon-btn" onClick={() => unarchiveIdea(current)} title="恢复">
                ♻️ 恢复
              </button>
            ) : (
              <button className="icon-btn" onClick={() => archiveIdea(current)} title="归档">
                📥 归档
              </button>
            )
          }
          onAddComment={comments.add}
          onUpdateComment={comments.edit}
          onDeleteComment={deleteComment}
        />
      )}

      {modal.open && modal.mode === 'edit' && (
        <DocEditModal
          titleValue={form.title}
          onTitleChange={v => modal.setField('title', v)}
          titlePlaceholder="Idea 标题 *"
          metaFields={
            <DocMetaFields
              idPrefix="idea"
              categories={allCategories}
              subCategories={browser.subCategories}
              categoryName={form.categoryName}
              onCategoryNameChange={v => modal.setField('categoryName', v)}
              subCategory={form.subCategory}
              onSubCategoryChange={v => modal.setField('subCategory', v)}
              subCategoryPlaceholder="子分类（如：策略 / 交易 / 观察…）"
            />
          }
          rating={form.rating}
          onRatingChange={v => modal.setField('rating', v)}
          content={form.content}
          onContentChange={modal.setContent}
          editorRef={docEditorRef}
          saveLabel="保存 Idea"
          saving={modal.saving}
          saveError={modal.saveError}
          onSave={actions.save}
          onCancel={modal.cancelEdit}
          onClose={modal.close}
          onDelete={current ? () => actions.remove(current) : undefined}
          bodyExtra={!!current && <IdeaAttachmentsSection ideaId={current.id} />}
        />
      )}
    </div>
  );
}
