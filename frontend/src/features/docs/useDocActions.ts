import type { MouseEvent } from 'react';
import { getErrorMessage } from '../../api';
import { useConfirm, useToast } from '../../shared/ui/feedback/useFeedback';
import { resolveCategoryId, toPayload, type DocCategory, type DocItem, type DocSource } from './docQueries';
import { useDocCache } from './useDocCollection';
import type { DocModal } from './useDocModal';

export interface DocMessages {
  /** Confirm text shown before deleting a folder. */
  confirmDeleteCategory: (name: string) => string;
  /** Shown when the backend refuses to delete a non-empty folder (409). */
  categoryNotEmpty: (name: string) => string;
  titleRequired: string;
}

interface Options<T extends DocItem, C extends DocCategory> {
  source: DocSource<T, C>;
  categories: readonly C[];
  modal: DocModal<T>;
  /** Currently selected folder; reset to "all" when that folder disappears. */
  filter: number | null;
  setFilter: (id: number | null) => void;
  messages: DocMessages;
}

/** Write operations shared by the document modules; every write keeps the query cache in sync. */
export function useDocActions<T extends DocItem, C extends DocCategory>({
  source,
  categories,
  modal,
  filter,
  setFilter,
  messages,
}: Options<T, C>) {
  const confirm = useConfirm();
  const toast = useToast();
  const cache = useDocCache(source.scope);

  const addCategory = async (name: string) => {
    await source.createCategory(name);
    await cache.refreshCategories();
  };

  const updateCategory = async (id: number, name: string) => {
    await source.updateCategory(id, name);
    // Items carry the folder name too.
    await Promise.all([cache.refreshCategories(), cache.refreshItems()]);
  };

  const deleteCategory = async (cat: C) => {
    if (!(await confirm({ message: messages.confirmDeleteCategory(cat.name), confirmText: '删除', danger: true })))
      return;
    try {
      await source.deleteCategory(cat.id);
    } catch (err) {
      const status = (err as { response?: { status?: number } })?.response?.status;
      toast.error(status === 409 ? messages.categoryNotEmpty(cat.name) : getErrorMessage(err, '删除失败，请重试。'));
      return;
    }
    if (filter === cat.id) setFilter(null);
    await cache.refreshCategories();
  };

  /** Clicking the current star count clears the rating. */
  const rate = async (item: T, stars: number, e?: MouseEvent) => {
    e?.stopPropagation();
    try {
      const updated = await source.rate(item.id, item.rating === stars ? 0 : stars);
      cache.patchItem(updated);
      modal.syncItem(updated);
    } catch (err) {
      toast.error(getErrorMessage(err, '评分保存失败'));
    }
  };

  const remove = async (item: T, e?: MouseEvent) => {
    e?.stopPropagation();
    if (!(await confirm({ message: `确定删除「${item.title}」？`, confirmText: '删除', danger: true }))) return;
    try {
      await source.remove(item.id);
    } catch (err) {
      toast.error(getErrorMessage(err, '删除失败，请重试。'));
      return;
    }
    if (modal.item?.id === item.id) modal.close();
    await cache.refreshItems();
  };

  const moveToCategory = async (item: T, cat: C) => {
    if (item.categoryId === cat.id) return;
    try {
      await source.update(item.id, toPayload(item, { categoryId: cat.id }));
    } catch (err) {
      toast.error(getErrorMessage(err, '移动失败，请重试。'));
      return;
    }
    await cache.refreshItems();
  };

  const save = () =>
    modal.save(async form => {
      const category = await resolveCategoryId(form.categoryName, categories, source.createCategory);
      if (category.created) void cache.refreshCategories();
      const payload = {
        title: form.title.trim(),
        content: form.content,
        categoryId: category.id,
        subCategory: form.subCategory.trim() || undefined,
        rating: form.rating,
      };
      const saved = modal.item ? await source.update(modal.item.id, payload) : await source.create(payload);
      await cache.refreshItems();
      return saved;
    }, messages.titleRequired);

  return { addCategory, updateCategory, deleteCategory, rate, remove, moveToCategory, save };
}
