import { useRef } from 'react';
import { groupEntriesByDay } from './timelineUtils';
import { actionTypeLabelMap } from './constants';
import type { StockSummary, StockTimelineEntry } from './api';
import styles from './features/stocks/Timeline.module.css';
import shared from './features/stocks/StocksShared.module.css';

interface TimelineModalProps {
  stock: StockSummary | null;
  loading: boolean;
  entries: StockTimelineEntry[];
  selectedDayKey: string | null;
  onSelectDay: (key: string | null) => void;
  onClose: () => void;
}

export function TimelineModal({ stock, loading, entries, selectedDayKey, onSelectDay, onClose }: TimelineModalProps) {
  const timelineTrackRef = useRef<HTMLDivElement>(null);
  const tlDrag = useRef({ active: false, startX: 0, scrollLeft: 0 });

  if (!stock) return null;

  const groupedTimelineDays = groupEntriesByDay(entries);
  const selectedDayData = selectedDayKey ? (groupedTimelineDays.find(d => d.key === selectedDayKey) ?? null) : null;

  return (
    <div className="modal-overlay" onClick={onClose}>
      <div className={`glass-modal ${styles.modal}`} onClick={e => e.stopPropagation()}>
        {/* Header */}
        <div className={styles.modalHeader}>
          <div className={styles.modalTitle}>
            <span className={styles.modalCode}>{stock.code}</span>
            <span className={styles.modalName}>{stock.name}</span>
            <span className={styles.modalBadge}>更新时间线</span>
          </div>
          <button className={shared.profileHeaderClose} onClick={onClose}>
            ×
          </button>
        </div>

        {/* Body */}
        {loading ? (
          <div className={shared.timelineEmpty}>时间线加载中...</div>
        ) : entries.length === 0 ? (
          <div className={shared.timelineEmpty}>暂时还没有记录</div>
        ) : (
          <div className={styles.body}>
            {/* Horizontal scrollable track */}
            <div
              className={styles.hWrapper}
              ref={timelineTrackRef}
              onMouseDown={e => {
                const el = timelineTrackRef.current;
                if (!el) return;
                tlDrag.current = { active: true, startX: e.clientX, scrollLeft: el.scrollLeft };
              }}
              onMouseMove={e => {
                if (!tlDrag.current.active) return;
                const el = timelineTrackRef.current;
                if (!el) return;
                e.preventDefault();
                el.scrollLeft = tlDrag.current.scrollLeft - (e.clientX - tlDrag.current.startX);
              }}
              onMouseUp={() => {
                tlDrag.current.active = false;
              }}
              onMouseLeave={() => {
                tlDrag.current.active = false;
              }}
            >
              <div className={styles.hTrack}>
                <div className={styles.hLine} />
                {groupedTimelineDays.map(({ key, entries: dayEntries }) => {
                  const parts = key.split('-');
                  const isActive = selectedDayKey === key;
                  return (
                    <div
                      key={key}
                      className={`${styles.hNode}${isActive ? ' active' : ''}`}
                      onClick={e => {
                        e.stopPropagation();
                        onSelectDay(isActive ? null : key);
                      }}
                    >
                      <div className={styles.hDot} />
                      <div className={styles.hDate}>
                        <span className={styles.hMonth}>
                          {parts[1]}/{parts[2]}
                        </span>
                        <span className={styles.hYear}>{parts[0]}</span>
                        <span className={styles.hCount}>{dayEntries.length} 项</span>
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>

            {/* Detail panel for selected day */}
            {selectedDayData ? (
              <div className={styles.dayPanel}>
                <div className={styles.dayPanelHeader}>
                  <span className={styles.dayPanelDate}>
                    {selectedDayData.key.replace(/^(\d{4})-(\d{2})-(\d{2})$/, '$1年$2月$3日')}
                  </span>
                  <span className={styles.dayPanelCount}>{selectedDayData.entries.length} 项变动</span>
                </div>
                <div className={styles.dayEntries}>
                  {selectedDayData.entries.map(item => (
                    <div key={item.id} className={styles.dayEntry}>
                      <span className={`${styles.tag} ${item.actionType.toLowerCase()}`}>
                        {actionTypeLabelMap[item.actionType] || item.actionType}
                      </span>
                      <time className={styles.dayEntryTime}>
                        {new Date(item.createdAt).toLocaleTimeString('zh-CN', {
                          hour: '2-digit',
                          minute: '2-digit',
                          hour12: false,
                        })}
                      </time>
                      <p className={styles.dayEntryDesc}>{item.description || '更新了公司信息'}</p>
                    </div>
                  ))}
                </div>
              </div>
            ) : (
              <div className={styles.dayHint}>点击上方日期节点查看当天的详细变动</div>
            )}
          </div>
        )}

        <div className="modal-actions sticky-actions">
          <button className="cancel-btn" onClick={onClose}>
            关闭
          </button>
        </div>
      </div>
    </div>
  );
}
