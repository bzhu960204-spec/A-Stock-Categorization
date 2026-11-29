import { getErrorMessage } from '../../../api';
import { InlineError, SkeletonBlock } from '../../../shared/ui/macro/States';
import { useToast } from '../../../shared/ui/feedback/useFeedback';
import { DesktopNotifyToggle } from '../../../shared/notifications/DesktopNotifyToggle';
import {
  useAckAllQeAlerts,
  useAckQeAlert,
  useQeAlertPrefs,
  useQeAlerts,
  useSaveQeAlertPrefs,
} from '../liquidityQueries';
import { ALERT_TYPE_INFO } from './qeRadarUtils';
import styles from '../Liquidity.module.css';

export function AlertList() {
  const toast = useToast();
  const { data, isLoading, isError, error, refetch } = useQeAlerts();
  const prefs = useQeAlertPrefs();
  const savePrefs = useSaveQeAlertPrefs();
  const ack = useAckQeAlert();
  const ackAll = useAckAllQeAlerts();

  if (isError) return <InlineError message={getErrorMessage(error, '提醒加载失败')} onRetry={() => void refetch()} />;
  if (isLoading || !data) return <SkeletonBlock height={160} />;

  const unread = data.filter(a => !a.acknowledged).length;
  const onError = (err: unknown) => toast.error(getErrorMessage(err, '操作失败，请重试。'));
  const muted = prefs.data?.muteLikelihood ?? false;

  return (
    <section className={styles.panel}>
      <div className={styles.btnRow}>
        <span className={styles.muted}>
          阶段变化、升级可能性变化和联储文本命中会在同步后生成提醒（应用内；阶段变化可另开桌面通知）。
        </span>
        <label
          className={styles.mutePref}
          title="静音后不再生成「升级可能性变化」提醒，现有未读的此类提醒会标为已读；阶段变化提醒不受影响"
        >
          <input
            type="checkbox"
            checked={muted}
            disabled={!prefs.data || savePrefs.isPending}
            onChange={e => savePrefs.mutate({ muteLikelihood: e.target.checked }, { onError })}
          />
          静音「升级可能性变化」提醒
        </label>
        <span className={styles.mutePref}>
          <DesktopNotifyToggle kind="liquidityStage" label="阶段变化时发桌面通知" />
        </span>
        <button
          type="button"
          className="cancel-btn"
          disabled={unread === 0 || ackAll.isPending}
          onClick={() => ackAll.mutate(undefined, { onError })}
        >
          全部标为已读
        </button>
      </div>
      {data.length === 0 ? (
        <div className={styles.notice}>暂无提醒</div>
      ) : (
        <ul className={styles.alertList}>
          {data.map(a => {
            const info = ALERT_TYPE_INFO[a.alertType];
            return (
              <li key={a.id} className={styles.alertItem} data-unread={!a.acknowledged}>
                <span className={styles.alertIcon} title={info?.label}>
                  {info?.icon ?? '🔔'}
                </span>
                <div className={styles.alertBody}>
                  <div className={styles.alertTitle}>{a.title}</div>
                  {a.detail && <div className={styles.alertDetail}>{a.detail}</div>}
                  <div className={styles.muted}>{a.createdAt.replace('T', ' ').slice(0, 16)}</div>
                </div>
                {!a.acknowledged && (
                  <button
                    type="button"
                    className="cancel-btn"
                    disabled={ack.isPending}
                    onClick={() => ack.mutate(a.id, { onError })}
                  >
                    已读
                  </button>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
