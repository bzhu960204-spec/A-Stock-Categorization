import { useState, type ChangeEvent, type FormEvent } from 'react';
import { useConfirmDiscard } from '../../shared/ui/feedback/useFeedback';
import type { EventFormData, Importance } from './calendarUtils';
import styles from './Calendar.module.css';

interface EventModalProps {
  title: string;
  initial: EventFormData;
  onSave: (data: EventFormData) => void;
  onCancel: () => void;
}

/** Create / edit form for a single market event. */
export function EventModal({ title, initial, onSave, onCancel }: Readonly<EventModalProps>) {
  const confirmDiscard = useConfirmDiscard(onCancel);
  const [form, setForm] = useState<EventFormData>(initial);

  const set =
    (key: keyof EventFormData) => (e: ChangeEvent<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>) =>
      setForm(f => ({ ...f, [key]: e.target.value }));

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (!form.title.trim() || !form.eventDate) return;
    onSave(form);
  };

  return (
    <div className={styles.modalOverlay} onClick={confirmDiscard}>
      <div className={styles.modal} onClick={e => e.stopPropagation()}>
        <div className={styles.modalHeader}>
          <span>{title}</span>
          <button className="cal-modal-close" onClick={onCancel}>
            ✕
          </button>
        </div>
        <form className={styles.modalForm} onSubmit={handleSubmit}>
          <label>
            <span>事件标题 *</span>
            <input value={form.title} onChange={set('title')} placeholder="输入事件标题" required />
          </label>
          <label>
            <span>日期 *</span>
            <input type="date" value={form.eventDate} onChange={set('eventDate')} required />
          </label>
          <div className={styles.modalRow}>
            <label>
              <span>分类</span>
              <input value={form.category} onChange={set('category')} placeholder="如：政策、财报、央行…" />
            </label>
            <label>
              <span>重要程度</span>
              <select
                value={form.importance}
                onChange={e => setForm(f => ({ ...f, importance: e.target.value as Importance }))}
              >
                <option value="HIGH">重要</option>
                <option value="MEDIUM">一般</option>
                <option value="LOW">参考</option>
              </select>
            </label>
          </div>
          <label>
            <span>描述</span>
            <textarea value={form.description} onChange={set('description')} placeholder="可选：详细说明" rows={4} />
          </label>
          <div className={styles.modalActions}>
            <button type="button" className="cal-btn cal-btn-ghost" onClick={onCancel}>
              取消
            </button>
            <button type="submit" className="cal-btn cal-btn-primary">
              保存
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
