import { useMemo } from 'react';
import { getErrorMessage, type LiquidityDashboard, type SyncSource } from '../../../api';
import { SourceHealthBanner } from '../../../shared/ui/macro/SourceHealthBanner';
import { InlineError, SkeletonCards } from '../../../shared/ui/macro/States';
import { buildConclusion } from '../conclusion';
import { IndicatorCard } from '../IndicatorCard';
import { isSourceStale, liqSourceName, STATUS_EMOJI, todayIso } from '../liquidityUtils';
import { useQeRadar } from '../liquidityQueries';
import { StatusLegend } from '../StatusLegend';
import { useSinceLastVisit } from '../useSinceLastVisit';
import styles from '../Liquidity.module.css';

interface Props {
  dashboard: LiquidityDashboard | undefined;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  onOpenTrend: (code: string) => void;
  onOpenQe: () => void;
  /** Incremental sync of one source, from the repeated-failure banner. */
  onRetrySource: (source: SyncSource) => void;
  syncRunning: boolean;
}

const ROW_TITLES: Record<number, string> = { 1: '价格 · 利差（bp）', 2: '数量 · 准备金与缓冲垫', 3: '联储工具 · 信用' };
const SOURCE_STATUS_TEXT: Record<string, string> = {
  SUCCESS: '正常',
  FAILED: '失败',
  SKIPPED: '已跳过',
  RUNNING: '同步中',
};

/** "11-26 21:05" in local time. */
const formatVisitTime = (iso: string) => {
  const d = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

export function OverviewTab({
  dashboard,
  loading,
  error,
  onRetry,
  onOpenTrend,
  onOpenQe,
  onRetrySource,
  syncRunning,
}: Props) {
  const radar = useQeRadar();
  const sinceVisit = useSinceLastVisit(dashboard, radar.data);
  // Cards the radar page already shows are listed as links instead of being repeated here (L-U4).
  const radarCodes = useMemo(
    () =>
      new Set(
        radar.data
          ? Object.values(radar.data.layers)
              .flat()
              .map(c => c.code)
          : [],
      ),
    [radar.data],
  );

  if (error) return <InlineError message={error} onRetry={onRetry} />;
  if (loading || !dashboard) return <SkeletonCards count={9} />;

  const today = todayIso();
  const initializing = dashboard.syncRunning && dashboard.observationCount === 0;
  const onRadar = dashboard.cards.filter(c => radarCodes.has(c.code));
  const rows = [1, 2, 3].map(row => ({
    row,
    cards: dashboard.cards.filter(c => c.row === row && !radarCodes.has(c.code)),
  }));
  const conclusion = buildConclusion(dashboard, radar.data);

  return (
    <div className={styles.overview}>
      <SourceHealthBanner
        sources={dashboard.sources}
        sourceName={liqSourceName}
        running={syncRunning}
        onRetry={source => onRetrySource(source as SyncSource)}
      />

      <section className={styles.banner} data-status={conclusion.status} aria-label="结论">
        <div className={styles.conclusionRow}>
          <span className={styles.conclusionLabel}>当前判断</span>
          <div className={styles.conclusionBody}>
            <span className={styles.verdict}>
              {STATUS_EMOJI[conclusion.status]} {conclusion.verdict}
            </span>
            {conclusion.radar ? (
              <button
                type="button"
                className={styles.radarInline}
                data-level={radar.data?.stage.level}
                onClick={onOpenQe}
                title="查看放水雷达"
              >
                {conclusion.radar} →
              </button>
            ) : radar.isError ? (
              <span className={styles.radarInlineError}>
                放水雷达加载失败：{getErrorMessage(radar.error, '未知错误')}
                <button type="button" className={styles.linkButton} onClick={() => void radar.refetch()}>
                  重试
                </button>
              </span>
            ) : (
              <span className={styles.muted}>放水雷达计算中…</span>
            )}
          </div>
        </div>
        <div className={styles.conclusionRow}>
          <span className={styles.conclusionLabel}>主要驱动</span>
          <div className={styles.conclusionBody}>
            {conclusion.drivers.length === 0 ? (
              <span className={styles.muted}>五项核心指标均未亮红 / 黄灯</span>
            ) : (
              conclusion.drivers.map(d => (
                <span key={d.text} className={styles.conclusionChip}>
                  <span className={styles.statusDot} data-status={d.status} />
                  {d.text}
                </span>
              ))
            )}
          </div>
        </div>
        <div className={styles.conclusionRow}>
          <span className={styles.conclusionLabel}>本周变化</span>
          <div className={styles.conclusionBody}>
            {conclusion.changes.length === 0 ? (
              <span className={styles.muted}>信号灯与主要金额本周无明显变化</span>
            ) : (
              conclusion.changes.map(c => (
                <span key={c.text} className={styles.conclusionChip}>
                  {c.status !== 'NONE' && <span className={styles.statusDot} data-status={c.status} />}
                  {c.text}
                </span>
              ))
            )}
          </div>
        </div>
        <div className={styles.conclusionRow}>
          <span className={styles.conclusionLabel}>上次访问以来</span>
          <div className={styles.conclusionBody}>
            {sinceVisit.since == null ? (
              <span className={styles.muted}>首次访问：下次打开时会在这里列出期间的变化</span>
            ) : (
              <>
                {sinceVisit.items.length === 0 ? (
                  <span className={styles.muted}>自 {formatVisitTime(sinceVisit.since)} 以来没有明显变化</span>
                ) : (
                  sinceVisit.items.map(c => (
                    <span key={c.text} className={styles.conclusionChip}>
                      {c.status !== 'NONE' && <span className={styles.statusDot} data-status={c.status} />}
                      {c.text}
                    </span>
                  ))
                )}
                {sinceVisit.items.length > 0 && (
                  <span className={styles.muted}>
                    （对比 {formatVisitTime(sinceVisit.since)}）
                    <button type="button" className={styles.linkButton} onClick={sinceVisit.markRead}>
                      标为已读
                    </button>
                  </span>
                )}
              </>
            )}
          </div>
        </div>
        <StatusLegend />
        <div className={styles.bannerSub}>数据截至 {dashboard.asOf ?? '—'}（各卡片注明自身日期与滞后）</div>
        <div className={styles.sources}>
          {dashboard.sources.map(s => {
            const stale = isSourceStale(s, today);
            return (
              <span
                key={s.source}
                className={styles.source}
                data-stale={stale}
                title={
                  s.lastSuccessAt ? `最近成功同步：${s.lastSuccessAt.replace('T', ' ').slice(0, 16)}` : '尚未成功同步'
                }
              >
                {liqSourceName(s.source)}：{s.latestObsDate ?? '无数据'}
                {s.lastStatus && s.lastStatus !== 'SUCCESS'
                  ? `（${SOURCE_STATUS_TEXT[s.lastStatus] ?? s.lastStatus}）`
                  : ''}
              </span>
            );
          })}
        </div>
      </section>

      {initializing && <div className={styles.notice}>正在初始化历史数据（约 1–3 分钟），完成后会自动刷新…</div>}
      {(dashboard.warnings ?? []).map(w => (
        <div key={w} className={styles.notice} data-tone="warn" role="status">
          ⚠ {w}
        </div>
      ))}
      {!dashboard.fredConfigured && (
        <div className={styles.notice} data-tone="warn">
          未配置 FRED API Key：IORB、准备金、银行总资产等指标暂不可用。请到首页 ⚙ 设置中填写。
        </div>
      )}

      {/* The card rows wait for the radar so its cards can be left out without the grid jumping (L-U4). */}
      {radar.isLoading && <SkeletonCards count={6} />}
      {!radar.isLoading &&
        rows.map(
          ({ row, cards }) =>
            cards.length > 0 && (
              <section key={row}>
                <h3 className={styles.rowTitle}>{ROW_TITLES[row]}</h3>
                <div className={styles.cardGrid}>
                  {cards.map(card => (
                    <IndicatorCard key={card.code} card={card} onOpen={onOpenTrend} />
                  ))}
                </div>
              </section>
            ),
        )}

      {onRadar.length > 0 && (
        <section className={styles.radarLinks}>
          <span className={styles.muted}>以下指标在放水雷达页查看：</span>
          {onRadar.map(card => (
            <button
              key={card.code}
              type="button"
              className={styles.radarLink}
              data-status={card.status}
              onClick={onOpenQe}
              title={`${card.name}：在放水雷达页查看`}
            >
              <span className={styles.statusDot} data-status={card.status} />
              {card.name}
            </button>
          ))}
          <button type="button" className={styles.radarLink} onClick={onOpenQe}>
            前往放水雷达 →
          </button>
        </section>
      )}
    </div>
  );
}
