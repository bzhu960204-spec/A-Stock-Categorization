// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, renderHook } from '@testing-library/react';
import type { Stock, StockSummary } from '../../api';

const getStock = vi.fn();
const updateStock = vi.fn();
vi.mock('../../api', () => ({
  getErrorMessage: () => 'error',
  getStock: (...args: unknown[]) => getStock(...args),
  updateStock: (...args: unknown[]) => updateStock(...args),
}));
vi.mock('../../shared/ui/feedback/useFeedback', () => ({ useToast: () => ({ error: vi.fn() }) }));

const { useBasicInfoEditor } = await import('./useBasicInfoEditor');

afterEach(() => {
  cleanup();
  getStock.mockReset();
  updateStock.mockReset();
});

describe('useBasicInfoEditor', () => {
  it('sends the full profile back with the edited fields (list rows carry no profile text)', async () => {
    const summary: StockSummary = {
      id: 7,
      code: '600519',
      name: '茅台',
      notes: null,
      market: 'CN',
      researchValue: 4,
      recommender: null,
      archived: false,
      archivedAt: null,
      categories: [{ id: 1, name: '白酒', color: '#f00', description: null }],
    };
    const full: Stock = {
      ...summary,
      business: '白酒',
      customers: null,
      competitors: null,
      strengths: null,
      structuralWeaknesses: null,
      future: null,
      strengthsWeaknessesLegacy: null,
      founderCeoHolding: null,
      industryPosition: '龙头',
    };
    getStock.mockResolvedValue({ data: { ...full } });
    updateStock.mockImplementation((_id: number, body: Partial<Stock>) =>
      Promise.resolve({ data: { ...full, ...body } }),
    );
    const onSaved = vi.fn();

    const { result } = renderHook(() => useBasicInfoEditor(onSaved));
    act(() => result.current.start(summary));
    act(() => result.current.setDraft(d => ({ ...d, name: '贵州茅台', recommender: '老王' })));
    await act(() => result.current.save());

    expect(getStock).toHaveBeenCalledWith(7);
    const [id, body] = updateStock.mock.calls[0];
    expect(id).toBe(7);
    expect(body).toMatchObject({
      name: '贵州茅台',
      recommender: '老王',
      business: '白酒',
      industryPosition: '龙头',
      researchValue: 4,
    });
    expect(body).not.toHaveProperty('categories');
    expect(onSaved).toHaveBeenCalledOnce();
  });
});
