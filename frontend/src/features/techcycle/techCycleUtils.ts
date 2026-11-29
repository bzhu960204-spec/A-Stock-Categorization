import type { TechCyclePhase, TechCyclePhaseRequest } from '../../api';

export type PhaseType = NonNullable<TechCyclePhase['phaseType']>;
export type PhasePayload = TechCyclePhaseRequest;

export const PHASE_TYPES: { value: PhaseType; label: string }[] = [
  { value: 'BUDDING', label: '萌芽期' },
  { value: 'GROWTH', label: '成长期' },
  { value: 'BOOM', label: '爆发期' },
  { value: 'MATURE', label: '成熟期' },
  { value: 'DECLINE', label: '衰退期' },
  { value: 'CUSTOM', label: '自定义' },
];

export const PHASE_COLORS: Record<PhaseType, string> = {
  BUDDING: '#6366f1',
  GROWTH: '#22c55e',
  BOOM: '#f97316',
  MATURE: '#14b8a6',
  DECLINE: '#94a3b8',
  CUSTOM: '#a855f7',
};

export const CYCLE_PALETTE = ['#6366f1', '#f97316', '#22c55e', '#14b8a6', '#e05252', '#a855f7', '#eab308', '#06b6d4'];

export const DEFAULT_CYCLE_COLOR = '#6366f1';

export const QUARTERS = ['Q1', 'Q2', 'Q3', 'Q4'];

export function phaseLabel(type: string): string {
  return PHASE_TYPES.find(p => p.value === type)?.label ?? type;
}

/** Custom phases take the cycle's own color. */
export function phaseColor(type: string | null | undefined, cycleColor?: string | null): string {
  if (!type || type === 'CUSTOM') return cycleColor ?? DEFAULT_CYCLE_COLOR;
  return PHASE_COLORS[type as PhaseType] ?? DEFAULT_CYCLE_COLOR;
}

export function formatYQ(year: number, quarter?: number | null): string {
  return quarter ? `${year} Q${quarter}` : `${year}`;
}

/** Absolute quarter index; a missing start quarter means Q1, a missing end quarter means Q4. */
type Span = { startYear: number; startQuarter?: number | null; endYear: number; endQuarter?: number | null };
const startQ = (p: Pick<Span, 'startYear' | 'startQuarter'>) => p.startYear * 4 + ((p.startQuarter ?? 1) - 1);
const endQ = (p: Pick<Span, 'endYear' | 'endQuarter'>) => p.endYear * 4 + ((p.endQuarter ?? 4) - 1);

/** Ruler step that keeps year labels from crowding. */
function yearStep(span: number): number {
  if (span <= 15) return 1;
  if (span <= 30) return 2;
  if (span <= 60) return 5;
  if (span <= 120) return 10;
  return 25;
}

/**
 * Positions (in % of the timeline width) of the phase bars, the year ruler
 * marks, and the "today" line (null when today lies outside the phases).
 */
export function timelineLayout(phases: readonly TechCyclePhase[], today: Date) {
  const minQ = Math.min(...phases.map(startQ));
  const maxQ = Math.max(...phases.map(p => Math.max(startQ(p), endQ(p))));
  const totalQ = maxQ - minQ + 1;
  const pct = (q: number) => (q / totalQ) * 100;

  const minYear = Math.floor(minQ / 4);
  const maxYear = Math.floor(maxQ / 4);
  const step = yearStep(maxYear - minYear + 1);
  const yearMarks: { year: number; left: number }[] = [];
  for (let y = Math.ceil(minYear / step) * step; y <= maxYear; y += step) {
    yearMarks.push({ year: y, left: pct(y * 4 - minQ) });
  }

  const todayQ = today.getFullYear() * 4 + Math.floor(today.getMonth() / 3);
  const todayLeft = todayQ >= minQ && todayQ <= maxQ ? pct(todayQ - minQ) : null;

  const bars = phases.map(p => ({
    phase: p,
    left: pct(startQ(p) - minQ),
    width: pct(Math.max(1, endQ(p) - startQ(p) + 1)),
  }));

  return { yearMarks, todayLeft, bars };
}

export interface PhaseFormData {
  title: string;
  phaseType: PhaseType;
  startYear: number;
  startQuarter: number | '';
  endYear: number;
  endQuarter: number | '';
  notes: string;
}

export function emptyPhaseForm(year = new Date().getFullYear()): PhaseFormData {
  return {
    title: '',
    phaseType: 'GROWTH',
    startYear: year,
    startQuarter: '',
    endYear: year + 1,
    endQuarter: '',
    notes: '',
  };
}

export function phaseToForm(p: TechCyclePhase): PhaseFormData {
  return {
    title: p.title,
    phaseType: p.phaseType ?? 'GROWTH',
    startYear: p.startYear,
    startQuarter: p.startQuarter ?? '',
    endYear: p.endYear,
    endQuarter: p.endQuarter ?? '',
    notes: p.notes ?? '',
  };
}

/** Validation message for the phase form, or null when it can be saved. */
export function phaseFormError(form: PhaseFormData): string | null {
  if (!form.title.trim()) return '请填写阶段名称';
  if (!Number.isFinite(form.startYear) || !Number.isFinite(form.endYear)) return '请填写有效的年份';
  if (endQ(toPayload(form)) < startQ(toPayload(form))) return '结束时间不能早于开始时间';
  return null;
}

export function toPayload(form: PhaseFormData): PhasePayload {
  return {
    title: form.title.trim(),
    phaseType: form.phaseType,
    startYear: form.startYear,
    startQuarter: form.startQuarter === '' ? undefined : form.startQuarter,
    endYear: form.endYear,
    endQuarter: form.endQuarter === '' ? undefined : form.endQuarter,
    notes: form.notes.trim(),
    sortOrder: 0,
  };
}
