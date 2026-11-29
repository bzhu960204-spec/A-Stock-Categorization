import { useState, type CSSProperties, type FormEvent } from 'react';
import { useConfirmDiscard } from '../../shared/ui/feedback/useFeedback';
import { PHASE_COLORS, PHASE_TYPES, QUARTERS, phaseFormError, type PhaseFormData } from './techCycleUtils';
import styles from './TechCycle.module.css';

interface PhaseModalProps {
  title: string;
  initial: PhaseFormData;
  onSave: (form: PhaseFormData) => void;
  onCancel: () => void;
  onDelete?: () => void;
}

/** Create / edit form for one phase of a tech cycle. */
export function PhaseModal({ title, initial, onSave, onCancel, onDelete }: Readonly<PhaseModalProps>) {
  const confirmDiscard = useConfirmDiscard(onCancel);
  const [form, setForm] = useState<PhaseFormData>(initial);
  const [error, setError] = useState('');

  const setField = <K extends keyof PhaseFormData>(key: K, value: PhaseFormData[K]) => {
    setForm(f => ({ ...f, [key]: value }));
    setError('');
  };

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    const problem = phaseFormError(form);
    if (problem) setError(problem);
    else onSave(form);
  };

  const quarterSelect = (key: 'startQuarter' | 'endQuarter') => (
    <select value={form[key]} onChange={e => setField(key, e.target.value ? Number(e.target.value) : '')}>
      <option value="">不限</option>
      {QUARTERS.map((q, i) => (
        <option key={q} value={i + 1}>
          {q}
        </option>
      ))}
    </select>
  );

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
            <span>阶段名称 *</span>
            <input
              value={form.title}
              onChange={e => setField('title', e.target.value)}
              placeholder="如：爆发增长期"
              required
            />
          </label>

          <label>
            <span>阶段类型</span>
            <div className={styles.phaseTypeGrid}>
              {PHASE_TYPES.map(pt => (
                <button
                  key={pt.value}
                  type="button"
                  className={`${styles.phaseTypeBtn}${form.phaseType === pt.value ? ' active' : ''}`}
                  style={{ '--phase-c': PHASE_COLORS[pt.value] } as CSSProperties}
                  onClick={() => setField('phaseType', pt.value)}
                >
                  {pt.label}
                </button>
              ))}
            </div>
          </label>

          <div className={styles.modalRow}>
            <label>
              <span>开始年份 *</span>
              <input
                type="number"
                value={form.startYear}
                onChange={e => setField('startYear', Number(e.target.value))}
                placeholder="如 1990"
                required
              />
            </label>
            <label>
              <span>开始季度</span>
              {quarterSelect('startQuarter')}
            </label>
          </div>

          <div className={styles.modalRow}>
            <label>
              <span>结束年份 *</span>
              <input
                type="number"
                value={form.endYear}
                onChange={e => setField('endYear', Number(e.target.value))}
                placeholder="如 2030"
                required
              />
            </label>
            <label>
              <span>结束季度</span>
              {quarterSelect('endQuarter')}
            </label>
          </div>

          <label>
            <span>描述 / 趋势分析</span>
            <textarea
              value={form.notes}
              onChange={e => setField('notes', e.target.value)}
              placeholder="描述这一阶段的市场趋势、关注方向…"
              rows={4}
            />
          </label>

          {error && <div className="cal-import-modal-err">{error}</div>}

          <div className={styles.modalActions}>
            {onDelete && (
              <button
                type="button"
                className="cal-btn cal-btn-danger"
                style={{ marginRight: 'auto' }}
                onClick={onDelete}
              >
                删除阶段
              </button>
            )}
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
