import { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { MarkdownView } from './shared/MarkdownView';
import { MarkdownEditor } from './MarkdownEditor';
import { IndustryChainModal } from './IndustryChainModal';
import { useEscapeKey } from './useEscapeKey';
import { getErrorMessage, updateStock, type Stock, type StockSummary } from './api';
import { useToast } from './shared/ui/feedback/useFeedback';
import { useStockDetail } from './features/stocks/useStockData';
import { stockDetailKey } from './features/stocks/stockQueries';
import styles from './features/stocks/Profile.module.css';
import shared from './features/stocks/StocksShared.module.css';

interface ProfileModalProps {
  /** List row; the full profile is loaded when the modal opens. */
  stock: StockSummary;
  onClose: () => void;
  onSaved: (updated: Stock) => void;
}

type ProfileDraft = {
  notes: string;
  business: string;
  customers: string;
  competitors: string;
  strengths: string;
  structuralWeaknesses: string;
  future: string;
  founderCeoHolding: string;
  industryPosition: string;
};

function draftFromStock(stock: Stock): ProfileDraft {
  return {
    notes: stock.notes || '',
    business: stock.business || '',
    customers: stock.customers || '',
    competitors: stock.competitors || '',
    strengths: stock.strengths || stock.strengthsWeaknessesLegacy || '',
    structuralWeaknesses: stock.structuralWeaknesses || '',
    future: stock.future || '',
    founderCeoHolding: stock.founderCeoHolding || '',
    industryPosition: stock.industryPosition || '',
  };
}

function ProfileHeaderInfo({ stock }: { stock: StockSummary }) {
  return (
    <div className={styles.headerLeft}>
      <span className={styles.headerCode}>{stock.code}</span>
      <span className={styles.headerName}>{stock.name}</span>
      <span className={`${shared.marketBadge} market-badge-${(stock.market || 'CN').toLowerCase()}`}>
        {stock.market || 'CN'}
      </span>
      <span className={styles.headerTag}>公司档案</span>
    </div>
  );
}

export function ProfileModal({ stock, onClose, onSaved }: ProfileModalProps) {
  const queryClient = useQueryClient();
  const { stock: detail, error } = useStockDetail(stock.id);
  if (!detail) return <ProfileLoading stock={stock} error={error} onClose={onClose} />;
  return (
    <ProfileEditor
      stock={detail}
      onClose={onClose}
      onSaved={updated => {
        queryClient.setQueryData(stockDetailKey(updated.id), updated);
        onSaved(updated);
      }}
    />
  );
}

function ProfileLoading({ stock, error, onClose }: { stock: StockSummary; error: unknown; onClose: () => void }) {
  useEscapeKey(onClose);
  return (
    <div className="modal-overlay" onClick={onClose}>
      <div className={`glass-modal ${styles.modal}`} onClick={e => e.stopPropagation()}>
        <div className={styles.header}>
          <ProfileHeaderInfo stock={stock} />
          <div className={styles.headerRight}>
            <button className={shared.profileHeaderClose} onClick={onClose}>
              ×
            </button>
          </div>
        </div>
        <div className={styles.body}>
          <div className={styles.content}>
            <div className={styles.sectionView}>
              <div className={shared.profileSectionEmpty}>
                {error ? getErrorMessage(error, '加载公司档案失败') : '加载中…'}
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

function ProfileEditor({
  stock,
  onClose,
  onSaved,
}: {
  stock: Stock;
  onClose: () => void;
  onSaved: (updated: Stock) => void;
}) {
  const toast = useToast();
  const [profileMode, setProfileMode] = useState<'read' | 'edit'>('read');
  const [profileActiveSection, setProfileActiveSection] = useState('business');
  const [savingProfile, setSavingProfile] = useState(false);
  const [showJsonImport, setShowJsonImport] = useState(false);
  const [jsonImportText, setJsonImportText] = useState('');
  const [jsonImportError, setJsonImportError] = useState('');
  const [showIndustryChainModal, setShowIndustryChainModal] = useState(false);
  const [profileDraft, setProfileDraft] = useState<ProfileDraft>(() => draftFromStock(stock));

  // Reset editor state whenever a different stock is opened (adjusting state during render).
  const [prevStock, setPrevStock] = useState(stock);
  if (stock !== prevStock) {
    setPrevStock(stock);
    setProfileMode('read');
    setProfileActiveSection('business');
    setShowJsonImport(false);
    setJsonImportText('');
    setJsonImportError('');
    setProfileDraft(draftFromStock(stock));
  }

  // Escape: close JSON overlay first, else close the modal (read mode only). Inactive while the
  // nested industry-chain modal is open (it handles its own Escape).
  useEscapeKey(() => {
    if (showJsonImport) {
      setShowJsonImport(false);
      return;
    }
    if (profileMode === 'read') onClose();
  }, !showIndustryChainModal);

  const profileSections = [
    {
      key: 'business',
      title: '业务',
      placeholder: '记录公司主营业务、业务结构、业务变化...',
      value: profileDraft.business,
    },
    {
      key: 'customers',
      title: '客户',
      placeholder: '记录核心客户、集中度、议价能力...',
      value: profileDraft.customers,
    },
    {
      key: 'industryPosition',
      title: '行业地位',
      placeholder: '记录公司在行业中的排名、各业务市占率、竞争格局地位...',
      value: profileDraft.industryPosition,
    },
    {
      key: 'competitors',
      title: '竞争对手',
      placeholder: '记录主要竞争对手、市场格局...',
      value: profileDraft.competitors,
    },
    {
      key: 'strengths',
      title: '竞争优势',
      placeholder: '记录护城河、成本优势、渠道能力、品牌与生态壁垒...',
      value: profileDraft.strengths,
    },
    {
      key: 'structuralWeaknesses',
      title: '结构性弱点',
      placeholder: '记录商业模式或行业位置中的长期弱点、脆弱点...',
      value: profileDraft.structuralWeaknesses,
    },
    {
      key: 'founderCeoHolding',
      title: '创始人/CEO持股',
      placeholder: '记录创始人/CEO 控制权与持股结构...',
      value: profileDraft.founderCeoHolding,
    },
    {
      key: 'future',
      title: '面向未来',
      placeholder: '记录公司顺应未来变化在做什么，例如 AI、出海、技术路线...',
      value: profileDraft.future,
    },
    { key: 'notes', title: '补充备注', placeholder: '其它补充信息...', value: profileDraft.notes },
  ];

  const applyJsonToProfileDraft = () => {
    try {
      const parsed = JSON.parse(jsonImportText || '{}');
      const source =
        parsed?.companyProfile && typeof parsed.companyProfile === 'object' ? parsed.companyProfile : parsed;

      const formatImportedText = (value: string) =>
        value
          .replace(/([;；。])\s*/g, '$1\n\n')
          .replace(/\n{3,}/g, '\n\n')
          .trim();

      const pick = (...keys: string[]) => {
        for (const key of keys) {
          const value = source?.[key];
          if (typeof value === 'string') return formatImportedText(value);
        }
        return '';
      };

      setProfileDraft(prev => ({
        ...prev,
        business: pick('business', '业务') || prev.business,
        customers: pick('customers', '客户') || prev.customers,
        competitors: pick('competitors', '竞争对手') || prev.competitors,
        industryPosition: pick('industryPosition', '行业地位') || prev.industryPosition,
        strengths: pick('strengths', '竞争优势') || prev.strengths,
        structuralWeaknesses: pick('structuralWeaknesses', '结构性弱点') || prev.structuralWeaknesses,
        future: pick('future', '面向未来') || prev.future,
        founderCeoHolding: pick('founderCeoHolding', '创始人CEO及持股') || prev.founderCeoHolding,
        notes: pick('notes', '补充备注', '备注') || prev.notes,
      }));

      setJsonImportError('');
      setShowJsonImport(false);
      setJsonImportText('');
    } catch {
      setJsonImportError('JSON 解析失败，请检查格式。');
    }
  };

  const handleSaveProfile = async () => {
    setSavingProfile(true);
    try {
      const res = await updateStock(stock.id, {
        code: stock.code,
        name: stock.name,
        market: stock.market,
        // The update endpoint replaces every editable field, so carry over the ones this form doesn't edit.
        recommender: stock.recommender,
        researchValue: stock.researchValue,
        ...profileDraft,
      });
      onSaved(res.data);
      setProfileMode('read');
      setProfileDraft(draftFromStock(res.data));
    } catch (e) {
      toast.error(getErrorMessage(e, '保存公司档案失败，请重试'));
    } finally {
      setSavingProfile(false);
    }
  };

  const handleCancelEdit = () => {
    setProfileMode('read');
    setProfileDraft(draftFromStock(stock));
  };

  return (
    <div
      className="modal-overlay"
      onClick={() => {
        if (profileMode === 'edit') return;
        onClose();
      }}
    >
      <div className={`glass-modal ${styles.modal}`} onClick={e => e.stopPropagation()}>
        {/* Header */}
        <div className={styles.header}>
          <ProfileHeaderInfo stock={stock} />
          <div className={styles.headerRight}>
            {profileMode === 'read' ? (
              <button className={styles.headerBtn} onClick={() => setProfileMode('edit')}>
                编辑
              </button>
            ) : (
              <>
                <button
                  className={`${styles.headerBtn} ${styles.secondary}`}
                  onClick={() => {
                    setShowJsonImport(true);
                    setJsonImportError('');
                  }}
                >
                  JSON 导入
                </button>
                <button className={styles.headerBtn} onClick={handleSaveProfile} disabled={savingProfile}>
                  {savingProfile ? '保存中...' : '保存'}
                </button>
                <button className={`${styles.headerBtn} ${styles.ghost}`} onClick={handleCancelEdit}>
                  取消
                </button>
              </>
            )}
            <button className={shared.profileHeaderClose} onClick={onClose}>
              ×
            </button>
          </div>
        </div>

        {/* Two-panel body */}
        <div className={styles.body}>
          {/* Section nav */}
          <nav className={styles.nav}>
            {profileSections.map(section => {
              const filled = !!section.value?.trim();
              return (
                <button
                  key={section.key}
                  className={`${styles.navItem} ${profileActiveSection === section.key ? 'active' : ''}`}
                  onClick={() => setProfileActiveSection(section.key)}
                >
                  <span className={`${styles.navDot} ${filled ? 'filled' : ''}`} />
                  <span className={styles.navLabel}>{section.title}</span>
                </button>
              );
            })}
          </nav>

          {/* Content area */}
          <div className={styles.content}>
            {profileSections.map(section => {
              if (section.key !== profileActiveSection) return null;
              return (
                <div key={section.key} className={styles.sectionView}>
                  <div className={styles.sectionHeading}>
                    <h3>{section.title}</h3>
                    <div className={styles.sectionHeadingActions}>
                      {section.key === 'business' && profileMode === 'read' && (
                        <button className={styles.sectionChainBtn} onClick={() => setShowIndustryChainModal(true)}>
                          产业链
                        </button>
                      )}
                      {profileMode === 'read' && (
                        <button className={styles.sectionEditBtn} onClick={() => setProfileMode('edit')}>
                          编辑
                        </button>
                      )}
                    </div>
                  </div>

                  {profileMode === 'read' ? (
                    <div className={styles.sectionRead}>
                      {section.value?.trim() ? (
                        <MarkdownView className={shared.docMarkdownBody} markdown={section.value} />
                      ) : (
                        <div className={shared.profileSectionEmpty}>
                          <span className={styles.emptyIcon}>○</span>
                          <span>暂无内容，点击「编辑」填写</span>
                        </div>
                      )}
                    </div>
                  ) : (
                    <MarkdownEditor
                      value={profileDraft[section.key as keyof ProfileDraft]}
                      onChange={val => setProfileDraft(prev => ({ ...prev, [section.key]: val }))}
                      placeholder={section.placeholder}
                    />
                  )}
                </div>
              );
            })}
          </div>
        </div>
      </div>

      {/* JSON Import overlay */}
      {showJsonImport && profileMode === 'edit' && (
        <div className={`modal-overlay ${styles.jsonImportModalOverlay}`} onClick={() => setShowJsonImport(false)}>
          <div className={`glass-modal ${styles.jsonImportModal}`} onClick={e => e.stopPropagation()}>
            <h2>JSON 导入</h2>
            <div className={styles.jsonImportPanel}>
              <label className={styles.jsonImportLabel}>粘贴 JSON 后导入</label>
              <textarea
                className={styles.jsonImportTextarea}
                value={jsonImportText}
                onChange={e => setJsonImportText(e.target.value)}
                placeholder='例如: {"business":"...","customers":"...","competitors":"...","strengths":"...","structuralWeaknesses":"...","future":"...","founderCeoHolding":"...","notes":"..."}'
              />
              {jsonImportError && <p className={styles.jsonImportError}>{jsonImportError}</p>}
              <div className={styles.jsonImportActions}>
                <button className="cancel-btn" onClick={() => setShowJsonImport(false)}>
                  取消
                </button>
                <button className="confirm-btn" onClick={applyJsonToProfileDraft}>
                  导入并覆盖对应字段
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Industry Chain Modal */}
      <IndustryChainModal
        stock={stock}
        open={showIndustryChainModal}
        onClose={() => setShowIndustryChainModal(false)}
      />
    </div>
  );
}
