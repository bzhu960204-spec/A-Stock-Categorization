import { useMemo, useRef, useState, type MouseEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { ThemePicker } from '../../ThemePicker';
import { type DocEditorHandle } from '../../DocEditor';
import CategorySidebar from '../../CategorySidebar';
import DocRow from '../../DocRow';
import DocFilterBar from '../../DocFilterBar';
import DocCategoryPills from '../../DocCategoryPills';
import DocListToolbar from '../../DocListToolbar';
import DocEditModal from '../../DocEditModal';
import DocReadModal from '../../DocReadModal';
import { printDocument } from '../../printExport';
import { getErrorMessage, type Sector, type SectorReport } from '../../api';
import { useConfirm, useToast } from '../../shared/ui/feedback/useFeedback';
import { useEditableModal } from '../docs/useDocModal';
import {
  ALL_REPORT_CATEGORIES,
  REPORT_FORM,
  filterReports,
  findReport,
  reportCategoryOptions,
  useArchivedReports,
  useResearchApi,
  useSectorReports,
  useSectors,
} from './researchQueries';
import { ReportMetaFields } from './ReportMetaFields';
import { useOpenFromUrl } from '../search/useOpenFromUrl';
import docList from '../docs/DocList.module.css';

interface ResearchModuleProps {
  onGoHome: () => void;
  /** Archive-center view: lists archived reports / sectors and offers restore instead of archive. */
  forceArchived?: boolean;
}

const preview = (html: string | null) =>
  html
    ? html
        .replace(/<[^>]*>/g, ' ')
        .replace(/\s+/g, ' ')
        .trim()
        .slice(0, 140)
    : '（无内容）';

const createdDate = (r: SectorReport) => new Date(r.createdAt).toLocaleDateString('zh-CN');

function exportPdf(report: SectorReport) {
  printDocument({
    title: report.title,
    stars: '★'.repeat(report.rating ?? 0) + '☆'.repeat(5 - (report.rating ?? 0)),
    metaParts: [
      report.sectorName ? `行业：${report.sectorName}` : '',
      report.source ? `来源：${report.source}` : '',
      report.reportDate ? `报告日期：${report.reportDate}` : '',
      report.createdAt ? `录入日期：${createdDate(report)}` : '',
    ],
    contentHtml: report.content,
  });
}

export default function ResearchModule({ onGoHome, forceArchived = false }: ResearchModuleProps) {
  const confirm = useConfirm();
  const toast = useToast();
  const api = useResearchApi();
  const sectors = useSectors();

  const [sectorId, setSectorId] = useState<number | null>(null);
  const [search, setSearch] = useState('');
  const [starFilter, setStarFilter] = useState(0);
  const [category, setCategory] = useState(ALL_REPORT_CATEGORIES);
  const [dragReport, setDragReport] = useState<SectorReport | null>(null);

  const { reports, loading } = useSectorReports(sectorId, !forceArchived);
  const { archived, loading: loadingArchived } = useArchivedReports(forceArchived);
  const modal = useEditableModal(REPORT_FORM);
  const docEditorRef = useRef<DocEditorHandle>(null);
  const queryClient = useQueryClient();
  useOpenFromUrl(id => findReport(queryClient, id, forceArchived), modal.openRead);

  const selectedSector = sectorId === null ? null : (sectors.find(s => s.id === sectorId) ?? null);
  const categories = useMemo(() => reportCategoryOptions(reports), [reports]);
  // A category that no longer exists (e.g. its last report was deleted) falls back to "全部".
  const activeCategory = categories.includes(category) ? category : ALL_REPORT_CATEGORIES;
  const shown = useMemo(
    () => filterReports(reports, { category: activeCategory, minRating: starFilter, keyword: search }),
    [reports, activeCategory, starFilter, search],
  );

  // The archive view lists archived sectors plus sectors that still hold archived reports.
  const sidebarSectors = useMemo(() => {
    if (!forceArchived) return sectors.filter(s => !s.archived);
    const withArchived = new Set(archived.map(r => r.sectorId));
    return sectors.filter(s => s.archived || withArchived.has(s.id));
  }, [forceArchived, sectors, archived]);
  const shownArchived = useMemo(
    () => (sectorId === null ? archived : archived.filter(r => r.sectorId === sectorId)),
    [archived, sectorId],
  );

  const selectSector = (id: number | null) => {
    // In the archive view clicking the selected sector again shows all archived reports.
    setSectorId(prev => (forceArchived && prev === id ? null : id));
    setSearch('');
    setStarFilter(0);
    setCategory(ALL_REPORT_CATEGORIES);
  };

  /** Runs a write; on failure shows a toast and returns false. */
  const attempt = async (op: () => Promise<unknown>, failMessage: string) => {
    try {
      await op();
      return true;
    } catch (err) {
      toast.error(getErrorMessage(err, failMessage));
      return false;
    }
  };

  const closeIfShowing = (report: SectorReport) => {
    if (modal.item?.id === report.id) modal.close();
  };

  // ── Sectors ──────────────────────────────────────────────────────────────
  const addSector = async (name: string) => {
    if (name.trim()) await api.createSector(name.trim());
  };

  const renameSector = async (id: number, name: string) => {
    if (name.trim()) await api.renameSector(id, name.trim());
  };

  const removeSector = async (sector: Sector) => {
    if (
      !(await confirm({
        message: `确定删除行业「${sector.name}」？此操作不可恢复。`,
        confirmText: '删除',
        danger: true,
      }))
    )
      return;
    try {
      await api.deleteSector(sector);
    } catch (err) {
      const status = (err as { response?: { status?: number } })?.response?.status;
      toast.error(
        status === 409
          ? `无法删除「${sector.name}」，该行业下还有研报，请先删除所有研报后再删除行业。`
          : getErrorMessage(err, '删除失败，请重试。'),
      );
      return;
    }
    if (sectorId === sector.id) setSectorId(null);
  };

  const archiveSector = async (sector: Sector) => {
    if (
      !(await confirm({
        message: `归档整个行业「${sector.name}」？该行业及其下所有研报都会被归档隐藏。`,
        confirmText: '归档',
      }))
    )
      return;
    if ((await attempt(() => api.archiveSector(sector), '归档失败，请重试。')) && sectorId === sector.id)
      setSectorId(null);
  };

  const unarchiveSector = async (sector: Sector) => {
    if ((await attempt(() => api.unarchiveSector(sector), '恢复失败，请重试。')) && sectorId === sector.id)
      setSectorId(null);
  };

  // ── Reports ──────────────────────────────────────────────────────────────
  const archiveReport = async (report: SectorReport, e?: MouseEvent) => {
    e?.stopPropagation();
    if (await attempt(() => api.archiveReport(report), '归档失败，请重试。')) closeIfShowing(report);
  };

  const unarchiveReport = async (report: SectorReport, e?: MouseEvent) => {
    e?.stopPropagation();
    if (await attempt(() => api.unarchiveReport(report), '恢复失败，请重试。')) closeIfShowing(report);
  };

  const deleteReport = async (report: SectorReport, permanent: boolean, e?: MouseEvent) => {
    e?.stopPropagation();
    const message = permanent
      ? `彻底删除研报「${report.title}」？此操作不可恢复。`
      : `确定删除研报「${report.title}」？`;
    if (!(await confirm({ message, confirmText: permanent ? '彻底删除' : '删除', danger: true }))) return;
    if (await attempt(() => api.deleteReport(report), '删除失败，请重试。')) closeIfShowing(report);
  };

  /** Clicking the current star count clears the rating. */
  const rateReport = async (report: SectorReport, stars: number) => {
    try {
      modal.syncItem(await api.rateReport(report, (report.rating ?? 0) === stars ? 0 : stars));
    } catch (err) {
      toast.error(getErrorMessage(err, '评分保存失败'));
    }
  };

  const dropOnSector = (target: Sector) => {
    const report = dragReport;
    setDragReport(null);
    if (!report || target.archived || report.sectorId === target.id) return;
    void attempt(() => api.moveReport(report, target.id), '移动研报失败');
  };

  const saveReport = () => modal.save(form => api.saveReport(form, modal.item, sectorId), '请填写报告标题');

  const openNew = () =>
    modal.openNew({
      category: activeCategory !== ALL_REPORT_CATEGORIES ? activeCategory : '',
      sectorId,
    });

  const { form, item: current } = modal;

  return (
    <div className="app-container">
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome} title="返回主页">
            ⌂
          </button>
          <h1 className="app-title">Sector Research</h1>
        </div>
        <div className="header-right">
          <ThemePicker />
        </div>
      </header>

      <main className="main-layout">
        <CategorySidebar
          title="行业"
          categories={sidebarSectors}
          filter={forceArchived ? (sectorId ?? -1) : sectorId}
          onSelect={selectSector}
          onAdd={addSector}
          onUpdate={renameSector}
          onDelete={removeSector}
          onArchiveFolder={!forceArchived ? archiveSector : undefined}
          onRestoreFolder={forceArchived ? unarchiveSector : undefined}
          onDropItem={!forceArchived ? dropOnSector : undefined}
          showAll={!forceArchived}
          fullWidthAll
          canAdd={!forceArchived}
          canEdit={!forceArchived}
          searchable
          searchPlaceholder="过滤行业…"
        />

        <div className={docList.mainContent}>
          <div className={docList.listWrap}>
            {forceArchived ? (
              <>
                <DocListToolbar
                  title={selectedSector ? `📥 ${selectedSector.name} · 已归档` : '📥 已归档研报'}
                  count={loadingArchived ? '…' : `${shownArchived.length} 篇`}
                />
                {loadingArchived ? (
                  <div className={docList.researchEmptyState}>加载中…</div>
                ) : shownArchived.length === 0 ? (
                  <div className={docList.researchEmptyState}>归档区暂无研报</div>
                ) : (
                  <div className={docList.list}>
                    {shownArchived.map(report => (
                      <DocRow
                        key={report.id}
                        onClick={() => modal.openRead(report)}
                        tags={<span className={docList.globalSectorTag}>{report.sectorName}</span>}
                        title={report.title}
                        preview={preview(report.content)}
                        rating={report.rating ?? 0}
                        date={createdDate(report)}
                        actions={
                          <div className={docList.rowActions} onClick={e => e.stopPropagation()}>
                            <button
                              className="chip-edit-btn"
                              title="恢复（取消归档）"
                              onClick={e => unarchiveReport(report, e)}
                            >
                              ♻️
                            </button>
                            <button
                              className="chip-edit-btn"
                              title="彻底删除"
                              style={{ color: 'var(--danger)' }}
                              onClick={e => deleteReport(report, true, e)}
                            >
                              ✕
                            </button>
                          </div>
                        }
                      />
                    ))}
                  </div>
                )}
              </>
            ) : (
              <>
                <DocListToolbar
                  title={selectedSector?.name ?? '全部研报'}
                  count={`${shown.length}/${reports.length} 篇`}
                >
                  {selectedSector && (
                    <button className={docList.newBtn} onClick={openNew}>
                      + 新增研报
                    </button>
                  )}
                </DocListToolbar>

                <DocFilterBar
                  search={search}
                  onSearchChange={setSearch}
                  searchPlaceholder={
                    selectedSector ? '搜索本行业标题 / 来源 / 日期…' : '搜索全部研报标题 / 来源 / 日期…'
                  }
                  starFilter={starFilter}
                  onStarFilterChange={setStarFilter}
                  showClear={false}
                />

                {categories.length > 1 && (
                  <DocCategoryPills options={categories} value={activeCategory} onChange={setCategory} />
                )}

                {loading ? (
                  <div className={docList.researchEmptyState}>加载中…</div>
                ) : reports.length === 0 ? (
                  <div className={docList.researchEmptyState} style={{ flexDirection: 'column', gap: 14 }}>
                    <span style={{ fontSize: '2rem' }}>📋</span>
                    <span>{selectedSector ? '暂无研报，点击「新增研报」开始记录' : '暂无研报'}</span>
                  </div>
                ) : shown.length === 0 ? (
                  <div className={docList.researchEmptyState}>无匹配结果</div>
                ) : (
                  <div className={docList.list}>
                    {shown.map(report => (
                      <DocRow
                        key={report.id}
                        draggable
                        dragging={dragReport?.id === report.id}
                        onDragStart={e => {
                          setDragReport(report);
                          e.dataTransfer.effectAllowed = 'move';
                        }}
                        onDragEnd={() => setDragReport(null)}
                        onClick={() => modal.openRead(report)}
                        tags={
                          !selectedSector ? (
                            <span className={docList.globalSectorTag}>{report.sectorName}</span>
                          ) : report.category ? (
                            <span className={docList.globalSectorTag}>{report.category}</span>
                          ) : undefined
                        }
                        title={report.title}
                        preview={preview(report.content)}
                        rating={report.rating ?? 0}
                        onRate={n => rateReport(report, n)}
                        date={createdDate(report)}
                        actions={
                          <div className={docList.rowActions} onClick={e => e.stopPropagation()}>
                            <button className="chip-edit-btn" title="编辑" onClick={() => modal.editItem(report)}>
                              ✎
                            </button>
                            <button className="chip-edit-btn" title="归档" onClick={e => archiveReport(report, e)}>
                              📥
                            </button>
                            <button
                              className="chip-edit-btn"
                              title="删除"
                              style={{ color: 'var(--danger)' }}
                              onClick={e => deleteReport(report, false, e)}
                            >
                              ✕
                            </button>
                          </div>
                        }
                      />
                    ))}
                  </div>
                )}
              </>
            )}
          </div>
        </div>
      </main>

      {modal.open && modal.mode === 'read' && current && (
        <DocReadModal
          title={current.title}
          rating={current.rating}
          onRate={n => rateReport(current, n)}
          metaTags={
            <>
              {current.sectorName && <span className={docList.researchMetaTag}>{current.sectorName}</span>}
              {current.source && <span className={docList.researchMetaTag}>{current.source}</span>}
              {current.reportDate && <span className={docList.researchMetaTag}>{current.reportDate}</span>}
              {current.category && <span className={docList.researchMetaTag}>{current.category}</span>}
              {current.createdAt && <span className={docList.researchMetaDate}>{createdDate(current)}</span>}
            </>
          }
          content={current.content}
          onExportPdf={() => exportPdf(current)}
          onEdit={() => modal.editItem(current)}
          onClose={modal.close}
          headerExtra={
            current.archived ? (
              <button className="icon-btn" onClick={() => unarchiveReport(current)} title="恢复">
                ♻️ 恢复
              </button>
            ) : (
              <button className="icon-btn" onClick={() => archiveReport(current)} title="归档">
                📥 归档
              </button>
            )
          }
        />
      )}

      {modal.open && modal.mode === 'edit' && (
        <DocEditModal
          titleValue={form.title}
          onTitleChange={v => modal.setField('title', v)}
          titlePlaceholder="报告标题 *"
          metaFields={
            <ReportMetaFields
              form={form}
              setField={modal.setField}
              categories={categories}
              sectors={sectors}
              showSectorPicker={!!current}
            />
          }
          content={form.content}
          onContentChange={modal.setContent}
          editorRef={docEditorRef}
          saveLabel="保存研报"
          saving={modal.saving}
          saveError={modal.saveError}
          onSave={saveReport}
          onCancel={modal.cancelEdit}
          onClose={modal.close}
        />
      )}
    </div>
  );
}
