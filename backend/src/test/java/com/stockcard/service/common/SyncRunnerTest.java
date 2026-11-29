package com.stockcard.service.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockcard.service.common.SyncRunner.Job;
import com.stockcard.service.common.SyncRunner.Outcome;
import com.stockcard.service.common.SyncRunner.Range;
import com.stockcard.service.common.SyncRunner.RunSummary;
import com.stockcard.service.common.SyncRunner.SourceResult;
import com.stockcard.service.common.SyncRunner.Trigger;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SyncRunnerTest {

    /** 2026-11-22 03:00 UTC: already the 22nd in Shanghai, still the 21st in New York. */
    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-22T03:00:00Z"));

    private final MemoryStore store = new MemoryStore();
    private final List<RunSummary> finished = new ArrayList<>();

    private SyncRunner runner() {
        return new SyncRunner(
                "test", Runnable::run, clock, store, Duration.ofMinutes(15), Duration.ZERO, finished::add);
    }

    private static Job job(String source, SyncRunner.Work work) {
        return new Job(source, "INCREMENTAL", today -> new Range(today.minusDays(10), today), work);
    }

    @Test
    void everySourceGetsItsStatusAndTheRunIsSummarisedUnderOneId() {
        SyncRunner runner = runner();
        String runId = runner.runNow(
                "INCREMENTAL",
                Trigger.MANUAL,
                List.of(
                        job("A", (r, s) -> Outcome.rows(3)),
                        job("B", (r, s) -> new Outcome(2, List.of("X: HTTP 500"), null)),
                        job("C", (r, s) -> {
                            throw new MissingApiKeyException("未配置 Key");
                        }),
                        job("D", (r, s) -> {
                            throw new IllegalStateException("boom");
                        })));

        assertThat(store.rows).extracting(r -> r.runId).containsOnly(runId);
        assertThat(store.rows).extracting(r -> r.status).containsExactly("SUCCESS", "PARTIAL", "SKIPPED", "FAILED");
        RunSummary summary = finished.get(0);
        assertThat(summary.runId()).isEqualTo(runId);
        assertThat(summary.running()).isFalse();
        assertThat(summary.trigger()).isEqualTo("MANUAL");
        assertThat(summary.counts())
                .containsEntry("SUCCESS", 1)
                .containsEntry("PARTIAL", 1)
                .containsEntry("SKIPPED", 1)
                .containsEntry("FAILED", 1);
        assertThat(summary.failedSources()).containsExactly("D");
        assertThat(summary.sources()).extracting(SourceResult::rows).containsExactly(3, 2, 0, 0);
        assertThat(runner.currentRun()).isEqualTo(summary);
        assertThat(runner.isRunning()).isFalse();
    }

    @Test
    void theRangeIsResolvedWhenTheSourceStartsOnTheNewYorkDate() {
        List<Range> seen = new ArrayList<>();
        runner().runNow("INCREMENTAL", Trigger.MANUAL, List.of(job("A", (r, s) -> {
            seen.add(r);
            return Outcome.rows(0);
        })));

        assertThat(seen).containsExactly(new Range(LocalDate.of(2026, 11, 11), LocalDate.of(2026, 11, 21)));
        assertThat(store.rows.get(0).to).isEqualTo(LocalDate.of(2026, 11, 21));
    }

    @Test
    void aFailedSourceIsRetriedOnceAndASuccessfulRetryIsASuccess() {
        AtomicInteger calls = new AtomicInteger();
        runner().runNow("INCREMENTAL", Trigger.MANUAL, List.of(job("A", (r, s) -> {
            if (calls.incrementAndGet() == 1) throw new IllegalStateException("HTTP 502 from x");
            return Outcome.rows(5);
        })));

        assertThat(calls).hasValue(2);
        assertThat(store.rows).hasSize(1); // one row per source, not per attempt: the failure streak stays meaningful
        assertThat(store.rows.get(0).status).isEqualTo("SUCCESS");
        assertThat(store.rows.get(0).message).contains("重试成功").contains("HTTP 502");
    }

    @Test
    void aSourceFailingTwiceIsFailedWithBothReasons() {
        AtomicInteger calls = new AtomicInteger();
        runner().runNow("INCREMENTAL", Trigger.MANUAL, List.of(job("A", (r, s) -> {
            throw new IllegalStateException(calls.incrementAndGet() == 1 ? "first" : "second");
        })));

        assertThat(calls).hasValue(2);
        assertThat(store.rows.get(0).status).isEqualTo("FAILED");
        assertThat(store.rows.get(0).message).isEqualTo("second；首次失败：first");
    }

    @Test
    void aCatchUpRunDoesNotRetryWithinTheRun() {
        AtomicInteger calls = new AtomicInteger();
        runner().runNow("INCREMENTAL", Trigger.CATCH_UP, List.of(job("A", (r, s) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("down");
        })));

        assertThat(calls).hasValue(1);
        assertThat(store.rows.get(0).status).isEqualTo("FAILED");
    }

    @Test
    void neitherAMissingKeyNorATimeoutIsRetried() {
        AtomicInteger keyCalls = new AtomicInteger();
        AtomicInteger slowCalls = new AtomicInteger();
        runner().runNow(
                        "INCREMENTAL",
                        Trigger.MANUAL,
                        List.of(
                                job("KEY", (r, s) -> {
                                    keyCalls.incrementAndGet();
                                    throw new MissingApiKeyException("no key");
                                }),
                                job("SLOW", (r, s) -> {
                                    slowCalls.incrementAndGet();
                                    clock.advance(Duration.ofMinutes(16));
                                    s.onStep(2, 9, "page 2");
                                    return Outcome.rows(1);
                                })));

        assertThat(keyCalls).hasValue(1);
        assertThat(slowCalls).hasValue(1);
        assertThat(store.rows.get(1).status).isEqualTo("FAILED");
        assertThat(store.rows.get(1).message).contains("同步超时");
    }

    @Test
    void aSecondRunWhileOneIsInProgressIsRejectedAndTheLiveRunIsVisible() {
        SyncRunner runner = runner();
        List<Object> inside = new ArrayList<>();
        runner.runNow("FULL", Trigger.CATCH_UP, List.of(job("A", (r, s) -> Outcome.rows(1)), job("B", (r, s) -> {
            s.onStep(1, 4, "WRESBAL");
            inside.add(runner.currentProgress());
            inside.add(runner.currentRun());
            assertThatThrownBy(() -> runner.runNow("FULL", Trigger.MANUAL, List.of()))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("409");
            return Outcome.rows(1);
        })));

        SyncRunner.Progress progress = (SyncRunner.Progress) inside.get(0);
        assertThat(progress.source()).isEqualTo("B");
        assertThat(progress.sourceIndex()).isEqualTo(2);
        assertThat(progress.label()).isEqualTo("WRESBAL");
        RunSummary live = (RunSummary) inside.get(1);
        assertThat(live.running()).isTrue();
        assertThat(live.sources()).extracting(SourceResult::status).containsExactly("SUCCESS", "RUNNING");
        assertThat(runner.currentProgress()).isNull();
        runner.runNow("INCREMENTAL", Trigger.MANUAL, List.of()); // the lock was released
    }

    @Test
    void anErrorIsRecordedAsFailedReleasesTheLockAndPropagates() {
        SyncRunner runner = runner();
        assertThatThrownBy(() -> runner.runNow("INCREMENTAL", Trigger.MANUAL, List.of(job("A", (r, s) -> {
                    throw new StackOverflowError();
                }))))
                .isInstanceOf(StackOverflowError.class);

        assertThat(store.rows.get(0).status).isEqualTo("FAILED");
        assertThat(runner.isRunning()).isFalse();
        assertThat(finished).hasSize(1);
    }

    @Test
    void messagesAreRedactedAndCutToTheColumnSize() {
        runner().runNow("INCREMENTAL", Trigger.MANUAL, List.of(job("A", (r, s) -> {
            throw new IllegalStateException("x?api_key=SECRET " + "y".repeat(3000));
        })));

        assertThat(store.rows.get(0).message).doesNotContain("SECRET").hasSize(SyncRunner.MAX_MESSAGE);
    }

    @Test
    void aListenerFailureDoesNotEscapeTheRun() {
        SyncRunner runner =
                new SyncRunner("test", Runnable::run, clock, store, Duration.ofMinutes(15), Duration.ZERO, s -> {
                    throw new IllegalStateException("listener");
                });
        runner.runNow("INCREMENTAL", Trigger.MANUAL, List.of(job("A", (r, s) -> Outcome.rows(1))));
        assertThat(runner.isRunning()).isFalse();
    }

    @Test
    void afterARestartTheLastRunComesFromTheStoreAndLeftoverRowsAreFailed() {
        store.lastRun = Optional.of(RunSummary.of(
                "old-run", "INCREMENTAL", null, LocalDateTime.of(2026, 11, 21, 9, 0), null, false, List.of()));
        store.running = 2;
        SyncRunner runner = runner();

        runner.recoverInterrupted();

        assertThat(store.failedWith).isEqualTo(SyncRunner.INTERRUPTED_MESSAGE);
        assertThat(runner.currentRun().runId()).isEqualTo("old-run");
    }

    // ---- fakes ----

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    static final class MemoryStore implements SyncRunner.LogStore {
        static final class Entry {
            String runId, source, status, message;
            LocalDate from, to;
            int rows;
        }

        final List<Entry> rows = new ArrayList<>();
        Optional<RunSummary> lastRun = Optional.empty();
        int running;
        String failedWith;

        @Override
        public long start(String runId, String source, String mode, LocalDate from, LocalDate to, LocalDateTime at) {
            Entry e = new Entry();
            e.runId = runId;
            e.source = source;
            e.from = from;
            e.to = to;
            e.status = "RUNNING";
            rows.add(e);
            return rows.size() - 1;
        }

        @Override
        public void finish(long id, String status, int rowCount, String message, LocalDateTime at) {
            Entry e = rows.get((int) id);
            e.status = status;
            e.rows = rowCount;
            e.message = message;
        }

        @Override
        public int failRunning(String message, LocalDateTime at) {
            failedWith = message;
            return running;
        }

        @Override
        public Optional<RunSummary> lastRun() {
            return lastRun;
        }
    }
}
