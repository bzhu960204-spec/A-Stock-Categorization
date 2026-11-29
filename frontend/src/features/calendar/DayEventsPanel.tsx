import { useState } from 'react';
import type { MarketEvent } from '../../api';
import { IMPORTANCE_COLORS, IMPORTANCE_LABELS } from './calendarUtils';
import styles from './Calendar.module.css';

interface DayEventsPanelProps {
  title: string;
  events: readonly MarketEvent[];
  onAdd: () => void;
  onEdit: (ev: MarketEvent) => void;
  onDelete: (ev: MarketEvent) => void;
  onClose: () => void;
}

/** Side panel listing the selected day's events, with inline two-step delete. */
export function DayEventsPanel({ title, events, onAdd, onEdit, onDelete, onClose }: Readonly<DayEventsPanelProps>) {
  const [confirmingId, setConfirmingId] = useState<number | null>(null);

  return (
    <div className={styles.sidePanel}>
      <div className={styles.sidePanelHeader}>
        <div className={styles.sidePanelTitle}>
          <span className={styles.detailDate}>{title}</span>
          {events.length > 0 && <span className={styles.eventCount}>{events.length} 个事件</span>}
        </div>
        <div className={styles.sidePanelActions}>
          <button className="cal-btn cal-btn-primary cal-btn-sm" onClick={onAdd}>
            ＋ 添加
          </button>
          <button className="cal-modal-close" title="关闭面板" onClick={onClose}>
            ✕
          </button>
        </div>
      </div>

      <div className={styles.sidePanelScroll}>
        {events.length === 0 ? (
          <div className={styles.detailEmpty}>
            当天暂无事件
            <br />
            点击上方"＋ 添加"新建
          </div>
        ) : (
          <div className={styles.eventList}>
            {events.map(ev => {
              const importance = ev.importance ?? 'LOW';
              return (
                <div key={ev.id} className={styles.eventCard}>
                  <div className={styles.eventCardBar} style={{ background: IMPORTANCE_COLORS[importance] }} />
                  <div className={styles.eventCardBody}>
                    <div className={styles.eventCardTitle}>{ev.title}</div>
                    <div className={styles.eventCardMeta}>
                      <span className={styles.tag}>{ev.category ?? '其他'}</span>
                      <span
                        className={`${styles.tag} ${styles.tagImportance}`}
                        style={{ color: IMPORTANCE_COLORS[importance] }}
                      >
                        {IMPORTANCE_LABELS[importance] ?? importance}
                      </span>
                    </div>
                    {ev.description && <div className={styles.eventCardDesc}>{ev.description}</div>}
                  </div>
                  <div className={styles.eventCardActions}>
                    <button className="cal-btn cal-btn-ghost cal-btn-sm" onClick={() => onEdit(ev)}>
                      编辑
                    </button>
                    {confirmingId === ev.id ? (
                      <>
                        <button
                          className="cal-btn cal-btn-danger cal-btn-sm"
                          onClick={() => {
                            setConfirmingId(null);
                            onDelete(ev);
                          }}
                        >
                          确认删除
                        </button>
                        <button className="cal-btn cal-btn-ghost cal-btn-sm" onClick={() => setConfirmingId(null)}>
                          取消
                        </button>
                      </>
                    ) : (
                      <button
                        className={`cal-btn cal-btn-ghost cal-btn-sm ${styles.btnDel}`}
                        onClick={() => setConfirmingId(ev.id)}
                      >
                        删除
                      </button>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
}
