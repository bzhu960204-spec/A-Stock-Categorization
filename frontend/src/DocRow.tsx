import type { ReactNode } from 'react';
import docList from './features/docs/DocList.module.css';

interface DocRowProps {
  /** Tag chips rendered before the title (category / sub-category / sector…). */
  tags?: ReactNode;
  title: ReactNode;
  preview?: ReactNode;
  rating?: number;
  /** When provided, stars are clickable; omit for a static (read-only) rating. */
  onRate?: (n: number) => void;
  date?: ReactNode;
  /** Action buttons rendered at the end of the row (edit / archive / delete…). */
  actions?: ReactNode;
  onClick?: () => void;
  draggable?: boolean;
  dragging?: boolean;
  onDragStart?: (e: React.DragEvent) => void;
  onDragEnd?: (e: React.DragEvent) => void;
}

/** Shared list-row card used by the research / idea / trade document modules. */
export default function DocRow({
  tags, title, preview, rating, onRate, date, actions,
  onClick, draggable, dragging, onDragStart, onDragEnd,
}: Readonly<DocRowProps>) {
  return (
    <div
      className={`${docList.row}${dragging ? ` ${docList.dragging}` : ''}`}
      draggable={draggable}
      onDragStart={onDragStart}
      onDragEnd={onDragEnd}
      onClick={onClick}
    >
      <div className={docList.rowMain}>
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
          {tags}
          <span className={docList.rowTitle}>{title}</span>
        </div>
        {preview != null && preview !== '' && (
          <span className={docList.rowPreview}>{preview}</span>
        )}
      </div>
      <div className={docList.rowRight}>
        <div className={docList.rowStars} onClick={onRate ? e => e.stopPropagation() : undefined}>
          {[1, 2, 3, 4, 5].map(n => (
            <span
              key={n}
              className={`star-btn${(rating ?? 0) >= n ? ' filled' : ''}`}
              onClick={onRate ? () => onRate(n) : undefined}
              title={onRate ? `设为 ${n} 星` : undefined}
            >
              {(rating ?? 0) >= n ? '★' : '☆'}
            </span>
          ))}
        </div>
        {date != null && <span className={docList.rowDate}>{date}</span>}
        {actions}
      </div>
    </div>
  );
}
