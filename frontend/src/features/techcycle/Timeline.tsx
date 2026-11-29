import type { CSSProperties } from 'react';
import type { TechCycle, TechCyclePhase } from '../../api';
import { formatYQ, phaseColor, phaseLabel, timelineLayout } from './techCycleUtils';
import styles from './TechCycle.module.css';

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
      <div className={styles.timelineEmpty}>
        <div>暂无阶段</div>
        <button className="cal-btn cal-btn-primary" onClick={onAddPhase}>
          ＋ 添加第一个阶段
        </button>
      </div>
    );
  }

  const { yearMarks, todayLeft, bars } = timelineLayout(phases, new Date());
  const withNotes = phases.filter(p => p.notes);

  return (
    <div className={styles.timelineWrap}>
      <div className={styles.yearRuler}>
        {yearMarks.map(m => (
          <div key={m.year} className={styles.yearMark} style={{ left: `${m.left}%` }}>
            {m.year}
          </div>
        ))}
        {todayLeft !== null && <div className={styles.todayLine} style={{ left: `${todayLeft}%` }} title="今天" />}
      </div>

      <div className={styles.phaseRows}>
        {bars.map(({ phase, left, width }) => (
          <div key={phase.id} className={styles.phaseRow} style={{ height: 52 }}>
            <div
              className={styles.phaseBar}
              title="点击编辑"
              onClick={() => onEditPhase(phase)}
              style={
                {
                  left: `${left}%`,
                  width: `${Math.max(width, 2)}%`,
                  '--pc': phaseColor(phase.phaseType, cycle.color),
                  cursor: 'pointer',
                } as CSSProperties
              }
            >
              <div className={styles.phaseBarFill} />
              <div className={styles.phaseBarLabel}>
                <span className={styles.phaseBarTitle}>{phase.title}</span>
                <span className={styles.phaseBarRange}>
                  {formatYQ(phase.startYear, phase.startQuarter)} – {formatYQ(phase.endYear, phase.endQuarter)}
                </span>
              </div>
              <div className={styles.phaseBarType}>{phaseLabel(phase.phaseType ?? 'CUSTOM')}</div>
            </div>
          </div>
        ))}
      </div>

      {withNotes.length > 0 && (
        <div className={styles.notesSection}>
          {withNotes.map(phase => (
            <div key={phase.id} className={styles.noteCard}>
              <div className={styles.noteCardBar} style={{ background: phaseColor(phase.phaseType, cycle.color) }} />
              <div className={styles.noteCardBody}>
                <div className={styles.noteCardTitle}>{phase.title}</div>
                <div className={styles.noteCardText}>{phase.notes}</div>
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
