package com.stockcard.service.marketvaluation;

import com.stockcard.entity.MvFactsetReport;
import com.stockcard.entity.MvFetchLog;
import com.stockcard.repository.MvFactsetReportRepository;
import com.stockcard.repository.MvFetchLogRepository;
import com.stockcard.repository.MvObservationRepository;
import com.stockcard.service.common.FetchLogStore;
import com.stockcard.service.common.MarketDates;
import com.stockcard.service.common.ObservationWriter;
import com.stockcard.service.common.SourceHealth;
import com.stockcard.service.common.SyncRunner;
import com.stockcard.service.common.SyncRunner.Job;
import com.stockcard.service.common.SyncRunner.Outcome;
import com.stockcard.service.common.SyncRunner.Range;
import com.stockcard.service.common.SyncRunner.Trigger;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Entry points of the market valuation sync (design §5.4): what to sync and how, on the shared {@link SyncRunner}. The FactSet
 * week planning lives in {@link FactsetBackfillPlanner}, the timers in {@link MvSyncScheduler}, the fetch log in a
 * {@link FetchLogStore} and the upserts in an {@link ObservationWriter} (V-B1).
 */
@Service
public class MvSyncService {

    private static final Logger log = LoggerFactory.getLogger(MvSyncService.class);

    /** {@code consecutiveFailures} ≥ 2 puts a "retry this source" banner on the overview (C4). */
    public record SourceStatus(
            String source,
            LocalDateTime lastSuccessAt,
            String lastStatus,
            LocalDate latestObsDate,
            int consecutiveFailures,
            String lastError) {}

    public record RefreshResult(boolean triggered, LocalDateTime lastSuccessAt) {}

    static final String INTERRUPTED_MESSAGE = SyncRunner.INTERRUPTED_MESSAGE;
    static final Duration NOT_FOUND_RETRY_AFTER = FactsetBackfillPlanner.NOT_FOUND_RETRY_AFTER;

    private static final int DAILY_LOOKBACK_DAYS = 10;
    static final int SLOW_LOOKBACK_YEARS = 2;
    private static final int MAX_MESSAGE = 1000;
    private static final Duration CATCH_UP_AFTER = Duration.ofHours(12);
    private static final Duration MAX_SOURCE_DURATION = Duration.ofMinutes(15);
    /** FactSet stops starting new weeks after this, well inside {@link #MAX_SOURCE_DURATION}; the rest waits for the next run. */
    static final Duration FACTSET_BUDGET = Duration.ofMinutes(12);

    private static final Duration RETRY_DELAY = Duration.ofSeconds(30);
    private static final Duration BACKOFF_BASE = Duration.ofHours(1);
    private static final Duration BACKOFF_CAP = Duration.ofHours(12);
    private static final int MAX_AUTO_FULL_PER_DAY = 2;
    private static final int HEALTH_ROWS = 10;
    private static final LocalDate FRED_HISTORY_START = LocalDate.of(1945, 1, 1);
    private static final List<String> SUCCESS_STATUSES = List.of("SUCCESS", "PARTIAL");
    /** FactSet last: it is the slowest and its history back-fills over several runs. */
    private static final List<MvSource> ORDER =
            List.of(MvSource.YAHOO, MvSource.MULTPL, MvSource.SHILLER, MvSource.WPR, MvSource.FRED, MvSource.FACTSET);

    private final List<MvSourceClient> clients;
    private final FactsetClient factset;
    private final TransactionTemplate tx;
    private final MvObservationRepository obsRepo;
    private final MvFactsetReportRepository factsetRepo;
    private final ApplicationEventPublisher events;
    private final LocalDate priceHistoryStart;
    private final Duration staleAfter;
    private final boolean enabled;
    private final Clock clock;
    private final FactsetBackfillPlanner planner;
    private final FetchLogStore<MvFetchLog> store;
    private final ObservationWriter writer;
    private final SyncRunner runner;

    @Autowired
    public MvSyncService(
            List<MvSourceClient> clients,
            FactsetClient factset,
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            MvFetchLogRepository logRepo,
            MvObservationRepository obsRepo,
            MvFactsetReportRepository factsetRepo,
            ApplicationEventPublisher events,
            @Qualifier("marketValuationSyncExecutor") ExecutorService executor,
            @Value("${app.market-valuation.price-history-start:1990-01-01}") String priceHistoryStart,
            @Value("${app.market-valuation.factset-history-start:2017-01-06}") String factsetHistoryStart,
            @Value("${app.market-valuation.factset-max-per-run:60}") int factsetMaxPerRun,
            @Value("${app.market-valuation.stale-after:6h}") Duration staleAfter,
            @Value("${app.market-valuation.enabled:true}") boolean enabled,
            Clock clock) {
        this(
                clients,
                factset,
                jdbc,
                txManager,
                logRepo,
                obsRepo,
                factsetRepo,
                events,
                executor,
                LocalDate.parse(priceHistoryStart),
                LocalDate.parse(factsetHistoryStart),
                factsetMaxPerRun,
                staleAfter,
                enabled,
                clock);
    }

    MvSyncService(
            List<MvSourceClient> clients,
            FactsetClient factset,
            JdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            MvFetchLogRepository logRepo,
            MvObservationRepository obsRepo,
            MvFactsetReportRepository factsetRepo,
            ApplicationEventPublisher events,
            ExecutorService executor,
            LocalDate priceHistoryStart,
            LocalDate factsetHistoryStart,
            int factsetMaxPerRun,
            Duration staleAfter,
            boolean enabled,
            Clock clock) {
        this.clients = clients.stream()
                .sorted(Comparator.comparingInt(c -> ORDER.indexOf(c.source())))
                .toList();
        this.factset = factset;
        this.tx = new TransactionTemplate(txManager);
        this.obsRepo = obsRepo;
        this.factsetRepo = factsetRepo;
        this.events = events;
        this.priceHistoryStart = priceHistoryStart;
        this.staleAfter = staleAfter;
        this.enabled = enabled;
        this.clock = clock;
        this.planner = new FactsetBackfillPlanner(factsetRepo, factsetHistoryStart, factsetMaxPerRun, clock);
        this.store = new FetchLogStore<>(logRepo, MvFetchLog::new, jdbc, "mv_fetch_log");
        this.writer = new ObservationWriter(jdbc, txManager, "mv_observation", true, clock);
        this.runner = new SyncRunner(
                "market-valuation", executor, clock, store, MAX_SOURCE_DURATION, RETRY_DELAY, this::publishFinished);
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

    // ---- entry points ----

    /** Starts a sync on the background worker and returns its run id at once; 409 if one is already running. */
    public String triggerAsync(FetchMode mode, MvSource source) {
        return runner.startAsync(mode.name(), Trigger.MANUAL, jobs(select(mode, source), null));
    }

    /** Runs a sync on the calling thread; 409 if one is already running. */
    public void sync(FetchMode mode, MvSource source) {
        runner.runNow(mode.name(), Trigger.MANUAL, jobs(select(mode, source), null));
    }

    /** A plausible range for a hand-entered forward PE; FactSet's history since 2000 stays between about 10 and 25. */
    static final double MANUAL_FWD_PE_MIN = 5;

    static final double MANUAL_FWD_PE_MAX = 60;

    /**
     * The manual fallback for a week FactSet could not provide (V-U6): writes {@code FS_FWD_PE} on the report date (the booked one,
     * else {@code reportDate}, else the Friday) and books the week as MANUAL so the back-fill leaves it alone. A PARSED week that only
     * lacked the forward PE stays PARSED with the field no longer listed as missing. An explicit retry still reads the PDF again.
     */
    public MvFactsetReport saveFactsetManual(LocalDate weekFriday, double forwardPe, LocalDate reportDate) {
        if (weekFriday.getDayOfWeek() != DayOfWeek.FRIDAY) throw new IllegalArgumentException("weekFriday 必须是周五");
        if (weekFriday.isAfter(MarketDates.today(clock))) throw new IllegalArgumentException("weekFriday 不能晚于今天");
        if (weekFriday.isBefore(planner.historyStart()))
            throw new IllegalArgumentException("weekFriday 早于 FactSet 历史起点 " + planner.historyStart());
        if (!Double.isFinite(forwardPe) || forwardPe < MANUAL_FWD_PE_MIN || forwardPe > MANUAL_FWD_PE_MAX) {
            throw new IllegalArgumentException(
                    "远期 PE 应在 " + (int) MANUAL_FWD_PE_MIN + " 到 " + (int) MANUAL_FWD_PE_MAX + " 之间");
        }
        if (reportDate != null && (reportDate.isAfter(weekFriday) || reportDate.isBefore(weekFriday.minusDays(6)))) {
            throw new IllegalArgumentException("reportDate 必须在该周内");
        }
        MvFactsetReport existing = factsetRepo.findById(weekFriday).orElse(null);
        if (existing != null
                && "PARSED".equals(existing.getStatus())
                && (existing.getMissingFields() == null
                        || !List.of(existing.getMissingFields().split(",")).contains("FS_FWD_PE"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该周报告已解析出远期 PE，无需手动录入");
        }
        MvFactsetReport saved = tx.execute(status -> {
            MvFactsetReport row = factsetRepo.findById(weekFriday).orElse(null);
            boolean parsed = row != null && "PARSED".equals(row.getStatus());
            LocalDate date = row != null && row.getReportDate() != null
                    ? row.getReportDate()
                    : reportDate != null ? reportDate : weekFriday;
            writer.write(
                    MvSource.FACTSET.name(),
                    Map.of("FS_FWD_PE", List.of(new MvPoint(date, forwardPe, false))),
                    p -> new ObservationWriter.Obs(p.date(), p.value(), p.estimate()));
            String note = "远期 PE " + forwardPe + " 为手动录入";
            if (parsed) {
                List<String> missing =
                        new ArrayList<>(List.of(row.getMissingFields().split(",")));
                missing.remove("FS_FWD_PE");
                row.setMissingFields(missing.isEmpty() ? null : String.join(",", missing));
            } else {
                if (row == null) {
                    row = new MvFactsetReport();
                    row.setWeekFriday(weekFriday);
                }
                row.setStatus(FactsetBackfillPlanner.MANUAL);
                row.setReportDate(date);
                row.setMissingFields(null);
                row.setParserVersion(FactsetClient.PARSER_VERSION);
            }
            String message = row.getMessage() == null || row.getMessage().isBlank() || !parsed
                    ? note
                    : row.getMessage() + "；" + note;
            row.setMessage(message.length() > MAX_MESSAGE ? message.substring(0, MAX_MESSAGE) : message);
            row.setFetchedAt(LocalDateTime.now(clock));
            return factsetRepo.save(row);
        });
        events.publishEvent(new MvManualDataChangedEvent("FS_FWD_PE"));
        return saved;
    }

    /** Forgets the bookkeeping of one FactSet week and processes just that week again. */
    public String retryFactsetWeek(LocalDate weekFriday) {
        if (weekFriday.getDayOfWeek() != DayOfWeek.FRIDAY) throw new IllegalArgumentException("weekFriday 必须是周五");
        if (weekFriday.isAfter(MarketDates.today(clock))) throw new IllegalArgumentException("weekFriday 不能晚于今天");
        return runner.startAsync(
                FetchMode.INCREMENTAL.name(),
                Trigger.MANUAL,
                jobs(Map.of(MvSource.FACTSET, FetchMode.INCREMENTAL), weekFriday));
    }

    private Map<MvSource, FetchMode> select(FetchMode mode, MvSource source) {
        Map<MvSource, FetchMode> out = new LinkedHashMap<>();
        if (source == null) {
            ORDER.stream().filter(this::available).forEach(s -> out.put(s, mode));
        } else if (available(source)) {
            out.put(source, mode);
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该数据源不支持同步：" + source);
        }
        return out;
    }

    private boolean available(MvSource source) {
        return source == MvSource.FACTSET || clients.stream().anyMatch(c -> c.source() == source);
    }

    /** One job per selected source, in {@link #ORDER}; {@code retryWeek} restricts FactSet to that week (and forgets its bookkeeping). */
    private List<Job> jobs(Map<MvSource, FetchMode> modes, LocalDate retryWeek) {
        List<Job> out = new ArrayList<>();
        for (MvSource source : ORDER) {
            FetchMode mode = modes.get(source);
            if (mode == null) continue;
            if (source == MvSource.FACTSET) {
                out.add(factsetJob(mode, retryWeek));
                continue;
            }
            MvSourceClient client = clients.stream()
                    .filter(c -> c.source() == source)
                    .findFirst()
                    .orElse(null);
            if (client == null) continue;
            out.add(new Job(
                    source.name(),
                    mode.name(),
                    today -> new Range(resolveFrom(source, mode), today),
                    (range, steps) -> {
                        MvFetchResult result = client.fetchDetailed(range.from(), range.to(), mode, steps::onStep);
                        MvIntegrityCheck.Result checked = MvIntegrityCheck.check(
                                source,
                                range.from(),
                                range.to(),
                                result.points(),
                                storedFor(result.points().keySet(), range.from(), range.to()));
                        int rows = writer.write(
                                source.name(),
                                checked.points(),
                                p -> new ObservationWriter.Obs(p.date(), p.value(), p.estimate()));
                        List<String> warnings = new ArrayList<>(result.warnings());
                        warnings.addAll(checked.warnings());
                        if (!checked.warnings().isEmpty()) log.warn("{} integrity: {}", source, checked.warnings());
                        return new Outcome(rows, warnings, null);
                    }));
        }
        return out;
    }

    /** What is already stored for each fetched code, from a year before {@code from} (so a gap before the new rows shows) to {@code to}. */
    private Map<String, List<MvPoint>> storedFor(java.util.Set<String> codes, LocalDate from, LocalDate to) {
        Map<String, List<MvPoint>> out = new HashMap<>();
        for (String code : codes) {
            out.put(
                    code,
                    obsRepo.findRange(code, from.minusDays(400), to).stream()
                            .map(o -> new MvPoint(o.getObsDate(), o.getObsValue(), o.isEstimate()))
                            .toList());
        }
        return out;
    }

    /** The weeks are planned when the job starts, so a retry after a network error carries on from the bookkeeping. */
    private Job factsetJob(FetchMode mode, LocalDate retryWeek) {
        return new Job(
                MvSource.FACTSET.name(),
                mode.name(),
                today -> new Range(planner.historyStart(), today),
                (range, steps) -> {
                    List<LocalDate> weeks;
                    if (retryWeek != null) {
                        factsetRepo.deleteById(retryWeek);
                        weeks = List.of(retryWeek);
                    } else {
                        weeks = planner.plan(mode, range.to());
                    }
                    if (weeks.isEmpty()) return new Outcome(0, List.of(), "没有待处理的周");
                    int[] counts = new int[4]; // rows, parsed, not found, parse failed
                    String knownFile = factsetRepo
                            .findFirstByStatusOrderByWeekFridayDesc("PARSED")
                            .map(MvFactsetReport::getFileName)
                            .orElse(null);
                    int done = factset.fetchWeeks(
                            weeks,
                            steps::onStep,
                            result -> counts[0] += tx.execute(status -> storeWeek(result, counts)),
                            knownFile,
                            FACTSET_BUDGET);
                    List<String> warnings = counts[3] > 0 ? List.of(counts[3] + " 周解析失败（可在设置页重试）") : List.of();
                    String summary = "处理 " + done + " 周：解析 " + counts[1] + "，未找到 " + counts[2] + "，失败 " + counts[3];
                    if (done < weeks.size()) {
                        summary += "（计划 " + weeks.size() + " 周，达到本轮 " + FACTSET_BUDGET.toMinutes() + " 分钟上限，其余下次继续）";
                    }
                    return new Outcome(counts[0], warnings, summary);
                });
    }

    /**
     * Writes one week's observations and its bookkeeping row; returns the observation rows written. A week that was PARSED
     * before and now comes back NOT_FOUND / PARSE_FAILED (re-read for a newer parser) keeps its old row and values.
     */
    private int storeWeek(FactsetClient.WeekResult result, int[] counts) {
        MvFactsetReport previous = factsetRepo.findById(result.weekFriday()).orElse(null);
        if (previous != null && "PARSED".equals(previous.getStatus()) && !"PARSED".equals(result.status())) {
            previous.setParserVersion(FactsetClient.PARSER_VERSION);
            factsetRepo.save(previous);
            if ("NOT_FOUND".equals(result.status())) counts[2]++;
            else counts[3]++;
            return 0;
        }
        int rows = 0;
        switch (result.status()) {
            case "PARSED" -> {
                counts[1]++;
                Map<String, List<MvPoint>> points = new LinkedHashMap<>();
                result.values()
                        .forEach((code, value) -> points.put(
                                code,
                                List.of(new MvPoint(
                                        result.reportDate(),
                                        value,
                                        result.estimated().contains(code)))));
                rows = writer.write(
                        MvSource.FACTSET.name(),
                        points,
                        p -> new ObservationWriter.Obs(p.date(), p.value(), p.estimate()));
            }
            case "NOT_FOUND" -> counts[2]++;
            default -> counts[3]++;
        }
        MvFactsetReport row = new MvFactsetReport();
        row.setWeekFriday(result.weekFriday());
        row.setReportDate(result.reportDate());
        row.setFileName(result.fileName());
        row.setStatus(result.status());
        row.setFiscalQuarter(result.fiscalQuarter());
        row.setMessage(
                result.message() == null
                        ? null
                        : result.message().length() > MAX_MESSAGE
                                ? result.message().substring(0, MAX_MESSAGE) + "…"
                                : result.message());
        row.setMissingFields(
                "PARSED".equals(result.status()) && !result.missing().isEmpty()
                        ? String.join(",", result.missing())
                        : null);
        row.setParserVersion(FactsetClient.PARSER_VERSION);
        row.setFetchedAt(LocalDateTime.now(clock));
        factsetRepo.save(row);
        return rows;
    }

    private void publishFinished(SyncRunner.RunSummary run) {
        events.publishEvent(new MvSyncFinishedEvent(run.runId(), FetchMode.valueOf(run.mode()), run.failedSources()));
    }

    // ---- status ----

    public List<MvFetchLog> recentLogs() {
        return store.recent();
    }

    /** One grouped query each for the log rows, the last successes and the newest observations (V-B2). */
    public List<SourceStatus> sourceStatuses() {
        Map<String, List<FetchLogStore.Row>> recent = store.recentBySource(HEALTH_ROWS);
        Map<String, SourceHealth> health = FetchLogStore.health(recent);
        Map<String, LocalDateTime> lastSuccess = store.lastFinishedBySource(SUCCESS_STATUSES);
        Map<String, LocalDate> latest = new HashMap<>();
        for (Object[] row : obsRepo.maxObsDateBySourceGrouped()) latest.put((String) row[0], (LocalDate) row[1]);
        return ORDER.stream()
                .filter(this::available)
                .map(s -> {
                    List<FetchLogStore.Row> rows = recent.getOrDefault(s.name(), List.of());
                    SourceHealth h = health.getOrDefault(s.name(), SourceHealth.of(List.of()));
                    return new SourceStatus(
                            s.name(),
                            lastSuccess.get(s.name()),
                            rows.isEmpty() ? null : rows.get(0).status(),
                            latest.get(s.name()),
                            h.consecutiveFailures(),
                            h.lastError());
                })
                .toList();
    }

    public Optional<LocalDateTime> lastSuccessAt() {
        return store.lastFinished(SUCCESS_STATUSES);
    }

    /** Opening the page: sync now only when the last success is older than {@code stale-after} and nothing is running. */
    public RefreshResult refreshIfStale() {
        LocalDateTime last = lastSuccessAt().orElse(null);
        if (runner.isRunning()) return new RefreshResult(false, last);
        boolean stale = last == null || last.isBefore(LocalDateTime.now(clock).minus(staleAfter));
        if (!stale) return new RefreshResult(false, last);
        try {
            triggerAsync(hasData() ? FetchMode.INCREMENTAL : FetchMode.FULL, null);
            return new RefreshResult(true, last);
        } catch (ResponseStatusException e) {
            return new RefreshResult(false, last);
        }
    }

    /** EXISTS rather than count(): the table holds hundreds of thousands of rows (V-B2). */
    public boolean hasData() {
        return obsRepo.findFirstBy().isPresent();
    }

    public Map<String, Integer> factsetProgress() {
        return planner.progress(MarketDates.today(clock));
    }

    /** Per-field hit rates over the newest PARSED weeks, for the FactSet bookkeeping on the settings page (V-D4). */
    public List<FactsetFieldStats.FieldStat> factsetFieldStats() {
        return FactsetFieldStats.of(factsetRepo.findByStatusOrderByWeekFridayDesc(
                "PARSED", org.springframework.data.domain.PageRequest.of(0, FactsetFieldStats.WINDOW_WEEKS)));
    }

    List<LocalDate> planFactsetWeeks(FetchMode mode, LocalDate today) {
        return planner.plan(mode, today);
    }

    // ---- timers (called by MvSyncScheduler) ----

    public void scheduledSync() {
        if (!enabled) return;
        startQuietly(select(FetchMode.INCREMENTAL, null), Trigger.SCHEDULED);
    }

    /** Runs shortly after start-up and then hourly; see {@link #catchUpPlan()}. */
    public void catchUpIfDue() {
        if (!enabled || runner.isRunning()) return;
        Map<MvSource, FetchMode> plan = catchUpPlan();
        if (!plan.isEmpty()) startQuietly(plan, Trigger.CATCH_UP);
    }

    /**
     * FULL for everything when nothing is stored; FULL for a single source that has no data at all (at most twice a day, L-B4);
     * every source when the last success is older than 12h; otherwise the sources whose last run FAILED and whose back-off has
     * expired (V-B4), plus the next batch of FactSet history while that back-fill is unfinished.
     */
    Map<MvSource, FetchMode> catchUpPlan() {
        if (!hasData()) return select(FetchMode.FULL, null);
        LocalDateTime now = LocalDateTime.now(clock);
        boolean stale =
                lastSuccessAt().map(t -> t.isBefore(now.minus(CATCH_UP_AFTER))).orElse(true);
        Map<String, SourceHealth> health = FetchLogStore.health(store.recentBySource(HEALTH_ROWS));
        LocalDateTime dayStart = now.toLocalDate().atStartOfDay();

        Map<MvSource, FetchMode> plan = new LinkedHashMap<>();
        for (MvSource source : ORDER) {
            if (!available(source)) continue;
            boolean failingDue = health.getOrDefault(source.name(), SourceHealth.of(List.of()))
                    .retryDue(now, BACKOFF_BASE, BACKOFF_CAP);
            if (source != MvSource.FACTSET
                    && !obsRepo.existsBySource(source.name())
                    && store.countStarted(source.name(), FetchMode.FULL.name(), dayStart) < MAX_AUTO_FULL_PER_DAY) {
                plan.put(source, FetchMode.FULL);
            } else if (stale || failingDue) {
                plan.put(source, FetchMode.INCREMENTAL);
            } else if (source == MvSource.FACTSET && planner.incomplete(MarketDates.today(clock))) {
                plan.put(source, FetchMode.INCREMENTAL);
            }
        }
        return plan;
    }

    private void startQuietly(Map<MvSource, FetchMode> modes, Trigger trigger) {
        FetchMode headline = modes.containsValue(FetchMode.FULL) ? FetchMode.FULL : FetchMode.INCREMENTAL;
        try {
            runner.startAsync(headline.name(), trigger, jobs(modes, null));
        } catch (ResponseStatusException e) {
            log.info("Market valuation sync skipped: {}", e.getReason());
        } catch (RuntimeException e) {
            log.error("Could not start market valuation sync", e);
        }
    }

    // ---- ranges ----

    /**
     * Where a source's fetch starts: FULL = its history start; INCREMENTAL = the oldest "latest stored date minus a look-back"
     * over the series it feeds (10 days for daily data, 2 years for the slow, revisable monthly / quarterly series).
     */
    LocalDate resolveFrom(MvSource source, FetchMode mode) {
        LocalDate start = source == MvSource.FRED ? FRED_HISTORY_START : priceHistoryStart;
        if (mode == FetchMode.FULL) return start;
        LocalDate from = null;
        for (MvSeries s : MvSeries.rawOf(source)) {
            LocalDate latest = obsRepo.maxObsDate(s.code());
            LocalDate candidate = latest == null
                    ? start
                    : s.frequency() == MvSeries.Frequency.DAILY
                            ? latest.minusDays(DAILY_LOOKBACK_DAYS)
                            : latest.minusYears(SLOW_LOOKBACK_YEARS);
            if (from == null || candidate.isBefore(from)) from = candidate;
        }
        if (from == null || from.isBefore(start)) return start;
        return from;
    }
}
