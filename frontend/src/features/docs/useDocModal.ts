import { useCallback, useRef, useState } from 'react';
import type { DocItem } from './docQueries';

/** Every editable document has at least a title and a rich-text body. */
export interface EditableForm {
  title: string;
  content: string;
}

interface FormConfig<T, F extends EditableForm> {
  empty: F;
  fromItem: (item: T) => F;
}

/**
 * Read / edit modal state for a document whose edit form has shape `F`.
 * `item` is null while creating a new document. (The read view closes itself
 * on Esc; the edit view deliberately doesn't, so a stray keypress never
 * discards edits.) `config` is only read inside handlers, so it needn't be stable.
 */
export function useEditableModal<T extends { id: number }, F extends EditableForm>(config: FormConfig<T, F>) {
  const [open, setOpen] = useState(false);
  const [mode, setMode] = useState<'read' | 'edit'>('read');
  const [item, setItem] = useState<T | null>(null);
  const [form, setForm] = useState<F>(config.empty);
  // The editor reports every keystroke; the ref lets save() read the latest body without waiting for a render.
  const contentRef = useRef('');
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState('');

  const close = useCallback(() => {
    setOpen(false);
    setItem(null);
    setSaveError('');
  }, []);

  const startEditing = (next: F) => {
    setForm(next);
    contentRef.current = next.content;
    setSaveError('');
    setMode('edit');
  };

  const openRead = (doc: T) => {
    setItem(doc);
    setMode('read');
    setOpen(true);
  };

  const openNew = (defaults: Partial<F> = {}) => {
    setItem(null);
    startEditing({ ...config.empty, ...defaults });
    setOpen(true);
  };

  /** Switches the open read view to editing, or opens `doc` straight in edit mode. */
  const editItem = (doc: T) => {
    setItem(doc);
    startEditing(config.fromItem(doc));
    setOpen(true);
  };

  const cancelEdit = () => {
    if (item) setMode('read');
    else close();
  };

  const setField = <K extends keyof F>(key: K, value: F[K]) => {
    setForm(prev => ({ ...prev, [key]: value }));
    if (key === 'title' && saveError) setSaveError('');
  };

  const setContent = (html: string) => {
    contentRef.current = html;
    setField('content', html as F['content']);
  };

  /** Replaces the shown document when it was updated elsewhere (e.g. rated from the list). */
  const syncItem = (updated: T) => {
    setItem(prev => (prev?.id === updated.id ? updated : prev));
  };

  /** Validates, runs `persist` with the current form, then shows the saved document in read mode. */
  const save = async (persist: (form: F) => Promise<T>, titleRequiredMessage: string) => {
    if (!form.title.trim()) {
      setSaveError(titleRequiredMessage);
      return;
    }
    setSaving(true);
    setSaveError('');
    try {
      const saved = await persist({ ...form, content: contentRef.current });
      setItem(saved);
      setMode('read');
    } catch {
      setSaveError('保存失败，请重试。');
    } finally {
      setSaving(false);
    }
  };

  return {
    open,
    mode,
    item,
    form,
    saving,
    saveError,
    openRead,
    openNew,
    editItem,
    cancelEdit,
    close,
    setField,
    setContent,
    syncItem,
    save,
  };
}

export interface DocForm extends EditableForm {
  categoryName: string;
  subCategory: string;
  rating: number;
}

const DOC_FORM: FormConfig<DocItem, DocForm> = {
  empty: { title: '', categoryName: '', subCategory: '', content: '', rating: 0 },
  fromItem: doc => ({
    title: doc.title,
    categoryName: doc.categoryName ?? '',
    subCategory: doc.subCategory ?? '',
    content: doc.content || '',
    rating: doc.rating ?? 0,
  }),
};

/** Modal for the folder + document modules (Idea, Trade). */
export function useDocModal<T extends DocItem>() {
  return useEditableModal<T, DocForm>(DOC_FORM);
}

export type DocModal<T extends DocItem> = ReturnType<typeof useDocModal<T>>;
