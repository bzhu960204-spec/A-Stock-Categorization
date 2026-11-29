package com.stockcard.service.common;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * How old a card's latest observation is (C4): "滞后 {lagDays} 天（正常 ≤ {maxLagDays} 天）". {@code maxLagDays} is null for
 * irregular series (event-driven operations, manual input), which are then never flagged.
 */
public record Freshness(int lagDays, Integer maxLagDays, boolean stale) {

    public static Freshness of(LocalDate latest, LocalDate today, Integer maxLagDays) {
        if (latest == null) return null;
        int lag = (int) Math.max(0, ChronoUnit.DAYS.between(latest, today));
        return new Freshness(lag, maxLagDays, maxLagDays != null && lag > maxLagDays);
    }

    /** One row of the settings page's freshness table: a stored series, its newest date and whether that is overdue. */
    public record Row(
            String code,
            String name,
            String source,
            String frequency,
            LocalDate latestDate,
            Integer lagDays,
            Integer maxLagDays,
            Status status) {

        public static Row of(
                String code,
                String name,
                String source,
                String frequency,
                LocalDate latest,
                LocalDate today,
                Integer maxLagDays) {
            if (latest == null) return new Row(code, name, source, frequency, null, null, maxLagDays, Status.NO_DATA);
            Freshness f = Freshness.of(latest, today, maxLagDays);
            Status status = maxLagDays == null ? Status.IRREGULAR : f.stale() ? Status.STALE : Status.OK;
            return new Row(code, name, source, frequency, latest, f.lagDays(), maxLagDays, status);
        }
    }

    public enum Status {
        OK,
        STALE,
        NO_DATA,
        IRREGULAR
    }
}
