import { describe, expect, it, vi } from 'vitest';
import { ALL_SUB_CATEGORIES, filterDocs, resolveCategoryId, subCategoryOptions, type DocItem } from './docQueries';

const doc = (id: number, subCategory: string | null = null, rating = 0): DocItem => ({
  id,
  categoryId: null,
  categoryName: null,
  subCategory,
  title: `t${id}`,
  content: '',
  rating,
  createdAt: '2026-01-01',
});

describe('subCategoryOptions', () => {
  it('lists distinct sub-categories in first-seen order after 全部', () => {
    expect(subCategoryOptions([doc(1, 'b'), doc(2), doc(3, 'a'), doc(4, 'b')])).toEqual([ALL_SUB_CATEGORIES, 'b', 'a']);
  });
});

describe('filterDocs', () => {
  const items = [doc(1, 'a', 5), doc(2, 'a', 2), doc(3, 'b', 4), doc(4, undefined, 4)];

  it('combines the sub-category and minimum-rating filters', () => {
    expect(filterDocs(items, 'a', 3).map(d => d.id)).toEqual([1]);
    expect(filterDocs(items, ALL_SUB_CATEGORIES, 4).map(d => d.id)).toEqual([1, 3, 4]);
    expect(filterDocs(items, ALL_SUB_CATEGORIES, 0)).toHaveLength(4);
  });
});

describe('resolveCategoryId', () => {
  const categories = [{ id: 7, name: '短线' }];

  it('reuses an existing folder by trimmed name without creating one', async () => {
    const create = vi.fn();
    await expect(resolveCategoryId('  短线 ', categories, create)).resolves.toEqual({ id: 7, created: false });
    expect(create).not.toHaveBeenCalled();
  });

  it('creates a missing folder and treats a blank name as no folder', async () => {
    const create = vi.fn().mockResolvedValue({ id: 9, name: '长线' });
    await expect(resolveCategoryId('长线', categories, create)).resolves.toEqual({ id: 9, created: true });
    expect(create).toHaveBeenCalledWith('长线');
    await expect(resolveCategoryId('  ', categories, create)).resolves.toEqual({ id: null, created: false });
  });
});
