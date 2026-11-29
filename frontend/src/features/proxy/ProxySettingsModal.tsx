import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  getErrorMessage,
  getProxySettings,
  saveProxySettings,
  testProxy,
  type ProxyProbeResult,
  type ProxySettings,
  type ProxyTargetSetting,
} from '../../api';
import { useEscapeKey } from '../../useEscapeKey';
import { applyRecommendations, attemptText } from './proxyUtils';
import styles from './ProxySettings.module.css';

interface Props {
  onClose: () => void;
  /** Called with the saved settings so the caller can refresh its summary. */
  onSaved: (settings: ProxySettings) => void;
}

const ADVICE_TEXT: Record<ProxyProbeResult['recommendation'], string> = {
  DIRECT: '直连即可',
  PROXY: '建议走代理',
  UNREACHABLE: '都不通',
};

/** Per-data-source proxy routing: which external sources go through the HTTP proxy. Saved settings apply to the next request. */
export function ProxySettingsModal({ onClose, onSaved }: Props) {
  const [loaded, setLoaded] = useState<ProxySettings | null>(null);
  const [enabled, setEnabled] = useState(false);
  const [address, setAddress] = useState('');
  const [routed, setRouted] = useState<Set<string>>(new Set());
  const [results, setResults] = useState<Map<string, ProxyProbeResult> | null>(null);
  const [testing, setTesting] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  useEscapeKey(onClose);

  useEffect(() => {
    getProxySettings()
      .then(res => {
        setLoaded(res.data);
        setEnabled(res.data.enabled);
        setAddress(res.data.address || '127.0.0.1:7890');
        setRouted(new Set(res.data.targets.filter(t => t.viaProxy).map(t => t.id)));
      })
      .catch(err => setError(getErrorMessage(err, '无法读取代理设置，请检查后端是否运行')));
  }, []);

  const groups = useMemo(() => {
    const out = new Map<string, ProxyTargetSetting[]>();
    for (const t of loaded?.targets ?? []) out.set(t.group, [...(out.get(t.group) ?? []), t]);
    return [...out.entries()];
  }, [loaded]);

  const toggle = useCallback((id: string) => {
    setRouted(prev => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }, []);

  async function runTest() {
    setTesting(true);
    setError('');
    try {
      const res = await testProxy(address.trim());
      setResults(new Map(res.data.map(r => [r.id, r])));
    } catch (err) {
      setError(getErrorMessage(err, '连通性测试失败'));
    } finally {
      setTesting(false);
    }
  }

  async function save() {
    setSaving(true);
    setError('');
    try {
      const res = await saveProxySettings({ enabled, address: address.trim(), proxiedSources: [...routed] });
      onSaved(res.data);
      onClose();
    } catch (err) {
      setError(getErrorMessage(err, '保存失败'));
    } finally {
      setSaving(false);
    }
  }

  const adviceCount = results ? [...results.values()].filter(r => r.recommendation !== 'UNREACHABLE').length : 0;

  return (
    <div className="modal-overlay" onClick={onClose}>
      <div
        className={`glass-modal ${styles.modal}`}
        onClick={e => e.stopPropagation()}
        role="dialog"
        aria-label="网络代理设置"
      >
        <h2>网络代理</h2>
        <div className={styles.body}>
          <p className={styles.note}>
            勾选的数据源经 HTTP 代理访问，其余直连。保存后立即生效，不需要重启后端。 未启用代理时全部直连；已启用但 VPN
            没开时，勾选的数据源会同步失败，其它数据源不受影响。
          </p>

          <div className={styles.controls}>
            <label className={styles.toggle}>
              <input type="checkbox" checked={enabled} onChange={e => setEnabled(e.target.checked)} />
              启用代理
            </label>
            <input
              className={styles.address}
              value={address}
              onChange={e => setAddress(e.target.value)}
              placeholder="127.0.0.1:7890"
              spellCheck={false}
              aria-label="代理地址"
            />
            <button className="cancel-btn" onClick={runTest} disabled={testing || !loaded}>
              {testing ? '测试中…（约 10 秒）' : '测试连通性'}
            </button>
            {results && adviceCount > 0 && (
              <button
                className="cancel-btn"
                onClick={() => setRouted(prev => applyRecommendations(prev, [...results.values()]))}
                title="建议走代理的勾选、直连可用的取消勾选；都不通的保持不变"
              >
                按测试结果勾选
              </button>
            )}
            {loaded?.source === 'ENVIRONMENT' && (
              <span className={styles.muted}>当前地址来自 .env（MARKET_VALUATION_PROXY），保存后改用此处的设置</span>
            )}
          </div>

          {error && <div className={styles.warn}>{error}</div>}
          {!loaded && !error && <div className={styles.muted}>加载中…</div>}

          {loaded && (
            <div className={styles.tableWrap}>
              <table className={styles.table}>
                <thead>
                  <tr>
                    <th>数据源</th>
                    <th>域名</th>
                    <th className={styles.center}>走代理</th>
                    <th>直连</th>
                    <th>经代理</th>
                    <th>建议</th>
                  </tr>
                </thead>
                <tbody>
                  {groups.map(([group, targets]) => (
                    <GroupRows
                      key={group}
                      group={group}
                      targets={targets}
                      routed={routed}
                      results={results}
                      onToggle={toggle}
                    />
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
        <div className="modal-actions">
          <span className={styles.actionsLeft}>
            <span className={styles.muted}>
              已勾选 {routed.size} 个数据源{enabled ? '' : '（代理未启用）'}
            </span>
          </span>
          <button className="cancel-btn" onClick={onClose}>
            取消
          </button>
          <button className="confirm-btn" onClick={save} disabled={saving || !loaded}>
            {saving ? '保存中…' : '保存'}
          </button>
        </div>
      </div>
    </div>
  );
}

function GroupRows({
  group,
  targets,
  routed,
  results,
  onToggle,
}: {
  group: string;
  targets: ProxyTargetSetting[];
  routed: Set<string>;
  results: Map<string, ProxyProbeResult> | null;
  onToggle: (id: string) => void;
}) {
  return (
    <>
      <tr className={styles.groupRow}>
        <td colSpan={6}>{group}</td>
      </tr>
      {targets.map(t => {
        const r = results?.get(t.id);
        return (
          <tr key={t.id}>
            <td>{t.label}</td>
            <td className={styles.hosts}>{t.hosts.join(', ')}</td>
            <td className={styles.center}>
              <input
                type="checkbox"
                checked={routed.has(t.id)}
                onChange={() => onToggle(t.id)}
                aria-label={`${t.label} 走代理`}
              />
            </td>
            <td className={styles.attempt} data-ok={r ? r.direct.ok : undefined} title={r?.direct.error ?? undefined}>
              {r ? attemptText(r.direct) : ''}
            </td>
            <td
              className={styles.attempt}
              data-ok={r?.proxy ? r.proxy.ok : undefined}
              title={r?.proxy?.error ?? undefined}
            >
              {r ? attemptText(r.proxy) : ''}
            </td>
            <td className={styles.advice} data-kind={r?.recommendation}>
              {r ? ADVICE_TEXT[r.recommendation] : ''}
            </td>
          </tr>
        );
      })}
    </>
  );
}
