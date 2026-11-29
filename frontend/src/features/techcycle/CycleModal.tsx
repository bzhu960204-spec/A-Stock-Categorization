import { useState, type FormEvent } from 'react';
import { useConfirmDiscard } from '../../shared/ui/feedback/useFeedback';
import { CYCLE_PALETTE } from './techCycleUtils';
import styles from './TechCycle.module.css';

export interface CycleFormData {
  name: string;
  description: string;
  color: string;
}

interface CycleModalProps {
  title: string;
  initial: CycleFormData;
  onSave: (form: CycleFormData) => void;
  onCancel: () => void;
}

/** Create / edit form for a tech cycle (name, description, color). */
export function CycleModal({ title, initial, onSave, onCancel }: Readonly<CycleModalProps>) {
  const confirmDiscard = useConfirmDiscard(onCancel);
  const [form, setForm] = useState(initial);

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (form.name.trim()) onSave(form);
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
            <span>技术 / 板块名称 *</span>
            <input
              value={form.name}
              onChange={e => setForm(f => ({ ...f, name: e.target.value }))}
              placeholder="如：人工智能、新能源汽车…"
              required
            />
          </label>
          <label>
            <span>简介</span>
            <input
              value={form.description}
              onChange={e => setForm(f => ({ ...f, description: e.target.value }))}
              placeholder="可选"
            />
          </label>
          <label>
            <span>标识颜色</span>
            <div className={styles.colorPicker}>
              {CYCLE_PALETTE.map(c => (
                <button
                  key={c}
                  type="button"
                  className={`${styles.colorDot}${form.color === c ? ' active' : ''}`}
                  style={{ background: c }}
                  onClick={() => setForm(f => ({ ...f, color: c }))}
                />
              ))}
            </div>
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
