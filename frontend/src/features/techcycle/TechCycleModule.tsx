import { useState } from 'react';
import { getErrorMessage, type TechCycle, type TechCyclePhase } from '../../api';
import { useConfirm, useToast } from '../../shared/ui/feedback/useFeedback';
import {
  CYCLE_PALETTE, DEFAULT_CYCLE_COLOR, PHASE_COLORS, PHASE_TYPES, emptyPhaseForm, phaseToForm, toPayload,
  type PhaseFormData,
} from './techCycleUtils';
import { usePhases, useTechCycleApi, useTechCycles } from './techCycleQueries';
import { CycleModal, type CycleFormData } from './CycleModal';
import { PhaseModal } from './PhaseModal';
import { Timeline } from './Timeline';

interface TechCycleModuleProps {
  onGoHome: () => void;
}

type Editor<T> = { kind: 'new' } | { kind: 'edit'; item: T } | null;

export default function TechCycleModule({ onGoHome }: TechCycleModuleProps) {
  const confirm = useConfirm();
  const toast = useToast();
  const api = useTechCycleApi();
  const cycles = useTechCycles();
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const { phases, loading } = usePhases(selectedId);

  const [cycleEditor, setCycleEditor] = useState<Editor<TechCycle>>(null);
  const [phaseEditor, setPhaseEditor] = useState<Editor<TechCyclePhase>>(null);
  const [confirmDeleteId, setConfirmDeleteId] = useState<number | null>(null);

  const selectedCycle = cycles.find(c => c.id === selectedId) ?? null;

  /** Runs a write; on failure keeps the form open and shows the backend message. */
  const attempt = async (op: () => Promise<unknown>, failMessage: string) => {
    try {
      await op();
      return true;
    } catch (err) {
      toast.error(getErrorMessage(err, failMessage));
      return false;
    }
  };

  const saveCycle = async (form: CycleFormData) => {
    if (!cycleEditor) return;
    const ok = cycleEditor.kind === 'new'
      ? await attempt(() => api.createCycle(form), '保存失败，请重试。')
      : await attempt(() => api.updateCycle(cycleEditor.item.id, form), '保存失败，请重试。');
    if (ok) setCycleEditor(null);
  };

  const deleteCycle = async (id: number) => {
    setConfirmDeleteId(null);
    if (await attempt(() => api.deleteCycle(id), '删除失败，请重试。') && selectedId === id) setSelectedId(null);
  };

  const savePhase = async (form: PhaseFormData) => {
    if (!phaseEditor || selectedId === null) return;
    const payload = toPayload(form);
    const ok = phaseEditor.kind === 'new'
      ? await attempt(() => api.createPhase(selectedId, payload), '保存失败，请重试。')
      : await attempt(() => api.updatePhase(selectedId, phaseEditor.item.id, payload), '保存失败，请重试。');
    if (ok) setPhaseEditor(null);
  };

  const deletePhase = async (phase: TechCyclePhase) => {
    if (selectedId === null) return;
    if (!await confirm({ message: `确定删除阶段「${phase.title}」？`, confirmText: '删除', danger: true })) return;
    if (await attempt(() => api.deletePhase(selectedId, phase.id), '删除失败，请重试。')) setPhaseEditor(null);
  };

  return (
    <div className="tc-root">
      <header className="glass-header">
        <div className="header-left">
          <button className="icon-btn" onClick={onGoHome}>← 返回</button>
          <h1 className="app-title">技术周期</h1>
        </div>
        <div className="header-right">
          {selectedCycle && (
            <button className="cal-btn cal-btn-primary" onClick={() => setPhaseEditor({ kind: 'new' })}>＋ 添加阶段</button>
          )}
        </div>
      </header>

      <div className="tc-content">
        <div className="tc-sidebar">
          <div className="tc-sidebar-header">
            <span className="tc-sidebar-title">技术 / 板块</span>
            <button className="cal-btn cal-btn-ghost cal-btn-sm" onClick={() => setCycleEditor({ kind: 'new' })}>＋</button>
          </div>

          {cycles.length === 0 ? (
            <div className="tc-sidebar-empty">点击右上角「＋」添加技术</div>
          ) : (
            <div className="tc-cycle-list">
              {cycles.map(c => (
                <div
                  key={c.id}
                  className={`tc-cycle-item${selectedId === c.id ? ' active' : ''}`}
                  onClick={() => setSelectedId(c.id === selectedId ? null : c.id)}
                >
                  <div className="tc-cycle-dot" style={{ background: c.color ?? DEFAULT_CYCLE_COLOR }} />
                  <div className="tc-cycle-info">
                    <div className="tc-cycle-name">{c.name}</div>
                    {c.description && <div className="tc-cycle-desc">{c.description}</div>}
                  </div>
                  <div className="tc-cycle-actions" onClick={e => e.stopPropagation()}>
                    <button className="tc-icon-btn" onClick={() => setCycleEditor({ kind: 'edit', item: c })} title="编辑">✎</button>
                    {confirmDeleteId === c.id ? (
                      <>
                        <button className="tc-icon-btn tc-icon-btn-danger" onClick={() => deleteCycle(c.id)}>✓</button>
                        <button className="tc-icon-btn" onClick={() => setConfirmDeleteId(null)}>✕</button>
                      </>
                    ) : (
                      <button className="tc-icon-btn tc-icon-btn-muted" onClick={() => setConfirmDeleteId(c.id)} title="删除">✕</button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="tc-main">
          {!selectedCycle ? (
            <div className="tc-empty-state">
              <div className="tc-empty-icon">⏱</div>
              <div>从左侧选择一个技术 / 板块</div>
              <div className="tc-empty-sub">查看或编辑其发展周期时间线</div>
            </div>
          ) : (
            <>
              <div className="tc-main-header">
                <div className="tc-main-title">
                  <span className="tc-main-dot" style={{ background: selectedCycle.color ?? DEFAULT_CYCLE_COLOR }} />
                  <span>{selectedCycle.name}</span>
                  {selectedCycle.description && <span className="tc-main-desc">{selectedCycle.description}</span>}
                </div>
                <div className="tc-legend">
                  {PHASE_TYPES.map(pt => (
                    <span key={pt.value} className="tc-legend-item">
                      <span className="tc-legend-dot" style={{ background: PHASE_COLORS[pt.value] }} />
                      {pt.label}
                    </span>
                  ))}
                </div>
              </div>

              {loading ? (
                <div className="tc-loading">加载中…</div>
              ) : (
                <Timeline
                  cycle={selectedCycle}
                  phases={phases}
                  onEditPhase={item => setPhaseEditor({ kind: 'edit', item })}
                  onAddPhase={() => setPhaseEditor({ kind: 'new' })}
                />
              )}
            </>
          )}
        </div>
      </div>

      {cycleEditor && (
        <CycleModal
          title={cycleEditor.kind === 'new' ? '添加技术 / 板块' : '编辑技术 / 板块'}
          initial={cycleEditor.kind === 'new'
            ? { name: '', description: '', color: CYCLE_PALETTE[cycles.length % CYCLE_PALETTE.length] }
            : {
              name: cycleEditor.item.name,
              description: cycleEditor.item.description ?? '',
              color: cycleEditor.item.color ?? CYCLE_PALETTE[0],
            }}
          onSave={saveCycle}
          onCancel={() => setCycleEditor(null)}
        />
      )}

      {phaseEditor && (
        <PhaseModal
          title={phaseEditor.kind === 'new' ? '添加阶段' : '编辑阶段'}
          initial={phaseEditor.kind === 'new' ? emptyPhaseForm() : phaseToForm(phaseEditor.item)}
          onSave={savePhase}
          onCancel={() => setPhaseEditor(null)}
          onDelete={phaseEditor.kind === 'edit' ? () => deletePhase(phaseEditor.item) : undefined}
        />
      )}
    </div>
  );
}
