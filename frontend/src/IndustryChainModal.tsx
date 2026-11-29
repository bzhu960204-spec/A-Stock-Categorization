import { useState, useEffect } from 'react';
import { autoFenceBoxArt } from './shared/markdown';
import { MarkdownView } from './shared/MarkdownView';
import { buildChainsPrintHtml } from './printExport';
import { useEscapeKey } from './useEscapeKey';
import {
  getIndustryChains,
  createIndustryChain,
  updateIndustryChain,
  deleteIndustryChain,
  type StockSummary,
  type IndustryChain,
} from './api';
import { useToast } from './shared/ui/feedback/useFeedback';
import styles from './features/stocks/IndustryChain.module.css';

interface IndustryChainModalProps {
  stock: StockSummary;
  open: boolean;
  onClose: () => void;
}

export function IndustryChainModal({ stock, open, onClose }: IndustryChainModalProps) {
  const toast = useToast();
  const [industryChains, setIndustryChains] = useState<IndustryChain[]>([]);
  const [loadingChains, setLoadingChains] = useState(false);
  const [chainFormMode, setChainFormMode] = useState<'none' | 'add' | 'edit' | 'json-import'>('none');
  const [editingChain, setEditingChain] = useState<IndustryChain | null>(null);
  const [chainFormTitle, setChainFormTitle] = useState('');
  const [chainFormContent, setChainFormContent] = useState('');
  const [savingChain, setSavingChain] = useState(false);
  const [viewingChain, setViewingChain] = useState<IndustryChain | null>(null);
  const [pendingDeleteChain, setPendingDeleteChain] = useState<IndustryChain | null>(null);
  const [chainJsonText, setChainJsonText] = useState('');
  const [chainJsonError, setChainJsonError] = useState('');
  const [importingChains, setImportingChains] = useState(false);

  // Reset view state each time the modal opens (adjusting state during render).
  const [prevOpen, setPrevOpen] = useState(false);
  const [prevStockId, setPrevStockId] = useState(stock.id);
  if (open !== prevOpen || stock.id !== prevStockId) {
    setPrevOpen(open);
    setPrevStockId(stock.id);
    if (open) {
      setChainFormMode('none');
      setEditingChain(null);
      setViewingChain(null);
      setPendingDeleteChain(null);
      setChainJsonText('');
      setChainJsonError('');
      setLoadingChains(true);
    }
  }

  // Load chains each time the modal opens.
  useEffect(() => {
    if (!open) return;
    getIndustryChains(stock.id)
      .then(res => setIndustryChains(res.data))
      .finally(() => setLoadingChains(false));
  }, [open, stock.id]);

  const openAddChainForm = () => {
    setChainFormMode('add');
    setEditingChain(null);
    setChainFormTitle('');
    setChainFormContent('');
  };

  const openEditChainForm = (chain: IndustryChain) => {
    setChainFormMode('edit');
    setEditingChain(chain);
    setChainFormTitle(chain.title);
    setChainFormContent(chain.content);
  };

  const handleExportChainsPdf = () => {
    if (industryChains.length === 0) return;
    const printHtml = buildChainsPrintHtml(stock, industryChains);

    const w = window.open('', '_blank', 'width=900,height=700');
    if (!w) {
      toast.error('请允许弹出窗口以导出 PDF');
      return;
    }
    w.document.write(printHtml);
    w.document.close();
    w.focus();
    setTimeout(() => {
      w.print();
    }, 600);
  };

  const handleImportChainsJson = async () => {
    setChainJsonError('');
    let parsed: { title: string; content: string }[];
    try {
      const raw = JSON.parse(chainJsonText);
      if (!Array.isArray(raw)) throw new Error('顶层必须是 JSON 数组 [ ... ]');
      parsed = raw.map((item, i) => {
        if (typeof item?.title !== 'string' || !item.title.trim()) throw new Error(`第 ${i + 1} 项缺少 title 字段`);
        if (typeof item?.content !== 'string' || !item.content.trim())
          throw new Error(`第 ${i + 1} 项缺少 content 字段`);
        return { title: item.title.trim(), content: item.content.trim() };
      });
    } catch (e: unknown) {
      setChainJsonError((e as Error).message || 'JSON 格式错误');
      return;
    }
    setImportingChains(true);
    try {
      const results: IndustryChain[] = [];
      for (const item of parsed) {
        const res = await createIndustryChain(stock.id, item);
        results.push(res.data);
      }
      setIndustryChains(prev => [...prev, ...results]);
      setChainFormMode('none');
      setChainJsonText('');
      setChainJsonError('');
    } catch {
      setChainJsonError('导入失败，请重试。');
    } finally {
      setImportingChains(false);
    }
  };

  const handleSaveChain = async () => {
    if (!chainFormTitle.trim() || !chainFormContent.trim()) return;
    setSavingChain(true);
    try {
      if (chainFormMode === 'add') {
        const res = await createIndustryChain(stock.id, {
          title: chainFormTitle.trim(),
          content: chainFormContent.trim(),
        });
        setIndustryChains(prev => [...prev, res.data]);
        setViewingChain(res.data);
      } else if (chainFormMode === 'edit' && editingChain) {
        const res = await updateIndustryChain(stock.id, editingChain.id, {
          title: chainFormTitle.trim(),
          content: chainFormContent.trim(),
        });
        setIndustryChains(prev => prev.map(c => (c.id === res.data.id ? res.data : c)));
        setViewingChain(res.data); // return to read view with updated content
      }
      setChainFormMode('none');
      setEditingChain(null);
    } finally {
      setSavingChain(false);
    }
  };

  const handleDeleteChain = async (chain: IndustryChain) => {
    await deleteIndustryChain(stock.id, chain.id);
    setIndustryChains(prev => prev.filter(c => c.id !== chain.id));
    setPendingDeleteChain(null);
    if (viewingChain?.id === chain.id) setViewingChain(null);
  };

  // Overlay click / Escape steps back one level: form -> read -> list -> close.
  const handleBack = () => {
    if (chainFormMode !== 'none') {
      setChainFormMode('none');
      setEditingChain(null);
    } else if (viewingChain) {
      setViewingChain(null);
    } else {
      onClose();
      setPendingDeleteChain(null);
    }
  };

  useEscapeKey(handleBack, open);

  if (!open) return null;

  return (
    <div className={`modal-overlay ${styles.modalOverlay}`} onClick={handleBack}>
      <div className={styles.modal} onClick={e => e.stopPropagation()}>
        <div className={styles.modalHeader}>
          <span className={styles.modalTitle}>
            {chainFormMode === 'add'
              ? '新建业务线'
              : chainFormMode === 'edit'
                ? '编辑业务线'
                : chainFormMode === 'json-import'
                  ? 'JSON 批量导入'
                  : viewingChain
                    ? viewingChain.title
                    : '产业链管理'}
          </span>
          <div className={styles.modalHeaderActions}>
            {chainFormMode === 'none' && !viewingChain && (
              <>
                {industryChains.length > 0 && (
                  <button
                    className={`${styles.addBtn} ${styles.exportBtn}`}
                    onClick={handleExportChainsPdf}
                    title="导出 PDF"
                  >
                    ↓ 导出 PDF
                  </button>
                )}
                <button
                  className={styles.addBtn}
                  onClick={() => {
                    setChainFormMode('json-import');
                    setChainJsonText('');
                    setChainJsonError('');
                  }}
                >
                  JSON 导入
                </button>
                <button className={styles.addBtn} onClick={openAddChainForm}>
                  + 添加业务线
                </button>
              </>
            )}
            {viewingChain && chainFormMode === 'none' && (
              <button className={styles.itemBtn} onClick={() => openEditChainForm(viewingChain)}>
                编辑
              </button>
            )}
            {(chainFormMode === 'add' || chainFormMode === 'edit') && (
              <button
                className="confirm-btn"
                onClick={handleSaveChain}
                disabled={savingChain || !chainFormTitle.trim() || !chainFormContent.trim()}
              >
                {savingChain ? '保存中…' : '保存'}
              </button>
            )}
            {chainFormMode === 'json-import' && (
              <button
                className="confirm-btn"
                onClick={handleImportChainsJson}
                disabled={importingChains || !chainJsonText.trim()}
              >
                {importingChains ? '导入中…' : '确认导入'}
              </button>
            )}
            <button
              className={styles.modalClose}
              onClick={
                chainFormMode !== 'none'
                  ? () => {
                      setChainFormMode('none');
                      setEditingChain(null);
                    }
                  : viewingChain
                    ? () => setViewingChain(null)
                    : () => {
                        onClose();
                        setPendingDeleteChain(null);
                      }
              }
            >
              {chainFormMode !== 'none' || viewingChain ? '←' : '×'}
            </button>
          </div>
        </div>

        <div className={styles.modalBody}>
          {/* JSON Import form */}
          {chainFormMode === 'json-import' && (
            <div className={styles.form}>
              <div className={styles.jsonHint}>
                <span>
                  粘贴 JSON 数组，每项包含 <code>title</code> 和 <code>content</code> 字段：
                </span>
                <pre className={styles.jsonExample}>{`[
  {
    "title": "锂电池业务",
    "content": "上游：..."
  },
  {
    "title": "光伏业务",
    "content": "上游：..."
  }
]`}</pre>
              </div>
              <textarea
                className={`${styles.formContentTextarea} ${styles.jsonTextarea}`}
                placeholder="在此粘贴 JSON…"
                value={chainJsonText}
                onChange={e => {
                  setChainJsonText(e.target.value);
                  setChainJsonError('');
                }}
                rows={14}
                spellCheck={false}
                autoFocus
              />
              {chainJsonError && <div className={styles.jsonError}>{chainJsonError}</div>}
            </div>
          )}

          {/* Read view */}
          {viewingChain && chainFormMode === 'none' && (
            <MarkdownView
              className={`${styles.itemContent} ${styles.readView}`}
              markdown={autoFenceBoxArt(viewingChain.content)}
            />
          )}

          {/* Add / Edit form */}
          {(chainFormMode === 'add' || chainFormMode === 'edit') && (
            <div className={styles.form}>
              <input
                className={styles.formTitleInput}
                placeholder="业务线名称（如：锂电池业务、光伏业务）"
                value={chainFormTitle}
                onChange={e => setChainFormTitle(e.target.value)}
                autoFocus
              />
              <textarea
                className={styles.formContentTextarea}
                placeholder="产业链示意图（支持 Markdown + 文字图表）"
                value={chainFormContent}
                onChange={e => setChainFormContent(e.target.value)}
                rows={18}
                spellCheck={false}
              />
            </div>
          )}

          {/* List */}
          {chainFormMode === 'none' && !viewingChain && (
            <div className={styles.list}>
              {loadingChains ? (
                <div className={styles.listEmpty}>加载中…</div>
              ) : industryChains.length === 0 ? (
                <div className={styles.listEmpty}>
                  <span className={styles.emptyIcon}>◇</span>
                  <span>暂无产业链，点击「+ 添加业务线」开始整理</span>
                </div>
              ) : (
                industryChains.map(chain => (
                  <div key={chain.id} className={styles.item}>
                    <div className={styles.itemHeader}>
                      <button className={styles.itemToggle} onClick={() => setViewingChain(chain)}>
                        <span className={styles.itemTitle}>{chain.title}</span>
                        <span className={styles.itemArrow}>▶</span>
                      </button>
                      <div className={styles.itemActions}>
                        {pendingDeleteChain?.id === chain.id ? (
                          <>
                            <span className={styles.deleteConfirmText}>确认删除？</span>
                            <button
                              className={`${styles.itemBtn} ${styles.itemBtnDanger}`}
                              onClick={() => handleDeleteChain(chain)}
                            >
                              删除
                            </button>
                            <button className={styles.itemBtn} onClick={() => setPendingDeleteChain(null)}>
                              取消
                            </button>
                          </>
                        ) : (
                          <button
                            className={`${styles.itemBtn} ${styles.itemBtnDanger}`}
                            onClick={() => setPendingDeleteChain(chain)}
                          >
                            删除
                          </button>
                        )}
                      </div>
                    </div>
                  </div>
                ))
              )}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
