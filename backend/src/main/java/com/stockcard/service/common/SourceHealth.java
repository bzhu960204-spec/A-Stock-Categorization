package com.stockcard.service.common;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Repeated failures of one source (C4): two or more in a row put a banner with the reason and a retry button on the page. The same
 * streak drives the catch-up back-off (V-B4): after the n-th failure in a row the source is retried {@code base × 2^(n-1)} later.
 */
public record SourceHealth(int consecutiveFailures, String lastError, LocalDateTime lastFailureAt) {

    /** A fetch-log row reduced to what the count needs. */
    public record Attempt(String status, String message, LocalDateTime finishedAt) {

        public Attempt(String status, String message) {
            this(status, message, null);
        }
    }

    /**
     * Counts the FAILED runs at the head of {@code newestFirst}, skipping a run still in progress; the first success, partial
     * success or skip ends the streak.
     */
    public static SourceHealth of(List<Attempt> newestFirst) {
        int failures = 0;
        String error = null;
        LocalDateTime at = null;
        for (Attempt a : newestFirst) {
            if ("RUNNING".equals(a.status())) continue;
            if (!"FAILED".equals(a.status())) break;
            if (failures == 0) {
                error = a.message();
                at = a.finishedAt();
            }
            failures++;
        }
        return new SourceHealth(failures, error, at);
    }

    /** When the failing source is due for another attempt; empty when it is not failing. Waits double per failure, up to {@code cap}. */
    public Optional<LocalDateTime> nextRetryAt(Duration base, Duration cap) {
        if (consecutiveFailures == 0) return Optional.empty();
        if (lastFailureAt == null) return Optional.of(LocalDateTime.MIN);
        Duration wait = base.multipliedBy(1L << Math.min(consecutiveFailures - 1, 20));
        return Optional.of(lastFailureAt.plus(wait.compareTo(cap) > 0 ? cap : wait));
    }

    public boolean retryDue(LocalDateTime now, Duration base, Duration cap) {
        return nextRetryAt(base, cap).map(t -> !now.isBefore(t)).orElse(false);
    }
}
