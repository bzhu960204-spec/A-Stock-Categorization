import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import styles from './Macro.module.css';

/** The four parts of an indicator explanation (C9). */
export interface InfoContent {
  title: string;
  /** 是什么 */
  what: string;
  /** 为什么重要 */
  why?: string | null;
  /** 方向：高是好还是坏 */
  direction?: string | null;
  /** 阈值、数据源、发布滞后 … one line each. */
  details?: string[];
}

const GAP = 6;
const MARGIN = 8;

/**
 * An ⓘ button that opens the explanation on click / tap (hover-only tooltips do not work on touch screens). The popover is
 * portalled to <body> with fixed coordinates so neighbouring cards cannot paint over it and it never leaves the viewport.
 */
export function InfoPopover({ content }: { content: InfoContent }) {
  const [open, setOpen] = useState(false);
  const [pos, setPos] = useState<{ top: number; left: number } | null>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);
  const popRef = useRef<HTMLDivElement>(null);
  const id = useId();

  useLayoutEffect(() => {
    if (!open || !buttonRef.current || !popRef.current) return;
    const b = buttonRef.current.getBoundingClientRect();
    const p = popRef.current.getBoundingClientRect();
    const left = Math.min(Math.max(MARGIN, b.right - p.width), window.innerWidth - p.width - MARGIN);
    const below = b.bottom + GAP;
    const top = below + p.height > window.innerHeight - MARGIN && b.top - GAP - p.height > MARGIN ? b.top - GAP - p.height : below;
    setPos({ top, left });
  }, [open]);

  useEffect(() => {
    if (!open) return;
    const close = () => setOpen(false);
    const onScroll = (e: Event) => {
      if (!popRef.current?.contains(e.target as Node)) close();
    };
    const onPointer = (e: PointerEvent) => {
      const target = e.target as Node;
      if (!buttonRef.current?.contains(target) && !popRef.current?.contains(target)) close();
    };
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close();
    };
    document.addEventListener('pointerdown', onPointer);
    document.addEventListener('keydown', onKey);
    window.addEventListener('scroll', onScroll, true);
    window.addEventListener('resize', close);
    return () => {
      document.removeEventListener('pointerdown', onPointer);
      document.removeEventListener('keydown', onKey);
      window.removeEventListener('scroll', onScroll, true);
      window.removeEventListener('resize', close);
    };
  }, [open]);

  const rows: [string, string | null | undefined][] = [
    ['是什么', content.what], ['为什么重要', content.why], ['方向', content.direction],
  ];
  return (
    <span className={styles.info}>
      <button ref={buttonRef} type="button" className={styles.infoButton} aria-label={`${content.title}：指标说明`}
              aria-expanded={open} aria-controls={open ? id : undefined} title="指标说明"
              onClick={e => { e.stopPropagation(); setPos(null); setOpen(o => !o); }}>
        ⓘ
      </button>
      {open && createPortal(
        <div ref={popRef} id={id} role="dialog" aria-label={`${content.title} 说明`} className={styles.infoPopover}
             style={pos ? { top: pos.top, left: pos.left } : { visibility: 'hidden', top: 0, left: 0 }}>
          <div className={styles.infoTitle}>{content.title}</div>
          <dl className={styles.infoList}>
            {rows.filter(([, text]) => text).map(([label, text]) => (
              <div key={label} className={styles.infoRow}><dt>{label}</dt><dd>{text}</dd></div>
            ))}
            {(content.details ?? []).length > 0 && (
              <div className={styles.infoRow}>
                <dt>数据</dt>
                <dd>{(content.details ?? []).map(d => <div key={d}>{d}</div>)}</dd>
              </div>
            )}
          </dl>
        </div>,
        document.body,
      )}
    </span>
  );
}
