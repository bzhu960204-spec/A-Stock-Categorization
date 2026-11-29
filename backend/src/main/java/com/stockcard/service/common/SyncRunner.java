package com.stockcard.service.common;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * The sync engine both monitors share (C1). It takes a lock (one run at a time, 409 otherwise), gives the run an id (C3), runs
 * each source in order on the worker, records it in the fetch log, aborts a source after {@code maxSourceDuration}, retries a
 * failed source once after {@code retryDelay} (L-B3; not in catch-up runs, which are the back-off retries themselves), and hands the run's summary to {@code onFinished} after releasing the lock.
 * <p>
 * Run states: idle → running(runId) → per source RUNNING → SUCCESS / PARTIAL / SKIPPED / FAILED → idle. One source failing never
 * affects the others; a {@link MissingApiKeyException} means SKIPPED, a steady state rather than a failure.
 */
public final class SyncRunner {

    public enum Trigger {
        MANUAL,
        SCHEDULED,
        CATCH_UP
    }

    public static final String INTERRUPTED_MESSAGE = "同步被中断（应用重启或异常退出），未完成";
    static final int MAX_MESSAGE = 1000;

    public record Range(LocalDate from, LocalDate to) {}

    /** One source's result: rows written, parts that failed (=> PARTIAL) and an informational message. */
    public record Outcome(int rows, List<String> warnings, String info) {

        public static Outcome rows(int rows) {
            return new Outcome(rows, List.of(), null);
        }
    }

    /** Progress callback handed to the clients; it throws once the source's deadline has passed. */
    @FunctionalInterface
    public interface Steps {
        void onStep(int step, int total, String label);
    }

    @FunctionalInterface
    public interface Work {
        Outcome run(Range range, Steps steps) throws Exception;
    }

    /**
     * One source in a run. The range is resolved when the source starts (not when the run is queued), so a retry, or a source
     * further down a long run, plans against the data as it is then.
     */
    public record Job(String source, String mode, java.util.function.Function<LocalDate, Range> range, Work work) {}

    /** What the worker is doing right now: source {@code sourceIndex}/{@code sourceCount}, step {@code step}/{@code steps} (0 when unknown). */
    public record Progress(
            String source,
            int sourceIndex,
            int sourceCount,
            int step,
            int steps,
            String label,
            LocalDateTime startedAt) {}

    public record SourceResult(
            String source,
            String mode,
            String status,
            int rows,
            String message,
            LocalDateTime startedAt,
            LocalDateTime finishedAt) {}

    /** The run as /sync/status reports it; {@code counts} maps each status to its number of sources. */
    public record RunSummary(
            String runId,
            String mode,
            String trigger,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            boolean running,
            List<SourceResult> sources,
            Map<String, Integer> counts) {

        public List<String> failedSources() {
            return sources.stream()
                    .filter(s -> "FAILED".equals(s.status()))
                    .map(SourceResult::source)
                    .toList();
        }

        static RunSummary of(
                String runId,
                String mode,
                String trigger,
                LocalDateTime startedAt,
                LocalDateTime finishedAt,
                boolean running,
                List<SourceResult> sources) {
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (SourceResult s : sources) counts.merge(s.status(), 1, Integer::sum);
            return new RunSummary(runId, mode, trigger, startedAt, finishedAt, running, List.copyOf(sources), counts);
        }
    }

    /** Where a run is recorded: one row per source, written when the source starts and updated when it ends. */
    public interface LogStore {
        long start(String runId, String source, String mode, LocalDate from, LocalDate to, LocalDateTime at);

        void finish(long id, String status, int rows, String message, LocalDateTime at);

        /** Marks every RUNNING row FAILED with {@code message}; returns how many there were. */
        int failRunning(String message, LocalDateTime at);

        /** The newest run with an id, rebuilt from its rows (after a restart there is no run in memory). */
        Optional<RunSummary> lastRun();
    }

    /** Thrown by the step callback when a source has run out of time; such a source is not retried. */
    static final class TimeoutException extends IllegalStateException {
        TimeoutException(String message) {
            super(message);
        }
    }

    private final Logger log;
    private final String name;
    private final Executor executor;
    private final Clock clock;
    private final LogStore store;
    private final Consumer<RunSummary> onFinished;
    private final Duration maxSourceDuration;
    private volatile Duration retryDelay;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Progress current;
    private volatile RunSummary live;
    private volatile RunSummary last;

    public SyncRunner(
            String name,
            Executor executor,
            Clock clock,
            LogStore store,
            Duration maxSourceDuration,
            Duration retryDelay,
            Consumer<RunSummary> onFinished) {
        this.log = LoggerFactory.getLogger(SyncRunner.class.getName() + "." + name);
        this.name = name;
        this.executor = executor;
        this.clock = clock;
        this.store = store;
        this.maxSourceDuration = maxSourceDuration;
        this.retryDelay = retryDelay;
        this.onFinished = onFinished;
    }

    /** Tests set this to zero so a failing source does not wait before its second attempt. */
    public void setRetryDelay(Duration retryDelay) {
        this.retryDelay = retryDelay;
    }

    public boolean isRunning() {
        return running.get();
    }

    /** The step currently being worked on, or null when idle. */
    public Progress currentProgress() {
        return running.get() ? current : null;
    }

    /** The run in progress, otherwise the last one (from the fetch log after a restart); null when nothing has ever run with an id. */
    public RunSummary currentRun() {
        RunSummary now = live;
        if (now != null) return now;
        RunSummary done = last;
        if (done == null) {
            try {
                done = store.lastRun().orElse(null);
                last = done;
            } catch (RuntimeException e) {
                log.warn("Could not read the last {} sync run: {}", name, abbreviate(e.getMessage()));
            }
        }
        return done;
    }

    /**
     * A run killed mid-way (restart, crash) leaves its rows RUNNING forever; the in-memory lock does not survive a restart, so at
     * start-up no RUNNING row can still be alive.
     */
    public void recoverInterrupted() {
        if (running.get()) return;
        try {
            int n = store.failRunning(INTERRUPTED_MESSAGE, LocalDateTime.now(clock));
            if (n > 0) log.warn("Marked {} interrupted {} sync run(s) as FAILED", n, name);
        } catch (RuntimeException e) {
            log.warn("Could not recover interrupted {} sync runs: {}", name, abbreviate(e.getMessage()));
        }
    }

    /** Starts the run on the worker and returns its id at once; 409 if a run is in progress. */
    public String startAsync(String mode, Trigger trigger, List<Job> jobs) {
        String runId = begin(mode, trigger);
        try {
            executor.execute(() -> execute(runId, mode, trigger, jobs));
        } catch (RuntimeException e) {
            live = null;
            running.set(false);
            throw e;
        }
        return runId;
    }

    /** Runs on the calling thread; 409 if a run is in progress. */
    public String runNow(String mode, Trigger trigger, List<Job> jobs) {
        String runId = begin(mode, trigger);
        execute(runId, mode, trigger, jobs);
        return runId;
    }

    private String begin(String mode, Trigger trigger) {
        if (!running.compareAndSet(false, true)) throw new ResponseStatusException(HttpStatus.CONFLICT, "同步进行中");
        String runId = UUID.randomUUID().toString();
        live = RunSummary.of(runId, mode, trigger.name(), LocalDateTime.now(clock), null, true, List.of());
        return runId;
    }

    private void execute(String runId, String mode, Trigger trigger, List<Job> jobs) {
        LocalDateTime started = live.startedAt();
        List<SourceResult> results = new ArrayList<>();
        log.info(
                "{} sync {} started: mode={}, trigger={}, sources={}",
                name,
                runId,
                mode,
                trigger,
                jobs.stream().map(Job::source).toList());
        try {
            for (int i = 0; i < jobs.size(); i++) {
                runJob(runId, mode, trigger, started, jobs.get(i), i + 1, jobs.size(), results);
            }
        } finally {
            RunSummary summary =
                    RunSummary.of(runId, mode, trigger.name(), started, LocalDateTime.now(clock), false, results);
            last = summary;
            live = null;
            current = null;
            running.set(false);
            log.info("{} sync {} finished: {}", name, runId, summary.counts());
            try {
                onFinished.accept(summary);
            } catch (RuntimeException e) {
                // Listeners run on the sync thread after the lock is released; whatever they do must not turn into a
                // sync failure.
                log.warn("A {} sync listener failed: {}", name, abbreviate(e.getMessage()));
            }
        }
    }

    private void runJob(
            String runId,
            String mode,
            Trigger trigger,
            LocalDateTime runStarted,
            Job job,
            int index,
            int total,
            List<SourceResult> results) {
        String source = job.source();
        LocalDateTime started = LocalDateTime.now(clock);
        current = new Progress(source, index, total, 0, 0, null, started);
        Range range;
        try {
            range = job.range().apply(MarketDates.today(clock));
        } catch (RuntimeException e) {
            range = new Range(null, MarketDates.today(clock));
        }
        long id = store.start(runId, source, job.mode(), range.from(), range.to(), started);
        SourceResult row = new SourceResult(source, job.mode(), "RUNNING", 0, null, started, null);
        publish(runId, mode, trigger, runStarted, results, row);
        log.info("{} sync of {} started ({}/{}): {} ~ {}", name, source, index, total, range.from(), range.to());

        Steps steps = (step, count, label) -> {
            if (Duration.between(started, LocalDateTime.now(clock)).compareTo(maxSourceDuration) > 0) {
                throw new TimeoutException("同步超时（超过 " + maxSourceDuration.toMinutes() + " 分钟），已中止");
            }
            current = new Progress(source, index, total, step, count, label, started);
        };

        String status;
        int rows = 0;
        String message;
        String firstError = null;
        try {
            Outcome outcome;
            try {
                outcome = job.work().run(range, steps);
            } catch (MissingApiKeyException | TimeoutException e) {
                throw e;
            } catch (Exception e) {
                // A catch-up run is itself the (backed-off) retry of failing sources; retrying again would only hold
                // the lock longer.
                if (trigger == Trigger.CATCH_UP) throw e;
                firstError = describe(e);
                log.warn(
                        "{} sync of {} failed, retrying once in {}s: {}",
                        name,
                        source,
                        retryDelay.toSeconds(),
                        abbreviate(firstError));
                sleep(retryDelay);
                current = new Progress(source, index, total, 0, 0, "重试", started);
                range = job.range().apply(MarketDates.today(clock));
                outcome = job.work().run(range, steps);
            }
            boolean partial = !outcome.warnings().isEmpty();
            status = partial ? "PARTIAL" : "SUCCESS";
            rows = outcome.rows();
            message = partial ? String.join("；", outcome.warnings()) : outcome.info();
            if (firstError != null) message = join(message, "首次失败后重试成功：" + firstError);
            log.info(
                    "{} sync of {} {}: {} rows in {}s",
                    name,
                    source,
                    status,
                    rows,
                    Duration.between(started, LocalDateTime.now(clock)).toSeconds());
        } catch (MissingApiKeyException e) {
            status = "SKIPPED";
            message = e.getMessage();
            log.info("{} sync of {} skipped: {}", name, source, e.getMessage());
        } catch (Exception e) {
            status = "FAILED";
            message = describe(e);
            if (firstError != null && !firstError.equals(message)) message = join(message, "首次失败：" + firstError);
            log.warn("{} sync of {} failed: {}", name, source, abbreviate(message));
        } catch (Error e) {
            // OutOfMemoryError and friends: record the failure so the row does not stay RUNNING, then let the error
            // propagate.
            log.error("{} sync of {} aborted by an error", name, source, e);
            finish(
                    id,
                    runId,
                    mode,
                    trigger,
                    runStarted,
                    results,
                    row,
                    "FAILED",
                    0,
                    e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage()));
            throw e;
        }
        finish(id, runId, mode, trigger, runStarted, results, row, status, rows, message);
    }

    private void finish(
            long id,
            String runId,
            String mode,
            Trigger trigger,
            LocalDateTime runStarted,
            List<SourceResult> results,
            SourceResult row,
            String status,
            int rows,
            String message) {
        LocalDateTime at = LocalDateTime.now(clock);
        String safe = clean(message);
        store.finish(id, status, rows, safe, at);
        results.add(new SourceResult(row.source(), row.mode(), status, rows, safe, row.startedAt(), at));
        publish(runId, mode, trigger, runStarted, results, null);
    }

    private void publish(
            String runId,
            String mode,
            Trigger trigger,
            LocalDateTime started,
            List<SourceResult> done,
            SourceResult inProgress) {
        List<SourceResult> sources = new ArrayList<>(done);
        if (inProgress != null) sources.add(inProgress);
        live = RunSummary.of(runId, mode, trigger.name(), started, null, true, sources);
    }

    private static String describe(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String join(String a, String b) {
        return a == null || a.isBlank() ? b : a + "；" + b;
    }

    /** Redacted and cut to the fetch-log column size. */
    static String clean(String message) {
        if (message == null) return null;
        String safe = ThrottledHttp.redact(message);
        return safe.length() > MAX_MESSAGE ? safe.substring(0, MAX_MESSAGE) : safe;
    }

    private static String abbreviate(String text) {
        String safe = ThrottledHttp.redact(text);
        return safe == null || safe.length() <= 300 ? safe : safe.substring(0, 300) + "…";
    }

    private static void sleep(Duration d) {
        if (d.isZero() || d.isNegative()) return;
        try {
            Thread.sleep(d.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry");
        }
    }
}
