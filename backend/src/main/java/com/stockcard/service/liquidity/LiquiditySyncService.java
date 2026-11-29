package com.stockcard.service.liquidity;

import com.stockcard.entity.LiquidityFetchLog;
import com.stockcard.repository.LiquidityFetchLogRepository;
import com.stockcard.repository.LiquidityObservationRepository;
import com.stockcard.service.common.FetchLogStore;
import com.stockcard.service.common.ObservationWriter;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.common.SourceHealth;
import com.stockcard.service.common.SyncRunner;
import com.stockcard.service.common.SyncRunner.Job;
import com.stockcard.service.common.SyncRunner.Outcome;
import com.stockcard.service.common.SyncRunner.Range;
import com.stockcard.service.common.SyncRunner.Trigger;
import com.stockcard.service.liquidity.qe.FedTextService;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

/**
 * Pulls the external sources into {@code liquidity_observation} (design §5.4) and the Fed texts into {@code fed_text_event}, on the
 * shared {@link SyncRunner}: one source failing never affects the others, and each run has an id that /sync/status reports (C3).
 */
@Service
public class LiquiditySyncService {

    private static final Logger log = LoggerFactory.getLogger(LiquiditySyncService.class);

    public enum Mode {
        INCREMENTAL,
        FULL
    }

    /** {@code consecutiveFailures} ≥ 2 puts a "retry this source" banner on the overview (C4). */
    public record SourceStatus(
            String source,
            LocalDateTime lastSuccessAt,
            String lastStatus,
            LocalDate latestObsDate,
            int consecutiveFailures,
            String lastError) {}

    static final String INTERRUPTED_MESSAGE = SyncRunner.INTERRUPTED_MESSAGE;

    private static final int REVISION_LOOKBACK_DAYS = 10;
    private static final Duration CATCH_UP_AFTER = Duration.ofHours(12);
    /** A single source that takes longer than this is aborted (checked between requests) so the sync can never hang for hours. */
    private static final Duration MAX_SOURCE_DURATION = Duration.ofMinutes(15);

    private static final Duration RETRY_DELAY = Duration.ofSeconds(30);
    /** Catch-up back-off of a failing source: 1h after the first failure, doubling, at most 12h (V-B4). */
    private static final Duration BACKOFF_BASE = Duration.ofHours(1);

    private static final Duration BACKOFF_CAP = Duration.ofHours(12);
    /** Automatic FULL rebuilds of one source per day (L-B4): a source that keeps failing must not re-download its history hourly. */
    private static final int MAX_AUTO_FULL_PER_DAY = 2;

    private static final int HEALTH_ROWS = 10;
    private static final String FEDTEXT = LiquiditySource.FEDTEXT.name();

    private final List<LiquiditySourceClient> clients;
    private final LiquidityFetchLogRepository logRepo;
    private final LiquidityObservationRepository obsRepo;
    private final FedTextService fedText;
    private final ApplicationEventPublisher events;
    private final LocalDate historyStart;
    private final boolean enabled;
    private final Clock clock;
    private final FetchLogStore<LiquidityFetchLog> store;
    private final ObservationWriter writer;
    private final JdbcTemplate jdbc;
    private final SyncRunner runner;

    @Autowired
    public LiquiditySyncService(
            List<LiquiditySourceClient> clients,
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            LiquidityFetchLogRepository logRepo,
            LiquidityObservationRepository obsRepo,
            FedTextService fedText,
            ApplicationEventPublisher events,
            @Qualifier("liquiditySyncExecutor") ExecutorService executor,
            @Value("${app.liquidity.history-start:2007-01-01}") String historyStart,
            @Value("${app.liquidity.enabled:true}") boolean enabled,
            Clock clock) {
        this(
                clients,
                jdbc,
                txManager,
                logRepo,
                obsRepo,
                fedText,
                events,
                executor,
                LocalDate.parse(historyStart),
                enabled,
                clock);
    }

    LiquiditySyncService(
            List<LiquiditySourceClient> clients,
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            LiquidityFetchLogRepository logRepo,
            LiquidityObservationRepository obsRepo,
            FedTextService fedText,
            ApplicationEventPublisher events,
            ExecutorService executor,
            LocalDate historyStart,
            boolean enabled,
            Clock clock) {
        this.clients = clients.stream()
                .sorted(Comparator.comparing(LiquiditySourceClient::source))
                .toList();
        this.logRepo = logRepo;
        this.obsRepo = obsRepo;
        this.fedText = fedText;
        this.events = events;
        this.historyStart = historyStart;
        this.enabled = enabled;
        this.clock = clock;
        this.store = new FetchLogStore<>(logRepo, LiquidityFetchLog::new, jdbc, "liquidity_fetch_log");
        this.writer = new ObservationWriter(jdbc, txManager, "liquidity_observation", false, clock);
        this.jdbc = jdbc;
        this.runner = new SyncRunner(
                "liquidity", executor, clock, store, MAX_SOURCE_DURATION, RETRY_DELAY, this::publishFinished);
    }

    /** Tests run without the 30 s pause before a failed source's second attempt. */
    void setRetryDelay(Duration delay) {
        runner.setRetryDelay(delay);
    }

    public boolean isRunning() {
        return runner.isRunning();
    }

    /** The step currently being worked on, or null when idle. */
    public SyncRunner.Progress currentProgress() {
        return runner.currentProgress();
    }

    /** The run in progress, otherwise the last one; null before the first run with an id. */
    public SyncRunner.RunSummary currentRun() {
        return runner.currentRun();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedRuns() {
        runner.recoverInterrupted();
    }

    /** Starts a sync on the background worker and returns its run id at once; 409 if one is already running. */
    public String triggerAsync(Mode mode) {
        return triggerAsync(mode, null);
    }

    /** As {@link #triggerAsync(Mode)}, restricted to one source when {@code source} is non-null; 400 if that source cannot be synced. */
    public String triggerAsync(Mode mode, LiquiditySource source) {
        return runner.startAsync(mode.name(), Trigger.MANUAL, jobs(select(mode, source)));
    }

    /** Runs a sync on the calling thread; 409 if one is already running. */
    public void sync(Mode mode) {
        sync(mode, null);
    }

    public void sync(Mode mode, LiquiditySource source) {
        runner.runNow(mode.name(), Trigger.MANUAL, jobs(select(mode, source)));
    }

    /** Source name -> mode, in sync order; the Fed texts run after the numeric sources, or alone for {@code ?source=FEDTEXT}. */
    private Map<String, Mode> select(Mode mode, LiquiditySource source) {
        Map<String, Mode> out = new LinkedHashMap<>();
        if (source == null) {
            clients.forEach(c -> out.put(c.source().name(), mode));
            out.put(FEDTEXT, mode);
        } else if (source == LiquiditySource.FEDTEXT) {
            out.put(FEDTEXT, mode);
        } else if (clients.stream().anyMatch(c -> c.source() == source)) {
            out.put(source.name(), mode);
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该数据源不支持同步：" + source);
        }
        return out;
    }

    private List<Job> jobs(Map<String, Mode> modes) {
        List<Job> out = new ArrayList<>();
        for (LiquiditySourceClient client : clients) {
            Mode mode = modes.get(client.source().name());
            if (mode == null) continue;
            String source = client.source().name();
            out.add(new Job(
                    source,
                    mode.name(),
                    today -> new Range(resolveFrom(client.source(), mode, today), today),
                    (range, steps) -> {
                        Map<String, List<SeriesPoint>> points = client.fetch(range.from(), range.to(), steps::onStep);
                        LocalDateTime started = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS);
                        int rows = writer.write(
                                source, points, p -> new ObservationWriter.Obs(p.date(), p.value(), false));
                        if (mode == Mode.FULL && rows > 0) {
                            int pruned = pruneNotRewritten(source, range, started, points);
                            if (pruned > 0) return new Outcome(rows, List.of(), "全量重建：删除 " + pruned + " 行本次未返回的旧观测值");
                        }
                        return Outcome.rows(rows);
                    }));
        }
        Mode textMode = modes.get(FEDTEXT);
        if (textMode != null) {
            out.add(new Job(
                    FEDTEXT,
                    textMode.name(),
                    today -> new Range(null, today),
                    (range, steps) -> Outcome.rows(fedText.sync(textMode == Mode.FULL))));
        }
        return out;
    }

    /** Listeners run on the sync thread after the lock is released (QE radar cache, alerts). */
    private void publishFinished(SyncRunner.RunSummary run) {
        events.publishEvent(new LiquiditySyncFinishedEvent(Mode.valueOf(run.mode()), run.failedSources(), run.runId()));
    }

    public List<LiquidityFetchLog> recentLogs() {
        return store.recent();
    }

    /** One grouped query each for the log rows, the last successes and the newest observations (L-B2). */
    public List<SourceStatus> sourceStatuses() {
        Map<String, List<FetchLogStore.Row>> recent = store.recentBySource(HEALTH_ROWS);
        Map<String, SourceHealth> health = FetchLogStore.health(recent);
        Map<String, LocalDateTime> lastSuccess = store.lastFinishedBySource(List.of("SUCCESS"));
        Map<String, LocalDate> latest = new HashMap<>();
        for (Object[] row : obsRepo.maxObsDateBySourceGrouped()) latest.put((String) row[0], (LocalDate) row[1]);

        List<SourceStatus> out = new ArrayList<>();
        for (LiquiditySourceClient c : clients)
            out.add(statusOf(c.source().name(), latest.get(c.source().name()), recent, health, lastSuccess));
        out.add(statusOf(FEDTEXT, fedText.latestDocDate(), recent, health, lastSuccess));
        return out;
    }

    private static SourceStatus statusOf(
            String source,
            LocalDate latest,
            Map<String, List<FetchLogStore.Row>> recent,
            Map<String, SourceHealth> health,
            Map<String, LocalDateTime> lastSuccess) {
        List<FetchLogStore.Row> rows = recent.getOrDefault(source, List.of());
        SourceHealth h = health.getOrDefault(source, SourceHealth.of(List.of()));
        return new SourceStatus(
                source,
                lastSuccess.get(source),
                rows.isEmpty() ? null : rows.get(0).status(),
                latest,
                h.consecutiveFailures(),
                h.lastError());
    }

    // ---- triggers ----

    @Scheduled(cron = "${app.liquidity.cron:0 30 9,22 * * *}", zone = "Asia/Shanghai")
    public void scheduledSync() {
        if (!enabled) return;
        startQuietly(select(Mode.INCREMENTAL, null), Trigger.SCHEDULED);
    }

    /** Runs shortly after start-up and then hourly; see {@link #catchUpPlan()}. */
    @Scheduled(
            initialDelayString = "${app.liquidity.catch-up-initial-delay-ms:120000}",
            fixedDelayString = "${app.liquidity.catch-up-interval-ms:3600000}")
    public void catchUpIfDue() {
        if (!enabled || runner.isRunning()) return;
        Map<String, Mode> plan = catchUpPlan();
        if (!plan.isEmpty()) startQuietly(plan, Trigger.CATCH_UP);
    }

    /**
     * Which sources the catch-up should sync, and how. FULL only for a source that lacks its history (nothing stored, or NY Fed
     * without SOMA_TOTAL from before the QE radar), at most twice a day (L-B4); every source when the last success is older than
     * 12h; otherwise only the sources whose last run FAILED and whose back-off has expired (V-B4).
     */
    Map<String, Mode> catchUpPlan() {
        LocalDateTime now = LocalDateTime.now(clock);
        boolean stale = store.lastFinished(List.of("SUCCESS"))
                .map(t -> t.isBefore(now.minus(CATCH_UP_AFTER)))
                .orElse(true);
        Map<String, SourceHealth> health = FetchLogStore.health(store.recentBySource(HEALTH_ROWS));
        LocalDateTime dayStart = now.toLocalDate().atStartOfDay();

        Map<String, Mode> plan = new LinkedHashMap<>();
        List<String> sources =
                new ArrayList<>(clients.stream().map(c -> c.source().name()).toList());
        sources.add(FEDTEXT);
        for (String source : sources) {
            if (needsBackfill(source)
                    && store.countStarted(source, Mode.FULL.name(), dayStart) < MAX_AUTO_FULL_PER_DAY) {
                plan.put(source, Mode.FULL);
            } else if (stale
                    || health.getOrDefault(source, SourceHealth.of(List.of()))
                            .retryDue(now, BACKOFF_BASE, BACKOFF_CAP)) {
                plan.put(source, Mode.INCREMENTAL);
            }
        }
        return plan;
    }

    /** A series added after a source was first synced: its absence means the source's history must be re-fetched once. */
    private static final Map<String, List<String>> REQUIRED_SERIES = Map.of(
            LiquiditySource.NYFED.name(), List.of("SOMA_TOTAL"),
            LiquiditySource.FRED.name(), List.of("TGA_WED", "RRP_WED"));

    private boolean needsBackfill(String source) {
        if (source.equals(FEDTEXT)) return fedText.latestDocDate() == null;
        if (!obsRepo.existsBySource(source)) return true;
        return REQUIRED_SERIES.getOrDefault(source, List.of()).stream()
                .anyMatch(code -> !obsRepo.existsBySeriesCode(code));
    }

    private void startQuietly(Map<String, Mode> modes, Trigger trigger) {
        Mode headline = modes.containsValue(Mode.FULL) ? Mode.FULL : Mode.INCREMENTAL;
        try {
            runner.startAsync(headline.name(), trigger, jobs(modes));
        } catch (ResponseStatusException e) {
            log.info("Liquidity sync skipped: {}", e.getReason());
        } catch (RuntimeException e) {
            log.error("Could not start liquidity sync", e);
        }
    }

    // ---- ranges ----

    /**
     * After a FULL rebuild, deletes the rows of this source that the rebuild did not rewrite (L-D8). Same end state as
     * delete-then-insert for what the source still serves, without a window where the data is gone, and without losing history the
     * source no longer serves:
     * <ul>
     *   <li>a returned series loses only the dates inside its own returned span (withdrawn / revised away observations); older rows
     *       stay, because some sources only serve a rolling window (FRED's ICE BofA spreads: 3 years);</li>
     *   <li>a series that is not returned at all is deleted only when the catalog no longer lists it for this source (renamed /
     *       removed); a known series missing from one response is kept.</li>
     * </ul>
     * Only called when the run wrote rows, so an empty response can never wipe a source.
     */
    int pruneNotRewritten(
            String source, Range range, LocalDateTime writtenFrom, Map<String, List<SeriesPoint>> points) {
        java.sql.Timestamp before = java.sql.Timestamp.valueOf(writtenFrom);
        String delete =
                "DELETE FROM liquidity_observation WHERE source = ? AND series_code = ? AND obs_date BETWEEN ? AND ? AND fetched_at < ?";
        int pruned = 0;
        for (Map.Entry<String, List<SeriesPoint>> e : points.entrySet()) {
            List<LocalDate> dates = e.getValue().stream()
                    .map(SeriesPoint::date)
                    .filter(java.util.Objects::nonNull)
                    .toList();
            if (dates.isEmpty()) continue;
            LocalDate min = dates.stream().min(Comparator.naturalOrder()).orElseThrow();
            LocalDate max = dates.stream().max(Comparator.naturalOrder()).orElseThrow();
            pruned += jdbc.update(
                    delete, source, e.getKey(), java.sql.Date.valueOf(min), java.sql.Date.valueOf(max), before);
        }
        List<String> untouched = jdbc.queryForList(
                "SELECT DISTINCT series_code FROM liquidity_observation WHERE source = ? "
                        + "AND obs_date BETWEEN ? AND ? AND fetched_at < ?",
                String.class,
                source,
                java.sql.Date.valueOf(range.from()),
                java.sql.Date.valueOf(range.to()),
                before);
        for (String code : untouched) {
            boolean known = LiquiditySeries.find(code)
                    .map(s -> s.source() != null && s.source().name().equals(source))
                    .orElse(false);
            if (points.containsKey(code) || known) continue;
            pruned += jdbc.update(
                    delete,
                    source,
                    code,
                    java.sql.Date.valueOf(range.from()),
                    java.sql.Date.valueOf(range.to()),
                    before);
        }
        if (pruned > 0) log.info("Liquidity FULL {}: pruned {} rows the source no longer returns", source, pruned);
        return pruned;
    }

    private LocalDate resolveFrom(LiquiditySource source, Mode mode, LocalDate today) {
        if (mode == Mode.FULL) return historyStart;
        LocalDate latest = obsRepo.maxObsDateBySource(source.name());
        if (latest == null) return historyStart;
        LocalDate from = latest.minusDays(REVISION_LOOKBACK_DAYS);
        if (from.isAfter(today)) from = today;
        return from.isBefore(historyStart) ? historyStart : from;
    }
}
