package com.stockcard.service.marketvaluation;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sanity checks between what a scraper returned and what is already stored (V-D3, V-D5). Anything suspicious becomes a warning, so
 * the source is logged as PARTIAL instead of silently written:
 * <ul>
 *   <li>a value that differs from the stored one on the same date by more than {@link #MAX_REVISION} is dropped (a shifted table
 *       column or a unit change, not a revision) and the stored value kept;</li>
 *   <li>fewer rows than {@link #MIN_ROW_RATIO} of those already stored for the same date range (a truncated page);</li>
 *   <li>a gap longer than the series' cadence allows, inside the new rows or between the stored history and the new rows;
 *       for worldperatio, which only publishes "today", the missed weekdays are listed because they can never be back-filled.</li>
 * </ul>
 */
final class MvIntegrityCheck {

    record Result(Map<String, List<MvPoint>> points, List<String> warnings) {}

    static final double MAX_REVISION = 0.25;
    /** Below this magnitude (yields around zero) relative revisions are meaningless and not checked. */
    private static final double MIN_REVISION_BASE = 1;

    static final double MIN_ROW_RATIO = 0.9;
    private static final int MIN_ROWS_FOR_COUNT_CHECK = 10;
    /** Gaps are only looked for in the most recent years; old history has known holes that would warn on every FULL run. */
    private static final int GAP_LOOKBACK_YEARS = 10;

    private static final int MAX_LISTED = 5;

    private MvIntegrityCheck() {}

    /**
     * {@code stored}: the observations already in the database for each fetched code, from somewhat before {@code from} up to
     * {@code to}, oldest first.
     */
    static Result check(
            MvSource source,
            LocalDate from,
            LocalDate to,
            Map<String, List<MvPoint>> fetched,
            Map<String, List<MvPoint>> stored) {
        Map<String, List<MvPoint>> out = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        boolean[] wprWarned = {false};
        fetched.forEach((code, points) -> {
            List<MvPoint> old = stored.getOrDefault(code, List.of());
            List<MvPoint> kept = dropImplausibleRevisions(code, points, old, warnings);
            out.put(code, kept);
            if (code.endsWith("_SPOT")) return; // multpl's "today" values accumulate one point per run
            if (source == MvSource.WPR) {
                // Every market page carries the same date; one warning per run is enough, and only "today" exists to
                // count.
                if (!wprWarned[0] && WPR_PE.matcher(code).matches()) wprWarned[0] = missedWeekdays(kept, old, warnings);
                return;
            }
            rowCountDrop(code, kept, old, from, to, warnings);
            gaps(code, kept, old, to, warnings);
        });
        return new Result(out, warnings);
    }

    private static final java.util.regex.Pattern WPR_PE = java.util.regex.Pattern.compile("WPE_[A-Z0-9]+");

    private static List<MvPoint> dropImplausibleRevisions(
            String code, List<MvPoint> points, List<MvPoint> old, List<String> warnings) {
        Map<LocalDate, MvPoint> byDate = new HashMap<>();
        for (MvPoint p : old) byDate.put(p.date(), p);
        List<MvPoint> kept = new ArrayList<>(points.size());
        List<String> examples = new ArrayList<>();
        int dropped = 0;
        for (MvPoint p : points) {
            MvPoint prev = byDate.get(p.date());
            if (prev != null && !prev.estimate() && !p.estimate() && implausible(prev.value(), p.value())) {
                dropped++;
                if (examples.size() < 2) examples.add(p.date() + " " + num(prev.value()) + "→" + num(p.value()));
                continue;
            }
            kept.add(p);
        }
        if (dropped > 0) {
            warnings.add(code + "：" + dropped + " 个点与已存值相差超过 " + Math.round(MAX_REVISION * 100) + "%，已保留旧值（"
                    + String.join("，", examples) + "）");
        }
        return kept;
    }

    static boolean implausible(double old, double now) {
        double base = Math.max(Math.abs(old), Math.abs(now));
        return base >= MIN_REVISION_BASE && Math.abs(now - old) > MAX_REVISION * base;
    }

    private static void rowCountDrop(
            String code, List<MvPoint> kept, List<MvPoint> old, LocalDate from, LocalDate to, List<String> warnings) {
        long before = old.stream()
                .filter(p -> !p.estimate() && within(p.date(), from, to))
                .count();
        if (before < MIN_ROWS_FOR_COUNT_CHECK) return;
        long now = kept.stream()
                .filter(p -> !p.estimate() && within(p.date(), from, to))
                .count();
        if (now < before * MIN_ROW_RATIO) {
            warnings.add(code + "：本次只抓到 " + now + " 行，少于已存的 " + before + " 行（" + from + " 起），页面可能被截断");
        }
    }

    private static void gaps(String code, List<MvPoint> kept, List<MvPoint> old, LocalDate to, List<String> warnings) {
        MvSeries.Frequency frequency =
                MvCatalog.find(code).map(MvCatalog.Info::frequency).orElse(null);
        Integer maxGap = maxGapDays(frequency);
        if (maxGap == null || kept.isEmpty()) return;
        List<MvPoint> fresh = sortedActuals(kept);
        if (fresh.isEmpty()) return;
        LocalDate last = lastStoredBefore(old, fresh.get(0).date());
        LocalDate since = to.minusYears(GAP_LOOKBACK_YEARS);
        for (MvPoint p : fresh) {
            if (last != null && !last.isBefore(since) && ChronoUnit.DAYS.between(last, p.date()) > maxGap) {
                warnings.add(code + "：" + last + " 到 " + p.date() + " 之间断档 " + ChronoUnit.DAYS.between(last, p.date())
                        + " 天（正常 ≤ " + maxGap + " 天）");
                return;
            }
            last = p.date();
        }
    }

    private static List<MvPoint> sortedActuals(List<MvPoint> points) {
        return points.stream()
                .filter(p -> !p.estimate())
                .sorted(java.util.Comparator.comparing(MvPoint::date))
                .toList();
    }

    private static LocalDate lastStoredBefore(List<MvPoint> old, LocalDate date) {
        LocalDate previous = null;
        for (MvPoint p : old) {
            if (p.date().isBefore(date)
                    && !p.estimate()
                    && (previous == null || p.date().isAfter(previous))) previous = p.date();
        }
        return previous;
    }

    /** Calendar days two observations may be apart; holidays and the odd market closure stay inside these. */
    static Integer maxGapDays(MvSeries.Frequency frequency) {
        if (frequency == null) return null;
        return switch (frequency) {
            case DAILY -> 8;
            case WEEKLY -> 15;
            case MONTHLY -> 70;
            case QUARTERLY -> 200;
            default -> null;
        };
    }

    /**
     * worldperatio cannot be back-filled: two or more weekdays without a reading between the stored history and today's value are
     * lost for good, so they are listed. Returns whether a warning was added.
     */
    private static boolean missedWeekdays(List<MvPoint> kept, List<MvPoint> old, List<String> warnings) {
        List<MvPoint> fresh = sortedActuals(kept);
        if (fresh.isEmpty()) return false;
        LocalDate next = fresh.get(0).date();
        LocalDate previous = lastStoredBefore(old, next);
        if (previous == null) return false;
        List<LocalDate> missed = new ArrayList<>();
        for (LocalDate d = previous.plusDays(1); d.isBefore(next); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) missed.add(d);
        }
        if (missed.size() < 2) return false; // a single weekday is usually a market holiday
        String listed = String.join(
                        "、",
                        missed.stream()
                                .limit(MAX_LISTED)
                                .map(LocalDate::toString)
                                .toList())
                + (missed.size() > MAX_LISTED ? " 等" : "");
        warnings.add("worldperatio 漏抓 " + missed.size() + " 个工作日（" + listed + "），该站只提供当日值，这些日期无法回补");
        return true;
    }

    private static boolean within(LocalDate d, LocalDate from, LocalDate to) {
        return !d.isBefore(from) && !d.isAfter(to);
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, "%.4g", v);
    }
}
