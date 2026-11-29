import type { ReactNode } from 'react';
import docList from './features/docs/DocList.module.css';

interface DocListToolbarProps {
  title: ReactNode;
  count: ReactNode;
  /** Right-aligned action buttons (new / archive toggle…). */
  children?: ReactNode;
}

/** Shared list toolbar (title + count + right-aligned actions) for the document modules. */
export default function DocListToolbar({ title, count, children }: Readonly<DocListToolbarProps>) {
  return (
    <div className={docList.toolbar}>
      <span className={docList.toolbarTitle}>{title}</span>
      <span className={docList.toolbarCount}>{count}</span>
      <div style={{ flex: 1 }} />
      {children}
    </div>
  );
}
