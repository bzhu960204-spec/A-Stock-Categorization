package com.stockcard.service.marketvaluation;

import com.stockcard.entity.MvFactsetReport;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Per-field hit rates over the newest PARSED FactSet weeks (V-D4): a field the reports stop mentioning (a reworded sentence) shows
 * up as a growing miss streak instead of silently disappearing from the charts.
 */
public final class FactsetFieldStats {

    /** Newest PARSED weeks the hit rates are taken over (about half a year). */
    static final int WINDOW_WEEKS = 26;
    /** Miss streak (newest weeks in a row) from which a field is flagged. */
    static final int ALERT_STREAK_KEY = 2;

    static final int ALERT_STREAK = 4;
    /** Seasonal fields (beat rate outside earnings season, next-year growth in January / February) are absent for weeks by design. */
    static final int ALERT_STREAK_SEASONAL = 10;

    private static final Set<String> SEASONAL = Set.of("FS_BEAT_EPS", "FS_EPS_G_NY", "FS_REV_G_NY");

    /** {@code hits} of {@code weeks}; {@code missStreak} counts the newest weeks in a row without the field. */
    public record FieldStat(
            String code,
            String name,
            int hits,
            int weeks,
            LocalDate lastHit,
            int missStreak,
            boolean seasonal,
            boolean alert) {}

    private FactsetFieldStats() {}

    /** {@code reports}: PARSED rows, newest first. */
    public static List<FieldStat> of(List<MvFactsetReport> reports) {
        List<FieldStat> out = new ArrayList<>();
        for (String code : FactsetClient.FIELDS) {
            int hits = 0;
            int streak = 0;
            boolean streakOpen = true;
            LocalDate lastHit = null;
            for (MvFactsetReport r : reports) {
                boolean missing = missing(r).contains(code);
                if (!missing) {
                    hits++;
                    if (lastHit == null) lastHit = r.getReportDate() != null ? r.getReportDate() : r.getWeekFriday();
                    streakOpen = false;
                } else if (streakOpen) {
                    streak++;
                }
            }
            boolean seasonal = SEASONAL.contains(code);
            int threshold =
                    "FS_FWD_PE".equals(code) ? ALERT_STREAK_KEY : seasonal ? ALERT_STREAK_SEASONAL : ALERT_STREAK;
            String name = MvSeries.find(code).map(MvSeries::label).orElse(code);
            out.add(new FieldStat(
                    code,
                    name,
                    hits,
                    reports.size(),
                    lastHit,
                    streak,
                    seasonal,
                    !reports.isEmpty() && streak >= threshold));
        }
        return out;
    }

    static Set<String> missing(MvFactsetReport r) {
        String fields = r.getMissingFields();
        if (fields == null || fields.isBlank()) return Set.of();
        return Arrays.stream(fields.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }
}
