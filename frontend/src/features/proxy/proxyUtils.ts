import type { ProxyAttempt, ProxyProbeResult, ProxySettings } from '../../api';

/** Routed source ids after applying the probe's advice: PROXY turns routing on, DIRECT off, UNREACHABLE leaves it as it was. */
export function applyRecommendations(routed: ReadonlySet<string>, results: ProxyProbeResult[]): Set<string> {
  const next = new Set(routed);
  for (const r of results) {
    if (r.recommendation === 'PROXY') next.add(r.id);
    else if (r.recommendation === 'DIRECT') next.delete(r.id);
  }
  return next;
}

export function attemptText(a: ProxyAttempt | null): string {
  if (!a) return '—';
  if (a.ok) return `✓ ${a.status} · ${a.millis}ms`;
  return `✗ ${a.status > 0 ? a.status : (a.error ?? '失败').split('：')[0]}`;
}

/** One-line summary for the settings panel. */
export function proxySummary(s: ProxySettings | null): string {
  if (!s) return '';
  const routed = s.targets.filter(t => t.viaProxy);
  if (!s.enabled || !s.address)
    return `未启用${routed.length > 0 ? `（已选 ${routed.length} 个数据源，启用后生效）` : ''}`;
  return `已启用 ${s.address} · ${routed.length > 0 ? routed.map(t => t.label).join('、') : '没有数据源'}走代理`;
}
