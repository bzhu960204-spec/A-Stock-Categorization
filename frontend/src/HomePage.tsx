import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { ThemePicker } from './ThemePicker';
import { modulePath, type ModuleId } from './app/modules';
import { MODULE_GROUPS } from './app/moduleCatalog';
import { openGlobalSearch } from './features/search/searchUtils';
import {
  DATA_EXPORT_URL,
  getConfig,
  getProxySettings,
  saveConfig,
  type AppConfig,
  type KeySource,
  type ProxySettings,
} from './api';
import { ProxySettingsModal } from './features/proxy/ProxySettingsModal';
import { proxySummary } from './features/proxy/proxyUtils';
import { useQeUnreadAlerts, useQeUnreadCount } from './features/liquidity/liquidityQueries';
import { useMvUnreadAlerts, useMvUnreadCount } from './features/market-valuation/mvQueries';
import { RemindersCard } from './features/reminders/RemindersCard';
import styles from './Home.module.css';

interface HomePageProps {
  onSelectModule: (id: ModuleId) => void;
}

const LIQUIDITY_ALERTS_PATH = `${modulePath('liquidity')}?tab=qe&view=alerts`;
const MV_ALERTS_PATH = `${modulePath('market-valuation')}?drawer=settings`;

export default function HomePage({ onSelectModule }: HomePageProps) {
  const navigate = useNavigate();
  const [showSettings, setShowSettings] = useState(false);
  const [apiKey, setApiKey] = useState('');
  const [fredKey, setFredKey] = useState('');
  const [apiKeyStatus, setApiKeyStatus] = useState<AppConfig | null>(null);
  const [apiKeySaving, setApiKeySaving] = useState(false);
  const [apiKeySaved, setApiKeySaved] = useState(false);
  const [apiKeyError, setApiKeyError] = useState('');
  const [showProxy, setShowProxy] = useState(false);
  const [proxyStatus, setProxyStatus] = useState<ProxySettings | null>(null);
  const settingsRef = useRef<HTMLDivElement>(null);
  // A failed request just means no badge.
  const unreadAlerts = useQeUnreadCount().data ?? 0;
  const unreadList = useQeUnreadAlerts(unreadAlerts > 0).data ?? [];
  // Red only when the stage itself moved; likelihood / text hits are informational.
  const badgeSeverity = unreadList.some(a => a.alertType === 'STAGE_CHANGE') ? 'stage' : 'info';
  const badgeTitle =
    unreadList.length > 0
      ? `${unreadAlerts} 条未读放水雷达提醒，最新：${unreadList[0].title}`
      : `${unreadAlerts} 条未读放水雷达提醒`;
  const mvUnread = useMvUnreadCount().data ?? 0;
  const mvLatest = useMvUnreadAlerts(mvUnread > 0).data?.[0];
  const mvBadgeTitle = `${mvUnread} 条未读估值提醒${mvLatest ? `，最新：${mvLatest.title}` : ''}`;

  const loadConfig = useCallback(() => {
    getConfig()
      .then(res => setApiKeyStatus(res.data))
      .catch(() => {});
    getProxySettings()
      .then(res => setProxyStatus(res.data))
      .catch(() => {});
  }, []);

  useEffect(() => {
    if (!showSettings) return;
    loadConfig();
  }, [showSettings, loadConfig]);

  // Close settings panel when clicking outside
  useEffect(() => {
    if (!showSettings) return;
    const handler = (e: MouseEvent) => {
      if (settingsRef.current && !settingsRef.current.contains(e.target as Node)) {
        setShowSettings(false);
      }
    };
    document.addEventListener('mousedown', handler);
    return () => document.removeEventListener('mousedown', handler);
  }, [showSettings]);

  // A key that is left out stays untouched; an empty value clears the key saved from the UI (falls back to .env).
  const persistApiKeys = async (payload: { twelvedataApiKey?: string; fredApiKey?: string }) => {
    setApiKeySaving(true);
    setApiKeyError('');
    setApiKeySaved(false);
    try {
      await saveConfig(payload);
      if (payload.twelvedataApiKey !== undefined) setApiKey('');
      if (payload.fredApiKey !== undefined) setFredKey('');
      setApiKeySaved(true);
      setTimeout(() => setApiKeySaved(false), 2500);
      loadConfig();
    } catch {
      setApiKeyError('保存失败，请检查后端是否运行');
    } finally {
      setApiKeySaving(false);
    }
  };

  const handleSaveSettings = () =>
    persistApiKeys({
      ...(apiKey.trim() ? { twelvedataApiKey: apiKey.trim() } : {}),
      ...(fredKey.trim() ? { fredApiKey: fredKey.trim() } : {}),
    });

  const keyStatusText = (configured: boolean | undefined, masked: string | undefined, source: KeySource | undefined) =>
    configured === undefined
      ? ''
      : configured
        ? `当前：${masked}（${source === 'DATABASE' ? '界面保存' : '.env / 环境变量'}）`
        : '当前：未配置';
  const apiKeyStatusText = keyStatusText(
    apiKeyStatus?.twelvedataApiKeyConfigured,
    apiKeyStatus?.twelvedataApiKeyMasked,
    apiKeyStatus?.twelvedataApiKeySource,
  );
  const fredKeyStatusText = keyStatusText(
    apiKeyStatus?.fredApiKeyConfigured,
    apiKeyStatus?.fredApiKeyMasked,
    apiKeyStatus?.fredApiKeySource,
  );

  return (
    <div className="app-container">
      <header className="glass-header">
        <div className="header-left">
          <h1 className="app-title">Stock Card</h1>
        </div>
        <div className="header-right">
          <button className="icon-btn" title="搜索（Ctrl+K）" aria-label="搜索" onClick={openGlobalSearch}>
            🔍
          </button>
          <button
            className={`icon-btn${showSettings ? ' active' : ''}`}
            title="设置"
            onClick={() => setShowSettings(v => !v)}
          >
            ⚙
          </button>
          <ThemePicker />
        </div>
      </header>

      {showSettings && (
        <div className={styles.settingsPanel} ref={settingsRef}>
          <div className={styles.settingsTitle}>API 配置</div>
          <div className={styles.settingsRow}>
            <label className={styles.settingsLabel}>Twelve Data API Key</label>
            <div className={styles.settingsInputRow}>
              <input
                className={styles.settingsInput}
                type="password"
                autoComplete="off"
                value={apiKey}
                onChange={e => {
                  setApiKey(e.target.value);
                  setApiKeySaved(false);
                  setApiKeyError('');
                }}
                placeholder={
                  apiKeyStatus?.twelvedataApiKeyConfigured ? '输入新 Key 以替换当前值' : '输入你的 Twelve Data API Key'
                }
                spellCheck={false}
              />
            </div>
            {apiKeyStatusText && <span className={styles.settingsHint}>{apiKeyStatusText}</span>}
            <span className={styles.settingsHint}>
              用于美股/港股/全球股票搜索。申请地址：
              <a href="https://twelvedata.com" target="_blank" rel="noreferrer">
                twelvedata.com
              </a>
            </span>
          </div>
          <div className={styles.settingsRow}>
            <label className={styles.settingsLabel}>FRED API Key</label>
            <div className={styles.settingsInputRow}>
              <input
                className={styles.settingsInput}
                type="password"
                autoComplete="off"
                value={fredKey}
                onChange={e => {
                  setFredKey(e.target.value);
                  setApiKeySaved(false);
                  setApiKeyError('');
                }}
                placeholder={apiKeyStatus?.fredApiKeyConfigured ? '输入新 Key 以替换当前值' : '输入你的 FRED API Key'}
                spellCheck={false}
              />
            </div>
            {fredKeyStatusText && <span className={styles.settingsHint}>{fredKeyStatusText}</span>}
            <span className={styles.settingsHint}>
              用于美元流动性监测（IORB、准备金、银行总资产等）与美股估值监测（GDP、实际利率等）。免费申请：
              <a href="https://fredaccount.stlouisfed.org/apikeys" target="_blank" rel="noreferrer">
                fredaccount.stlouisfed.org
              </a>
            </span>
          </div>
          <div className={styles.settingsRow}>
            <button
              className="confirm-btn"
              onClick={handleSaveSettings}
              disabled={apiKeySaving || (!apiKey.trim() && !fredKey.trim())}
            >
              {apiKeySaving ? '保存中…' : '保存全部'}
            </button>
            {apiKeyStatus?.twelvedataApiKeySource === 'DATABASE' && (
              <button
                className="cancel-btn"
                onClick={() => persistApiKeys({ twelvedataApiKey: '' })}
                disabled={apiKeySaving}
                title="删除界面保存的 Key，改用 .env 中的配置"
              >
                清除 Twelve Data
              </button>
            )}
            {apiKeyStatus?.fredApiKeySource === 'DATABASE' && (
              <button
                className="cancel-btn"
                onClick={() => persistApiKeys({ fredApiKey: '' })}
                disabled={apiKeySaving}
                title="删除界面保存的 Key，改用 .env 中的配置"
              >
                清除 FRED
              </button>
            )}
            {apiKeySaved && <span className={styles.settingsOk}>✓ 已保存</span>}
            {apiKeyError && <span className={styles.settingsErr}>{apiKeyError}</span>}
          </div>
          <div className={styles.settingsTitle}>网络代理</div>
          <div className={styles.settingsRow}>
            {proxyStatus && <span className={styles.settingsHint}>{proxySummary(proxyStatus)}</span>}
            <span className={styles.settingsHint}>
              按数据源选择哪些经代理访问（如 Yahoo 在国内直连会被拒），保存后立即生效。
            </span>
            <div>
              <button
                className="cancel-btn"
                onClick={() => {
                  setShowSettings(false);
                  setShowProxy(true);
                }}
              >
                代理设置…
              </button>
            </div>
          </div>
          <div className={styles.settingsTitle}>数据</div>
          <div className={styles.settingsRow}>
            <span className={styles.settingsHint}>
              导出你录入的全部内容：每张表一个 JSON、Idea 附件、编辑器图片，以及便于阅读的 Markdown / HTML 副本。
              不含可重新同步的行情数据，也不含 API Key。导出不能代替自动备份（恢复请用 restore-db.cmd）。
            </span>
            <div>
              <a className="cancel-btn" href={DATA_EXPORT_URL} download>
                导出全部数据
              </a>
            </div>
          </div>
        </div>
      )}

      {showProxy && <ProxySettingsModal onClose={() => setShowProxy(false)} onSaved={setProxyStatus} />}

      <main className={styles.main}>
        <div className={styles.nav}>
          <RemindersCard />
          {MODULE_GROUPS.map(group => (
            <div key={group.groupLabelEn} className={styles.navGroup}>
              <div className={styles.navGroupHeader}>
                <span className={styles.navGroupLabelEn}>{group.groupLabelEn}</span>
                <span className={styles.navGroupLabel}>{group.groupLabel}</span>
                <div className={styles.navGroupLine} />
              </div>
              <div className={styles.navRows}>
                {group.modules.map(mod => (
                  <button key={mod.id} className={styles.navRow} onClick={() => onSelectModule(mod.id)}>
                    <span className={styles.navIcon}>
                      {mod.icon}
                      {mod.id === 'liquidity' && unreadAlerts > 0 && (
                        // The badge is a shortcut straight to the radar's alert list; clicking the row opens the overview.
                        <span
                          className={styles.navBadge}
                          data-severity={badgeSeverity}
                          title={`${badgeTitle}（点击查看提醒）`}
                          onClick={e => {
                            e.stopPropagation();
                            navigate(LIQUIDITY_ALERTS_PATH);
                          }}
                        >
                          {unreadAlerts > 99 ? '99+' : unreadAlerts}
                        </span>
                      )}
                      {mod.id === 'market-valuation' && mvUnread > 0 && (
                        <span
                          className={styles.navBadge}
                          data-severity="stage"
                          title={`${mvBadgeTitle}（点击查看提醒）`}
                          onClick={e => {
                            e.stopPropagation();
                            navigate(MV_ALERTS_PATH);
                          }}
                        >
                          {mvUnread > 99 ? '99+' : mvUnread}
                        </span>
                      )}
                    </span>
                    <span className={styles.navLabel}>{mod.label}</span>
                    <span className={styles.navLabelEn}>{mod.labelEn}</span>
                    <span className={styles.navDesc}>{mod.description}</span>
                    <span className={styles.navArrow}>→</span>
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>
      </main>
    </div>
  );
}
