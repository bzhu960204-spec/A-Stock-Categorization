import { useState } from 'react';
import type { MvCard, MvDashboard, MvProfitItem, MvProfitability, MvSyncSource, MvTemperature } from '../../../api';
import { SourceHealthBanner } from '../../../shared/ui/macro/SourceHealthBanner';
import { InlineError, SkeletonCards } from '../../../shared/ui/macro/States';
import { ImpliedReturnPanel } from '../ImpliedReturnPanel';
import { buildHighlights } from '../mvHighlights';
import { useMvTemperatureCommon, useMvUnreadAlerts, useMvUnreadCount } from '../mvQueries';
import { TemperatureBar } from '../TemperatureBar';
import { TemperatureHistory } from '../TemperatureHistory';
import { ValuationCard, type CardModel } from '../ValuationCard';
import { formatMvValue, formatPercentile, isSignedCode, percentileTone } from '../mvFormat';
import { isMvSourceStale, sourceName, windowLabel, windowStart } from '../mvUtils';
import { todayIso } from '../../../shared/utils/date';
import styles from '../MarketValuation.module.css';

interface Props {
  dashboard: MvDashboard | undefined;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  onOpen: (code: string) => void;
  /** Incremental sync of one source, from the repeated-failure banner. */
  onRetrySource: (source: MvSyncSource) => void;
  syncRunning: boolean;
  /** Opens the settings drawer, where the valuation alerts are listed. */
  onOpenAlerts: () => void;
}

const CARD_GROUPS: { group: MvCard['group']; title: string }[] = [
  { group: 'ABSOLUTE', title: '绝对估值 · 出价贵不贵' },
  { group: 'RELATIVE', title: '相对估值 · 相对债券值不值' },
];
const PROFIT_ORDER: (keyof MvProfitability)[] = [
  'epsYoy',
  'fsEpsGrowthQ',
  'fsEpsGrowthNextYear',
  'fsFwdEpsChg13w',
  'netMargin',
  'profitGdp',
];
const SOURCE_STATUS_TEXT: Record<string, string> = {
  SUCCESS: '正常',
  PARTIAL: '部分失败',
  FAILED: '失败',
  SKIPPED: '已跳过',
  RUNNING: '同步中',
};

/** What each component's percentile is ranked against (MvStatsService.baseline). */
const COMPONENT_BASIS: Record<string, string> = {
  CAPE: '当前日度估算值，对比月度 CAPE 历史',
  BUFFETT: '当前日度估算值，对比季度官方口径历史',
  PS: '当前日度估算值，对比季度市销率历史',
  FWD_PE: 'FactSet 周度值，历史取每月最后一周',
  ERP: '当前日度值，历史取每月最后一天；越低越贵，已取 100 − 分位',
};

const meta = (c: MvCard | MvProfitItem) => ({
  code: c.code,
  name: c.name,
  unit: c.unit,
  value: c.value,
  date: c.date,
  change: c.change,
  changeBasis: c.changeBasis,
  prevValue: c.prev?.value ?? null,
  prevDate: c.prev?.date ?? null,
  freshness: c.freshness,
  missing: c.missing,
  signed: isSignedCode(c.code),
  frequency: c.frequency,
  sources: c.sources,
  description: c.description,
});

const fromCard = (c: MvCard): CardModel => ({
  ...meta(c),
  direction: c.direction,
  percentile: c.percentile,
  spark: c.spark,
  estimate: c.estimate,
  anchorDate: c.anchorDate ?? null,
});

const fromProfit = (p: MvProfitItem): CardModel => ({
  ...meta(p),
  direction: 'NONE',
  percentile: null,
  spark: [],
  estimate: false,
  tag: p.quarter,
});

function ComponentTable({ temperature, unitOf }: { temperature: MvTemperature; unitOf: Map<string, string> }) {
  return (
    <div className={styles.tableScroll}>
      <table className={styles.table}>
        <thead>
          <tr>
            <th>分量</th>
            <th className={styles.num}>当前值</th>
            <th>历史分位（越贵越高）</th>
            <th>样本起点</th>
          </tr>
        </thead>
        <tbody>
          {temperature.components.map(c => {
            const tone = c.excluded ? 'none' : percentileTone(c.percentile);
            return (
              <tr key={c.key}>
                <td>{c.name}</td>
                <td className={styles.num}>{formatMvValue(c.value, unitOf.get(c.code) ?? '', c.key === 'ERP')}</td>
                <td>
                  {c.excluded ? (
                    <span className={styles.badge} data-kind="warn">
                      {c.excludedReason ?? '不计入'}
                    </span>
                  ) : (
                    <div className={styles.pctCell}>
                      <div className={styles.pctTrack}>
                        <div
                          className={styles.pctFill}
                          data-tone={tone}
                          style={{ width: `${Math.min(100, Math.max(0, c.percentile ?? 0))}%` }}
                        />
                      </div>
                      <span className={styles.pctText} data-tone={tone}>
                        {formatPercentile(c.percentile)}
                      </span>
                    </div>
                  )}
                </td>
                <td className={styles.rowNote}>{c.sampleStart ? `${c.sampleStart}（n=${c.n}）` : '—'}</td>
              </tr>
            );
          })}
          {temperature.components.length === 0 && (
            <tr>
              <td colSpan={4} className={styles.muted}>
                暂无分量数据
              </td>
            </tr>
          )}
        </tbody>
      </table>
    </div>
  );
}

/** How the thermometer is computed (V-U2): components, window and sample starts, equal weights, missing data. */
function TemperatureMethod({
  d,
  temperature,
  windowFrom,
  commonSample,
  onCommonSample,
}: {
  d: MvDashboard;
  temperature: MvTemperature;
  windowFrom: string | null;
  commonSample: boolean;
  onCommonSample: (on: boolean) => void;
}) {
  return (
    <div className={styles.method}>
      <p>
        <strong>分位窗口</strong>：{windowLabel(d.window)}（{windowFrom ?? '最早数据'} ~ {d.asOf ?? '—'}
        ），可在顶部切换。每个分量只和自己在窗口内的历史比较。
      </p>
      <p>
        <label>
          <input type="checkbox" checked={commonSample} onChange={e => onCommonSample(e.target.checked)} />{' '}
          <strong>共同样本期</strong>
          ：所有分量都只用"各分量都有数据"的那段时期排序（以历史最短的分量为准），等权平均时口径一致，但样本更短。
        </label>
      </p>
      <p>
        <strong>分量</strong>（共 {temperature.total} 个）：
      </p>
      <ul>
        {temperature.components.map(c => (
          <li key={c.key}>
            {c.name}：{COMPONENT_BASIS[c.key] ?? '对比自身历史'}；
            {c.excluded ? (
              <span className={styles.methodWarn}>本次不计入（{c.excludedReason ?? '无数据'}）</span>
            ) : (
              `样本起点 ${c.sampleStart ?? '—'}，n = ${c.n}`
            )}
          </li>
        ))}
      </ul>
      <p>
        <strong>加权</strong>：有效分量的"越贵越高"分位做简单算术平均，各分量权重相同。
      </p>
      <p>
        <strong>缺失处理</strong>：没有数据或样本不足（月度少于 36 个、季度少于 16 个）的分量不计入；有效分量少于 3
        个时只给参考值、不下结论； 各分量样本起点相差超过 5 年会提示可比性下降。
      </p>
      <p>
        <strong>档位</strong>：&lt; 20 极便宜 · 20–40 偏便宜 · 40–60 中性 · 60–80 偏贵 · 80–95 昂贵 · ≥ 95 历史极端。
      </p>
    </div>
  );
}

export function OverviewTab({
  dashboard,
  loading,
  error,
  onRetry,
  onOpen,
  onRetrySource,
  syncRunning,
  onOpenAlerts,
}: Props) {
  const [showDetails, setShowDetails] = useState(false);
  const [showMethod, setShowMethod] = useState(false);
  const [showHistory, setShowHistory] = useState(false);
  const [commonSample, setCommonSample] = useState(false);
  const common = useMvTemperatureCommon(dashboard?.window ?? '20Y', commonSample && dashboard != null);
  const unreadAlerts = useMvUnreadCount().data ?? 0;
  const latestAlert = useMvUnreadAlerts(unreadAlerts > 0).data?.[0];

  if (error) return <InlineError message={error} onRetry={onRetry} />;
  if (loading || !dashboard) return <SkeletonCards count={9} />;

  const today = todayIso();
  const initializing = !dashboard.hasData;
  const temperature = (commonSample ? common.data : undefined) ?? dashboard.temperature;
  const useCommon = temperature !== dashboard.temperature;
  // The quadrant verdict and the highlights are worded from the default reading; hidden while the other one is shown.
  const quadrant = useCommon ? null : dashboard.quadrant;
  const unitOf = new Map(dashboard.cards.map(c => [c.code, c.unit]));
  const windowFrom = dashboard.asOf ? windowStart(dashboard.window, dashboard.asOf) : null;
  const highlights = buildHighlights(dashboard);

  return (
    <div className={styles.overview}>
      <SourceHealthBanner
        sources={dashboard.sources}
        sourceName={sourceName}
        running={syncRunning}
        onRetry={source => onRetrySource(source as MvSyncSource)}
      />
      {unreadAlerts > 0 && (
        <div className={styles.notice} data-tone="warn" role="status">
          🔔 {unreadAlerts} 条未读估值提醒{latestAlert ? `，最新：${latestAlert.title}` : ''}{' '}
          <button type="button" className={styles.toggleLink} onClick={onOpenAlerts}>
            查看
          </button>
        </div>
      )}

      <section
        className={styles.banner}
        data-tone={temperature.conclusive ? percentileTone(temperature.value) : 'none'}
        aria-label="结论"
      >
        <TemperatureBar
          value={temperature.value}
          level={temperature.level}
          windowText={windowLabel(dashboard.window) + (useCommon ? ' · 共同样本期' : '')}
          conclusive={temperature.conclusive}
          used={temperature.used}
          total={temperature.total}
          action={
            <button
              type="button"
              className={styles.toggleLink}
              aria-expanded={showMethod}
              onClick={() => setShowMethod(v => !v)}
            >
              {showMethod ? '收起说明' : 'ⓘ 温度如何计算'}
            </button>
          }
        />
        {showMethod && (
          <TemperatureMethod
            d={dashboard}
            temperature={temperature}
            windowFrom={windowFrom}
            commonSample={commonSample}
            onCommonSample={setCommonSample}
          />
        )}
        {commonSample && common.isFetching && <div className={styles.muted}>正在按共同样本期计算…</div>}
        {quadrant && <div className={styles.bannerTitle}>{quadrant.text}</div>}
        {(temperature.warnings ?? []).length > 0 && (
          <ul className={styles.bannerWarnings}>
            {(temperature.warnings ?? []).map(w => (
              <li key={w}>⚠️ {w}</li>
            ))}
          </ul>
        )}
        {highlights.length > 0 && !useCommon && (
          <ul className={styles.highlights} aria-label="要点">
            {highlights.map(h => (
              <li key={h.text} data-tone={h.tone}>
                {h.text}
              </li>
            ))}
          </ul>
        )}
        <div className={styles.bannerActions}>
          <button
            type="button"
            className={styles.toggleLink}
            aria-expanded={showDetails}
            onClick={() => setShowDetails(v => !v)}
          >
            {showDetails ? '▾ 收起计算明细' : `▸ 展开计算明细（${temperature.used}/${temperature.total} 个分量）`}
          </button>
          <button
            type="button"
            className={styles.toggleLink}
            aria-expanded={showHistory}
            onClick={() => setShowHistory(v => !v)}
          >
            {showHistory ? '▾ 收起温度历史' : '▸ 温度历史与随后的回报'}
          </button>
        </div>
        {showDetails && <ComponentTable temperature={temperature} unitOf={unitOf} />}
        {showHistory && <TemperatureHistory pctWindow={dashboard.window} />}
        <div className={styles.bannerSub}>
          数据截至 {dashboard.asOf ?? '—'}
          {windowFrom && ` · 分位窗口 ${windowFrom} ~ ${dashboard.asOf}`}
        </div>
        <div className={styles.sources}>
          {dashboard.sources.map(s => (
            <span
              key={s.source}
              className={styles.source}
              data-stale={isMvSourceStale(s, today)}
              title={
                s.lastSuccessAt ? `最近成功同步：${s.lastSuccessAt.replace('T', ' ').slice(0, 16)}` : '尚未成功同步'
              }
            >
              {sourceName(s.source)}：{s.latestObsDate ?? '无数据'}
              {s.lastStatus && s.lastStatus !== 'SUCCESS'
                ? `（${SOURCE_STATUS_TEXT[s.lastStatus] ?? s.lastStatus}）`
                : ''}
            </span>
          ))}
        </div>
      </section>

      {initializing && (
        <div className={styles.notice}>
          正在初始化历史数据（价格与 multpl 约 1–2 分钟；FactSet 历史会在后台逐步补齐），完成后会自动刷新…
        </div>
      )}
      {!dashboard.fredConfigured && (
        <div className={styles.notice} data-tone="warn">
          未配置 FRED API Key：巴菲特指标、实际 ERP、利润 / GDP 等指标暂不可用。请到首页 ⚙ 设置中填写。
        </div>
      )}

      {CARD_GROUPS.map(({ group, title }) => (
        <CardSection
          key={group}
          title={title}
          cards={dashboard.cards.filter(c => c.group === group).map(fromCard)}
          initializing={initializing}
          onOpen={onOpen}
        />
      ))}
      {!initializing && <ImpliedReturnPanel />}
      <CardSection
        title="盈利能力 · 资产赚不赚钱"
        cards={PROFIT_ORDER.map(key => fromProfit(dashboard.profitability[key]))}
        initializing={initializing}
        onOpen={onOpen}
      />
      <CardSection
        title="结构与情绪"
        cards={dashboard.cards.filter(c => c.group === 'STRUCTURE').map(fromCard)}
        initializing={initializing}
        onOpen={onOpen}
      />
      <CardSection
        title="手动序列（已钉到总览）"
        cards={(dashboard.pinned ?? []).map(fromCard)}
        initializing={initializing}
        onOpen={onOpen}
      />
    </div>
  );
}

function CardSection({
  title,
  cards,
  initializing,
  onOpen,
}: {
  title: string;
  cards: CardModel[];
  initializing: boolean;
  onOpen: (code: string) => void;
}) {
  if (cards.length === 0) return null;
  return (
    <section>
      <h3 className={styles.rowTitle}>{title}</h3>
      <div className={styles.cardGrid}>
        {cards.map(card => (
          <ValuationCard key={card.code} card={card} initializing={initializing} onOpen={onOpen} />
        ))}
      </div>
    </section>
  );
}
