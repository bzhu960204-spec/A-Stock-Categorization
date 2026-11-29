package com.stockcard.service.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.service.common.SourceHealth.Attempt;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class SourceHealthTest {

    @Test
    void countsTheFailuresSinceTheLastSuccessIgnoringARunInProgress() {
        SourceHealth health = SourceHealth.of(List.of(
                new Attempt("RUNNING", null),
                new Attempt("FAILED", "HTTP 403"),
                new Attempt("FAILED", "timeout"),
                new Attempt("SUCCESS", null),
                new Attempt("FAILED", "old")));

        assertThat(health.consecutiveFailures()).isEqualTo(2);
        assertThat(health.lastError()).isEqualTo("HTTP 403");
    }

    @Test
    void aPartialSuccessOrSkipEndsTheStreak() {
        assertThat(SourceHealth.of(List.of(new Attempt("PARTIAL", null), new Attempt("FAILED", "x")))
                        .consecutiveFailures())
                .isZero();
        assertThat(SourceHealth.of(List.of(new Attempt("SKIPPED", "no key"))).lastError())
                .isNull();
    }

    @Test
    void theRetryBackOffDoublesWithEveryFailureUpToTheCap() {
        LocalDateTime failedAt = LocalDateTime.of(2026, 11, 28, 9, 0);
        Duration base = Duration.ofHours(1);
        Duration cap = Duration.ofHours(12);
        Function<Integer, SourceHealth> streak =
                n -> SourceHealth.of(java.util.Collections.nCopies(n, new Attempt("FAILED", "x", failedAt)));

        assertThat(streak.apply(1).nextRetryAt(base, cap)).contains(failedAt.plusHours(1));
        assertThat(streak.apply(2).nextRetryAt(base, cap)).contains(failedAt.plusHours(2));
        assertThat(streak.apply(3).nextRetryAt(base, cap)).contains(failedAt.plusHours(4));
        assertThat(streak.apply(5).nextRetryAt(base, cap)).contains(failedAt.plusHours(12)); // 16h capped
        assertThat(streak.apply(2).retryDue(failedAt.plusMinutes(119), base, cap))
                .isFalse();
        assertThat(streak.apply(2).retryDue(failedAt.plusHours(2), base, cap)).isTrue();
        assertThat(SourceHealth.of(List.of(new Attempt("SUCCESS", null, failedAt)))
                        .retryDue(failedAt.plusDays(1), base, cap))
                .isFalse();
    }

    @Test
    void freshnessFlagsOnlySeriesWithAnExpectedCadence() {
        LocalDate today = LocalDate.of(2026, 11, 28);

        assertThat(Freshness.of(LocalDate.of(2026, 11, 20), today, 5).stale()).isTrue();
        assertThat(Freshness.of(LocalDate.of(2026, 11, 25), today, 5)).isEqualTo(new Freshness(3, 5, false));
        assertThat(Freshness.Row.of("M_X", "x", "MANUAL", null, LocalDate.of(2020, 1, 1), today, null)
                        .status())
                .isEqualTo(Freshness.Status.IRREGULAR);
        assertThat(Freshness.Row.of("SOFR", "s", "NYFED", "DAILY", null, today, 5)
                        .status())
                .isEqualTo(Freshness.Status.NO_DATA);
    }
}
