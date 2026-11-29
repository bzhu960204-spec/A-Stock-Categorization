import { describe, expect, it } from 'vitest';
import { affectsSeries } from './queryInvalidation';

const q = (...queryKey: unknown[]) => ({ queryKey });

describe('affectsSeries', () => {
  const segments = ['dashboard', 'freshness'];

  it('hits the series own observations, /series queries containing it, and the listed segments', () => {
    expect(affectsSeries(q('liquidity', 'observations', 'CDS_ORCL_5Y'), 'liquidity', 'CDS_ORCL_5Y', segments)).toBe(
      true,
    );
    expect(
      affectsSeries(
        q('liquidity', 'series', ['SOFR', 'CDS_ORCL_5Y'], '2025-01-01', '2026-11-28'),
        'liquidity',
        'CDS_ORCL_5Y',
        segments,
      ),
    ).toBe(true);
    expect(affectsSeries(q('liquidity', 'dashboard'), 'liquidity', 'CDS_ORCL_5Y', segments)).toBe(true);
  });

  it('leaves unrelated series, other segments and the other module alone', () => {
    expect(affectsSeries(q('liquidity', 'observations', 'M_OTHER'), 'liquidity', 'CDS_ORCL_5Y', segments)).toBe(false);
    expect(
      affectsSeries(
        q('liquidity', 'series', ['SOFR'], '2025-01-01', '2026-11-28'),
        'liquidity',
        'CDS_ORCL_5Y',
        segments,
      ),
    ).toBe(false);
    expect(affectsSeries(q('liquidity', 'qe', 'radar'), 'liquidity', 'CDS_ORCL_5Y', segments)).toBe(false);
    expect(affectsSeries(q('market-valuation', 'dashboard', '20Y'), 'liquidity', 'CDS_ORCL_5Y', segments)).toBe(false);
  });
});
