import { useState } from 'react';
import { getErrorMessage, getStock, updateStock, type Stock, type StockSummary } from '../../api';
import type { BasicInfoDraft } from '../../BasicInfoModal';
import { useToast } from '../../shared/ui/feedback/useFeedback';

export function draftFromStock(stock: StockSummary): BasicInfoDraft {
  return {
    name: stock.name,
    code: stock.code,
    market: stock.market || 'CN',
    recommender: stock.recommender || '',
  };
}

/** State + save handler for the "basic info" (name / code / market / recommender) dialog. */
export function useBasicInfoEditor(onSaved: (stock: Stock) => void) {
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [stock, setStock] = useState<StockSummary | null>(null);
  const [draft, setDraft] = useState<BasicInfoDraft>({ name: '', code: '', market: 'CN', recommender: '' });
  const [saving, setSaving] = useState(false);

  const start = (target: StockSummary) => {
    setStock(target);
    setDraft(draftFromStock(target));
    setOpen(true);
  };

  const cancel = () => {
    setOpen(false);
    setStock(null);
  };

  const save = async () => {
    if (!stock) return;
    setSaving(true);
    try {
      // The update endpoint replaces every editable field, but list rows are summaries without the
      // profile text, so load the full record first and send it back with the edited fields.
      const full: Partial<Stock> = (await getStock(stock.id)).data;
      delete full.categories;
      const res = await updateStock(stock.id, { ...full, ...draft });
      onSaved(res.data);
      setOpen(false);
      setStock(null);
    } catch (e) {
      toast.error(getErrorMessage(e, '保存基本信息失败'));
    } finally {
      setSaving(false);
    }
  };

  return {
    open: open && !!stock,
    draft,
    setDraft,
    saving,
    start,
    cancel,
    /** Overlay click only hides the dialog (matches the previous behaviour). */
    hide: () => setOpen(false),
    save,
  };
}
