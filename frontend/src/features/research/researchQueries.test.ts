import { describe, expect, it } from 'vitest';
import type { SectorReport } from '../../api';
import { ALL_REPORT_CATEGORIES, filterReports, reportCategoryOptions } from './researchQueries';

const report = (id: number, title: string, extra: Partial<SectorReport> = {}): SectorReport => ({
  id,
  sectorId: 1,
  sectorName: '半导体',
  title,
  content: '',
  source: null,
  reportDate: null,
  category: null,
  rating: 0,
  archived: false,
  archivedAt: null,
  createdAt: '2026-01-01',
  updatedAt: '2026-01-01',
  ...extra,
});

const reports = [
  report(1, 'HBM 深度', { source: '中信证券', reportDate: '2026-04-01', category: '科技', rating: 5 }),
  report(2, '消费复苏', { source: '华泰', category: '消费', rating: 2 }),
  report(3, '宏观展望', { reportDate: '2026-05-10', rating: 4 }),
];

describe('reportCategoryOptions', () => {
  it('lists distinct categories after 全部', () => {
    expect(reportCategoryOptions(reports)).toEqual([ALL_REPORT_CATEGORIES, '科技', '消费']);
  });
});

describe('filterReports', () => {
  const ids = (list: SectorReport[]) => list.map(r => r.id);

  it('matches the keyword case-insensitively against title, source and report date', () => {
    const base = { category: ALL_REPORT_CATEGORIES, minRating: 0 };
    expect(ids(filterReports(reports, { ...base, keyword: 'hbm' }))).toEqual([1]);
    expect(ids(filterReports(reports, { ...base, keyword: '华泰' }))).toEqual([2]);
    expect(ids(filterReports(reports, { ...base, keyword: '2026-05' }))).toEqual([3]);
  });

  it('combines category, minimum rating and keyword', () => {
    expect(ids(filterReports(reports, { category: ALL_REPORT_CATEGORIES, minRating: 4, keyword: '' }))).toEqual([1, 3]);
    expect(ids(filterReports(reports, { category: '科技', minRating: 4, keyword: '' }))).toEqual([1]);
    expect(ids(filterReports(reports, { category: '消费', minRating: 4, keyword: '' }))).toEqual([]);
  });
});
