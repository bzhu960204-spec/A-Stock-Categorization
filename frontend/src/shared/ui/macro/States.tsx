import styles from './Macro.module.css';

/** An error with its reason and a retry button, shown in place of the content that failed. */
export function InlineError({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className={styles.inlineError} role="alert">
      <span className={styles.inlineErrorText}>⚠ {message}</span>
      {onRetry && <button type="button" className="cancel-btn" onClick={onRetry}>重试</button>}
    </div>
  );
}

export function SkeletonCards({ count = 6 }: { count?: number }) {
  return (
    <div className={styles.skeletonGrid} aria-busy="true" aria-label="加载中">
      {Array.from({ length: count }, (_, i) => <div key={i} className={`${styles.skeleton} ${styles.skeletonCard}`} />)}
    </div>
  );
}

export function SkeletonBlock({ height = 300 }: { height?: number }) {
  return <div className={styles.skeleton} style={{ height }} aria-busy="true" aria-label="加载中" />;
}
