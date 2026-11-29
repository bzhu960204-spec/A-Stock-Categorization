import { useMemo, useState } from 'react';
import {
  createMvAlertRule,
  deleteMvAlertRule,
  getErrorMessage,
  updateMvAlertRule,
  type MvAlertRuleView,
  type MvAlertType,
} from '../../../api';
import { DesktopNotifyToggle } from '../../../shared/notifications/DesktopNotifyToggle';
import { useToast } from '../../../shared/ui/feedback/useFeedback';
import { InlineError } from '../../../shared/ui/macro/States';
import { formatMvValue } from '../mvFormat';
import { conditionText, stateText } from '../mvAlerts';
import {
  useAckAllMvAlerts,
  useAckMvAlert,
  useMvAlertMutation,
  useMvAlertRules,
  useMvAlerts,
  useMvCatalog,
} from '../mvQueries';
import styles from '../../../shared/ui/macro/Settings.module.css';

const TYPE_ICON: Record<MvAlertType, string> = { LEVEL_CHANGE: '🌡️', THRESHOLD_ON: '🔔', THRESHOLD_OFF: '↩️' };
const TEMPERATURE = 'TEMPERATURE';

function RuleRow({ rule, onError }: { rule: MvAlertRuleView; onError: (err: unknown) => void }) {
  const update = useMvAlertMutation((patch: { enabled?: boolean; threshold?: number }) =>
    updateMvAlertRule(rule.id, patch),
  );
  const remove = useMvAlertMutation<void>(() => deleteMvAlertRule(rule.id));
  const [threshold, setThreshold] = useState(rule.threshold == null ? '' : String(rule.threshold));
  const busy = update.isPending || remove.isPending;

  function saveThreshold() {
    const v = Number(threshold);
    if (threshold.trim() === '' || !Number.isFinite(v) || v === rule.threshold) return;
    update.mutate({ threshold: v }, { onError });
  }

  return (
    <tr>
      <td title={rule.seriesCode}>
        {rule.name}
        {rule.builtin && <span className={styles.muted}>（内置）</span>}
      </td>
      <td>
        {rule.ruleType === 'LEVEL_CHANGE' ? (
          conditionText(rule)
        ) : (
          <>
            {rule.ruleType === 'ABOVE' ? '≥ ' : '< '}
            <input
              className={styles.inputNarrow}
              type="number"
              step="any"
              value={threshold}
              disabled={busy}
              onChange={e => setThreshold(e.target.value)}
              onBlur={saveThreshold}
              onKeyDown={e => {
                if (e.key === 'Enter') saveThreshold();
              }}
              aria-label={`${rule.name} 阈值`}
            />
            {rule.hysteresis > 0 && <span className={styles.muted}> 回差 {rule.hysteresis}</span>}
          </>
        )}
      </td>
      <td className={styles.num}>
        {rule.value == null
          ? '—'
          : rule.seriesCode === TEMPERATURE
            ? rule.value.toFixed(1)
            : formatMvValue(rule.value, rule.unit)}
        {rule.valueDate && rule.seriesCode !== TEMPERATURE && <div className={styles.rowNote}>{rule.valueDate}</div>}
      </td>
      <td>{rule.enabled ? stateText(rule) : <span className={styles.muted}>已停用</span>}</td>
      <td className={styles.rowActions}>
        <label>
          <input
            type="checkbox"
            checked={rule.enabled}
            disabled={busy}
            onChange={e => update.mutate({ enabled: e.target.checked }, { onError })}
          />{' '}
          启用
        </label>
        {!rule.builtin && (
          <button
            type="button"
            className="cancel-btn"
            disabled={busy}
            onClick={() => remove.mutate(undefined, { onError })}
          >
            删除
          </button>
        )}
      </td>
    </tr>
  );
}

function NewRuleForm({ onError }: { onError: (err: unknown) => void }) {
  const toast = useToast();
  const catalogQuery = useMvCatalog();
  const options = useMemo(
    () => [
      { code: TEMPERATURE, name: '估值温度（20 年窗口）' },
      ...(catalogQuery.data ?? []).map(c => ({ code: c.code, name: `${c.name}（${c.unit}）` })),
    ],
    [catalogQuery.data],
  );
  const [code, setCode] = useState(TEMPERATURE);
  const [type, setType] = useState<'ABOVE' | 'BELOW'>('ABOVE');
  const [threshold, setThreshold] = useState('');
  const [hysteresis, setHysteresis] = useState('0');
  const create = useMvAlertMutation(createMvAlertRule);

  function submit() {
    const t = Number(threshold);
    const h = Number(hysteresis || '0');
    if (threshold.trim() === '' || !Number.isFinite(t) || !Number.isFinite(h) || h < 0) {
      toast.error('请填写有效的阈值和回差（回差不能为负）');
      return;
    }
    create.mutate(
      { seriesCode: code, ruleType: type, threshold: t, hysteresis: h },
      {
        onError,
        onSuccess: () => {
          setThreshold('');
          toast.success('已添加规则');
        },
      },
    );
  }

  return (
    <div className={styles.inlineForm}>
      <select className={styles.input} value={code} onChange={e => setCode(e.target.value)} aria-label="监控的指标">
        {options.map(o => (
          <option key={o.code} value={o.code}>
            {o.name}
          </option>
        ))}
      </select>
      <select
        className={styles.input}
        value={type}
        onChange={e => setType(e.target.value as 'ABOVE' | 'BELOW')}
        aria-label="条件"
      >
        <option value="ABOVE">高于或等于</option>
        <option value="BELOW">低于</option>
      </select>
      <input
        className={styles.inputNarrow}
        type="number"
        step="any"
        placeholder="阈值"
        value={threshold}
        onChange={e => setThreshold(e.target.value)}
        aria-label="阈值"
      />
      <input
        className={styles.inputNarrow}
        type="number"
        step="any"
        min="0"
        placeholder="回差"
        value={hysteresis}
        onChange={e => setHysteresis(e.target.value)}
        aria-label="回差"
        title="越过阈值后，要回到阈值另一侧这么远才算解除，避免在线附近反复提醒"
      />
      <button type="button" className="confirm-btn" disabled={create.isPending} onClick={submit}>
        添加规则
      </button>
    </div>
  );
}

/** Valuation alerts (stage 5): the rules, the alert list and the desktop notification switch. */
export function AlertSection() {
  const toast = useToast();
  const rules = useMvAlertRules();
  const alerts = useMvAlerts();
  const ack = useAckMvAlert();
  const ackAll = useAckAllMvAlerts();
  const onError = (err: unknown) => toast.error(getErrorMessage(err, '操作失败，请重试。'));
  const unread = (alerts.data ?? []).filter(a => !a.acknowledged).length;

  return (
    <section className={styles.section} id="mv-alerts">
      <h3 className={styles.sectionTitle}>估值提醒{unread > 0 && `（${unread} 条未读）`}</h3>
      <p className={styles.panelNote}>
        每次同步完成后评估：温度按 20
        年分位窗口计算，有效分量不足时不评估；新状态需在两个不同日期的同步中都出现才确认（避免单日噪音），
        确认后生成提醒，首页「美股估值」会显示红点。回差：越过阈值后要回到另一侧这么远才算解除。修改阈值会重新开始评估。
      </p>
      <div className={styles.btnRow}>
        <DesktopNotifyToggle kind="valuation" label="新提醒时发桌面通知" />
      </div>
      {rules.isError ? (
        <InlineError message={getErrorMessage(rules.error, '规则加载失败')} onRetry={() => void rules.refetch()} />
      ) : (
        <div className={styles.tableScroll}>
          <table className={styles.table}>
            <thead>
              <tr>
                <th>指标</th>
                <th>条件</th>
                <th className={styles.num}>当前值</th>
                <th>状态</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {(rules.data ?? []).map(r => (
                <RuleRow key={`${r.id}:${r.threshold}`} rule={r} onError={onError} />
              ))}
            </tbody>
          </table>
        </div>
      )}
      <NewRuleForm onError={onError} />
      <div className={styles.btnRow}>
        <strong>提醒记录</strong>
        <button
          type="button"
          className="cancel-btn"
          disabled={unread === 0 || ackAll.isPending}
          onClick={() => ackAll.mutate(undefined, { onError })}
        >
          全部标为已读
        </button>
      </div>
      {alerts.isError ? (
        <InlineError message={getErrorMessage(alerts.error, '提醒加载失败')} onRetry={() => void alerts.refetch()} />
      ) : (alerts.data ?? []).length === 0 ? (
        <p className={styles.muted}>暂无提醒</p>
      ) : (
        <div className={styles.tableScroll}>
          <table className={styles.table}>
            <tbody>
              {(alerts.data ?? []).map(a => (
                <tr key={a.id} data-current-run={!a.acknowledged || undefined}>
                  <td>{TYPE_ICON[a.alertType] ?? '🔔'}</td>
                  <td>
                    <strong data-unread={!a.acknowledged || undefined}>{a.title}</strong>
                    {a.detail && <div className={styles.rowNote}>{a.detail}</div>}
                  </td>
                  <td className={styles.rowNote}>{a.createdAt.replace('T', ' ').slice(0, 16)}</td>
                  <td className={styles.rowActions}>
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
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
