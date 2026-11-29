import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import {
  archiveSector,
  archiveSectorReport,
  createSector,
  createSectorReport,
  deleteSector,
  deleteSectorReport,
  getAllSectorReports,
  getArchivedSectorReports,
  getSectorReports,
  getSectors,
  moveSectorReport,
  unarchiveSector,
  unarchiveSectorReport,
  updateSector,
  updateSectorReport,
  updateSectorReportRating,
  type Sector,
  type SectorReport,
} from '../../api';
import { docKeys } from '../docs/docQueries';
import type { EditableForm } from '../docs/useDocModal';
import { findInList } from '../search/useOpenFromUrl';

/** Same key layout as the other document modules: report lists under `items`, sectors under `categories`. */
export const researchKeys = docKeys('research');

export const ALL_REPORT_CATEGORIES = '全部';

export interface ReportForm extends EditableForm {
  source: string;
  reportDate: string;
  category: string;
  /** Target sector when editing; changing it moves the report. */
  sectorId: number | null;
}

export const REPORT_FORM = {
  empty: { title: '', content: '', source: '', reportDate: '', category: '', sectorId: null } as ReportForm,
  fromItem: (r: SectorReport): ReportForm => ({
    title: r.title,
    content: r.content || '',
    source: r.source || '',
    reportDate: r.reportDate || '',
    category: r.category || '',
    sectorId: r.sectorId,
  }),
};

/** "全部" followed by the distinct report categories in list order. */
export function reportCategoryOptions(reports: readonly SectorReport[]): string[] {
  const seen = new Set<string>();
  for (const r of reports) if (r.category) seen.add(r.category);
  return [ALL_REPORT_CATEGORIES, ...seen];
}

/** Client-side filters: category pill, minimum stars, and keyword over title / source / report date. */
export function filterReports(
  reports: readonly SectorReport[],
  { category, minRating, keyword }: { category: string; minRating: number; keyword: string },
): SectorReport[] {
  const kw = keyword.trim().toLowerCase();
  return reports.filter(
    r =>
      (category === ALL_REPORT_CATEGORIES || (r.category || '') === category) &&
      (minRating <= 0 || (r.rating ?? 0) >= minRating) &&
      (!kw ||
        r.title.toLowerCase().includes(kw) ||
        (r.source ?? '').toLowerCase().includes(kw) ||
        (r.reportDate ?? '').includes(kw)),
  );
}

const EMPTY: never[] = [];

export function useSectors() {
  const query = useQuery({
    queryKey: researchKeys.categories,
    queryFn: async ({ signal }) => (await getSectors(signal)).data,
  });
  return query.data ?? (EMPTY as Sector[]);
}

/** Reports of one sector, or of all sectors when `sectorId` is null. */
export function useSectorReports(sectorId: number | null, enabled: boolean) {
  const query = useQuery({
    queryKey: researchKeys.list(sectorId),
    queryFn: async ({ signal }) =>
      (sectorId == null ? await getAllSectorReports(signal) : await getSectorReports(sectorId, signal)).data,
    enabled,
  });
  return { reports: query.data ?? (EMPTY as SectorReport[]), loading: enabled && query.isPending };
}

/** A report for the Ctrl+K deep link, from the cached list the module shows (all active reports, or the archive). */
export function findReport(queryClient: QueryClient, id: number, archived: boolean) {
  return archived
    ? findInList(queryClient, researchKeys.archived, async signal => (await getArchivedSectorReports(signal)).data, id)
    : findInList(queryClient, researchKeys.list(null), async signal => (await getAllSectorReports(signal)).data, id);
}

export function useArchivedReports(enabled: boolean) {
  const query = useQuery({
    queryKey: researchKeys.archived,
    queryFn: async ({ signal }) => (await getArchivedSectorReports(signal)).data,
    enabled,
  });
  return { archived: query.data ?? (EMPTY as SectorReport[]), loading: enabled && query.isPending };
}

/**
 * Research write calls. Each one refreshes exactly the cached data it can
 * change (report lists carry the sector name, so sector edits refresh both).
 */
export function useResearchApi() {
  const queryClient = useQueryClient();
  const refreshReports = () => queryClient.invalidateQueries({ queryKey: researchKeys.items });
  const refreshAll = () =>
    Promise.all([refreshReports(), queryClient.invalidateQueries({ queryKey: researchKeys.categories })]);
  const patchReport = (updated: SectorReport) =>
    queryClient.setQueriesData<SectorReport[]>({ queryKey: researchKeys.items }, list =>
      list?.map(r => (r.id === updated.id ? updated : r)),
    );

  return {
    createSector: async (name: string) => {
      await createSector({ name });
      await refreshAll();
    },
    renameSector: async (id: number, name: string) => {
      await updateSector(id, { name });
      await refreshAll();
    },
    deleteSector: async (sector: Sector) => {
      await deleteSector(sector.id);
      await refreshAll();
    },
    archiveSector: async (sector: Sector) => {
      await archiveSector(sector.id);
      await refreshAll();
    },
    unarchiveSector: async (sector: Sector) => {
      await unarchiveSector(sector.id);
      await refreshAll();
    },

    archiveReport: async (r: SectorReport) => {
      await archiveSectorReport(r.sectorId, r.id);
      await refreshReports();
    },
    // Restoring a single report can make its archived sector active again.
    unarchiveReport: async (r: SectorReport) => {
      await unarchiveSectorReport(r.sectorId, r.id);
      await refreshAll();
    },
    deleteReport: async (r: SectorReport) => {
      await deleteSectorReport(r.sectorId, r.id);
      await refreshReports();
    },
    moveReport: async (r: SectorReport, targetSectorId: number) => {
      await moveSectorReport(r.sectorId, r.id, targetSectorId);
      await refreshReports();
    },
    rateReport: async (r: SectorReport, rating: number) => {
      const updated = (await updateSectorReportRating(r.sectorId, r.id, rating)).data;
      patchReport(updated);
      return updated;
    },
    /** Creates in `sectorId`, or updates `existing` (moving it when the form's sector differs). */
    saveReport: async (form: ReportForm, existing: SectorReport | null, sectorId: number | null) => {
      const payload = {
        title: form.title.trim(),
        content: form.content,
        source: form.source.trim() || undefined,
        reportDate: form.reportDate.trim() || undefined,
        category: form.category.trim() || undefined,
      };
      let saved: SectorReport;
      if (existing) {
        const moved = form.sectorId != null && form.sectorId !== existing.sectorId;
        saved = (
          await updateSectorReport(existing.sectorId, existing.id, {
            ...payload,
            targetSectorId: moved ? form.sectorId! : undefined,
          })
        ).data;
      } else {
        if (sectorId == null) throw new Error('No sector selected');
        saved = (await createSectorReport(sectorId, payload)).data;
      }
      await refreshReports();
      return saved;
    },
  };
}
