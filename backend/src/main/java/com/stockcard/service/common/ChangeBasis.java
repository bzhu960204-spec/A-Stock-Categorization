package com.stockcard.service.common;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * What a card's change is measured against (C10): the UI writes "较上周 / 较上月 / 较上季" from this, so it must match the point
 * that was actually used.
 */
public enum ChangeBasis {
    WEEK,
    MONTH,
    QUARTER;

    /** Native observation cadence of a series, shared by both monitors' frequency enums (matched by name). */
    public enum Cadence {
        DAILY,
        WEEKLY,
        MONTHLY,
        QUARTERLY,
        EVENT;

        public static Cadence of(Enum<?> frequency) {
            return frequency == null ? null : valueOf(frequency.name());
        }

        /** Manual series have no declared frequency: the median gap of the last few points decides. */
        public static Cadence infer(List<SeriesPoint> points) {
            if (points.size() < 2) return DAILY;
            List<Long> gaps = new ArrayList<>();
            for (int i = Math.max(1, points.size() - 6); i < points.size(); i++) {
                gaps.add(ChronoUnit.DAYS.between(
                        points.get(i - 1).date(), points.get(i).date()));
            }
            gaps.sort(Long::compare);
            long median = gaps.get(gaps.size() / 2);
            if (median <= 3) return DAILY;
            if (median <= 10) return WEEKLY;
            if (median <= 45) return MONTHLY;
            return QUARTERLY;
        }
    }

    /** The cadence whose consecutive observations are exactly one basis apart. */
    private Cadence nativeCadence() {
        return switch (this) {
            case WEEK -> Cadence.WEEKLY;
            case MONTH -> Cadence.MONTHLY;
            case QUARTER -> Cadence.QUARTERLY;
        };
    }

    private LocalDate target(LocalDate latest) {
        return switch (this) {
            case WEEK -> latest.minusDays(7);
            case MONTH -> latest.minusMonths(1);
            case QUARTER -> latest.minusMonths(3);
        };
    }

    /** How much earlier than the target the comparison point may be (holidays, a late weekly print). */
    private int toleranceDays() {
        return switch (this) {
            case WEEK -> 6;
            case MONTH -> 12;
            case QUARTER -> 30;
        };
    }

    /** Longest gap between two consecutive native observations that still counts as "the previous one". */
    private int maxNativeGapDays() {
        return switch (this) {
            case WEEK -> 11;
            case MONTH -> 50;
            case QUARTER -> 140;
        };
    }

    /**
     * The point {@code latest} is compared with, or null when there is none close enough. A series observed at the basis' own
     * cadence uses its previous observation (quarter-end dates do not line up with "three months earlier"); a faster one uses the
     * last observation on or before one basis earlier. Either way the point is strictly older than {@code latest}, so a monthly
     * series is never compared with itself.
     */
    public SeriesPoint previous(List<SeriesPoint> points, SeriesPoint latest, Cadence cadence) {
        if (latest == null) return null;
        int idx = indexOf(points, latest.date());
        if (idx <= 0) return null;
        if (cadence == nativeCadence()) {
            SeriesPoint prev = points.get(idx - 1);
            return ChronoUnit.DAYS.between(prev.date(), latest.date()) <= maxNativeGapDays() ? prev : null;
        }
        LocalDate target = target(latest.date());
        SeriesPoint found = null;
        for (int i = idx - 1; i >= 0; i--) {
            if (!points.get(i).date().isAfter(target)) {
                found = points.get(i);
                break;
            }
        }
        return found == null || found.date().isBefore(target.minusDays(toleranceDays())) ? null : found;
    }

    /** Index of the last point dated on or before {@code date}; -1 when there is none. */
    private static int indexOf(List<SeriesPoint> points, LocalDate date) {
        for (int i = points.size() - 1; i >= 0; i--) {
            if (!points.get(i).date().isAfter(date)) return i;
        }
        return -1;
    }
}
