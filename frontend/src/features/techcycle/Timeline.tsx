import type { CSSProperties } from 'react';
import type { TechCycle, TechCyclePhase } from '../../api';
import { formatYQ, phaseColor, phaseLabel, timelineLayout } from './techCycleUtils';

interface TimelineProps {
  cycle: TechCycle;
  phases: readonly TechCyclePhase[];
  onEditPhase: (phase: TechCyclePhase) => void;
  onAddPhase: () => void;
}

/** Year ruler + one bar per phase (click to edit), followed by the phases' notes. */
export function Timeline({ cycle, phases, onEditPhase, onAddPhase }: Readonly<TimelineProps>) {
  if (phases.length === 0) {
    return (
      <div className="tc-timeline-empty">
        <div>暂无阶段</div>
        <button className="cal-btn cal-btn-primary" onClick={onAddPhase}>＋ 添加第一个阶段</button>
      </div>
    );
  }

  const { yearMarks, todayLeft, bars } = timelineLayout(phases, new Date());
  const withNotes = phases.filter(p => p.notes);

  return (
    <div className="tc-timeline-wrap">
      <div className="tc-year-ruler">
        {yearMarks.map(m => (
          <div key={m.year} className="tc-year-mark" style={{ left: `${m.left}%` }}>{m.year}</div>
        ))}
        {todayLeft !== null && <div className="tc-today-line" style={{ left: `${todayLeft}%` }} title="今天" />}
      </div>

      <div className="tc-phase-rows">
        {bars.map(({ phase, left, width }) => (
          <div key={phase.id} className="tc-phase-row" style={{ height: 52 }}>
            <div
              className="tc-phase-bar"
              title="点击编辑"
              onClick={() => onEditPhase(phase)}
              style={{
                left: `${left}%`,
                width: `${Math.max(width, 2)}%`,
                '--pc': phaseColor(phase.phaseType, cycle.color),
                cursor: 'pointer',
              } as CSSProperties}
            >
              <div className="tc-phase-bar-fill" />
              <div className="tc-phase-bar-label">
                <span className="tc-phase-bar-title">{phase.title}</span>
                <span className="tc-phase-bar-range">
                  {formatYQ(phase.startYear, phase.startQuarter)} – {formatYQ(phase.endYear, phase.endQuarter)}
                </span>
              </div>
              <div className="tc-phase-bar-type">{phaseLabel(phase.phaseType ?? 'CUSTOM')}</div>
            </div>
          </div>
        ))}
      </div>

      {withNotes.length > 0 && (
        <div className="tc-notes-section">
          {withNotes.map(phase => (
            <div key={phase.id} className="tc-note-card">
              <div className="tc-note-card-bar" style={{ background: phaseColor(phase.phaseType, cycle.color) }} />
              <div className="tc-note-card-body">
                <div className="tc-note-card-title">{phase.title}</div>
                <div className="tc-note-card-text">{phase.notes}</div>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
