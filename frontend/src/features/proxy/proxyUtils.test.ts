import { describe, expect, it } from 'vitest';
import type { ProxyProbeResult, ProxySettings } from '../../api';
import { applyRecommendations, attemptText, proxySummary } from './proxyUtils';

const attempt = (ok: boolean, status: number, error: string | null = null) => ({ ok, status, error, millis: 120 });
const result = (id: string, recommendation: ProxyProbeResult['recommendation']): ProxyProbeResult => ({
  id,
  label: id,
  direct: attempt(false, 403),
  proxy: attempt(true, 200),
  recommendation,
});

describe('applyRecommendations', () => {
  it('routes PROXY sources, unroutes DIRECT ones and leaves unreachable ones alone', () => {
    const next = applyRecommendations(new Set(['FRED', 'MULTPL']), [
      result('YAHOO', 'PROXY'),
      result('FRED', 'DIRECT'),
      result('MULTPL', 'UNREACHABLE'),
    ]);
    expect([...next].sort()).toEqual(['MULTPL', 'YAHOO']);
  });
});

describe('attemptText', () => {
  it('shows the status and latency, or the short reason when there was no response', () => {
    expect(attemptText(attempt(true, 200))).toBe('✓ 200 · 120ms');
    expect(attemptText(attempt(false, 403, 'HTTP 403'))).toBe('✗ 403');
    expect(attemptText(attempt(false, 0, 'TLS 握手失败：Remote host terminated'))).toBe('✗ TLS 握手失败');
    expect(attemptText(null)).toBe('—');
  });
});

describe('proxySummary', () => {
  const settings = (enabled: boolean, routed: string[]): ProxySettings => ({
    enabled,
    address: '127.0.0.1:7890',
    source: 'DATABASE',
    targets: ['Yahoo 行情', 'FRED'].map(label => ({
      id: label,
      label,
      group: 'g',
      hosts: [],
      viaProxy: routed.includes(label),
    })),
  });

  it('names the routed sources when the proxy is on', () => {
    expect(proxySummary(settings(true, ['Yahoo 行情']))).toBe('已启用 127.0.0.1:7890 · Yahoo 行情走代理');
    expect(proxySummary(settings(false, ['Yahoo 行情']))).toBe('未启用（已选 1 个数据源，启用后生效）');
  });
});
