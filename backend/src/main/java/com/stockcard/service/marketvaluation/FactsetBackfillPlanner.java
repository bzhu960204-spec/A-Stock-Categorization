package com.stockcard.service.marketvaluation;

import com.stockcard.entity.MvFactsetReport;
import com.stockcard.repository.MvFactsetReportRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Which FactSet weeks to download, from the {@code mv_factset_report} bookkeeping (split out of the sync service, V-B1). */
class FactsetBackfillPlanner {

    private static final int RECENT_WEEKS = 8;
    private static final int NOT_FOUND_RETRY_WEEKS = 3;
    /** Back-off before an older NOT_FOUND week is probed again; holidays without a report then cost a few requests a week. */
    static final Duration NOT_FOUND_RETRY_AFTER = Duration.ofDays(7);

    /** A week whose forward PE the user entered by hand (V-U6); never planned again, only an explicit retry reads it. */
    static final String MANUAL = "MANUAL";

    private final MvFactsetReportRepository repo;
    private final LocalDate historyStart;
    private final int maxPerRun;
    private final Clock clock;

    FactsetBackfillPlanner(MvFactsetReportRepository repo, LocalDate historyStart, int maxPerRun, Clock clock) {
        this.repo = repo;
        this.historyStart = historyStart;
        this.maxPerRun = maxPerRun;
        this.clock = clock;
    }

    LocalDate historyStart() {
        return historyStart;
    }

    /**
     * The weeks FactSet should be asked for, newest first and at most {@code factset-max-per-run}. FULL: every week without a
     * PARSED report, then outdated ones. INCREMENTAL: the last 8 weeks without a PARSED report (a NOT_FOUND week is retried every
     * run within 3 weeks), then older unrecorded weeks, then older NOT_FOUND weeks whose last attempt is due for a retry (a
     * transient outage must not lose a week forever), and last the weeks an older parser could not fully read ({@link #outdated}).
     */
    List<LocalDate> plan(FetchMode mode, LocalDate today) {
        List<LocalDate> all = FactsetClient.fridaysBetween(historyStart, today);
        Map<LocalDate, MvFactsetReport> booked = booked();
        LocalDateTime now = LocalDateTime.now(clock);
        List<LocalDate> plan = new ArrayList<>();
        List<LocalDate> outdated = new ArrayList<>();
        if (mode == FetchMode.FULL) {
            for (LocalDate w : all) {
                MvFactsetReport b = booked.get(w);
                if (b == null || !("PARSED".equals(b.getStatus()) || MANUAL.equals(b.getStatus()))) plan.add(w);
                else if (outdated(b)) outdated.add(w);
            }
        } else {
            LocalDate recentFrom = today.minusWeeks(RECENT_WEEKS);
            LocalDate notFoundFrom = today.minusWeeks(NOT_FOUND_RETRY_WEEKS);
            List<LocalDate> older = new ArrayList<>();
            List<LocalDate> retries = new ArrayList<>();
            for (LocalDate w : all) {
                MvFactsetReport b = booked.get(w);
                if (w.isBefore(recentFrom)) {
                    if (b == null) older.add(w);
                    else if (notFoundRetryDue(b, now)) retries.add(w);
                    else if (outdated(b)) outdated.add(w);
                } else if (b == null
                        || "PARSE_FAILED".equals(b.getStatus())
                        || ("NOT_FOUND".equals(b.getStatus())
                                && (!w.isBefore(notFoundFrom) || notFoundRetryDue(b, now)))) {
                    plan.add(w);
                } else if (outdated(b)) {
                    outdated.add(w);
                }
            }
            plan.addAll(older);
            plan.addAll(retries);
        }
        plan.addAll(outdated);
        return plan.size() > maxPerRun ? new ArrayList<>(plan.subList(0, maxPerRun)) : plan;
    }

    /** Some week is still unrecorded, an older NOT_FOUND week is due for another probe, or a week awaits the newer parser. */
    boolean incomplete(LocalDate today) {
        Map<LocalDate, MvFactsetReport> booked = booked();
        LocalDateTime now = LocalDateTime.now(clock);
        return FactsetClient.fridaysBetween(historyStart, today).stream()
                .anyMatch(
                        w -> !booked.containsKey(w) || notFoundRetryDue(booked.get(w), now) || outdated(booked.get(w)));
    }

    /**
     * Booked by an older {@link FactsetClient#PARSER_VERSION} and not fully read: a PARSE_FAILED report or a PARSED one with
     * missing fields. Once read again the row carries the current version, so each week is re-read at most once per version.
     */
    static boolean outdated(MvFactsetReport b) {
        if (b.getParserVersion() >= FactsetClient.PARSER_VERSION) return false;
        return "PARSE_FAILED".equals(b.getStatus()) || ("PARSED".equals(b.getStatus()) && b.getMissingFields() != null);
    }

    Map<String, Integer> progress(LocalDate today) {
        List<LocalDate> all = FactsetClient.fridaysBetween(historyStart, today);
        Map<LocalDate, MvFactsetReport> booked = booked();
        int processed = (int) all.stream().filter(booked::containsKey).count();
        return Map.of("processedWeeks", processed, "totalWeeks", all.size());
    }

    /** An older NOT_FOUND week is probed again once its last attempt is {@link #NOT_FOUND_RETRY_AFTER} old. */
    static boolean notFoundRetryDue(MvFactsetReport b, LocalDateTime now) {
        return "NOT_FOUND".equals(b.getStatus())
                && (b.getFetchedAt() == null || b.getFetchedAt().isBefore(now.minus(NOT_FOUND_RETRY_AFTER)));
    }

    private Map<LocalDate, MvFactsetReport> booked() {
        Map<LocalDate, MvFactsetReport> map = new HashMap<>();
        repo.findAll().forEach(r -> map.put(r.getWeekFriday(), r));
        return map;
    }
}
