package com.stockcard.service.liquidity.qe;

import com.stockcard.service.liquidity.ThresholdRule;
import com.stockcard.service.liquidity.qe.QeLikelihood.Level;
import com.stockcard.service.liquidity.qe.QeRadarService.Segment;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Replays the stage engine and the likelihood over the historical episodes (L-D3) with the current thresholds, so the replay page can
 * show how often the radar would have called them. Pure apart from its inputs; every date only sees data and texts up to that date.
 */
@Component
public class QeBacktest {

    /** The likelihood is judged on every day in the 180 days before the first key date (the key date itself excluded). */
    static final int LEAD_WINDOW_DAYS = 180;

    /**
     * One episode: the highest likelihood before it and the first day it reached the expected level, and the highest stage between the
     * first key date and 90 days after the last one. {@code null} levels mean the window has no data yet.
     */
    public record EpisodeResult(
            String id,
            String name,
            String type,
            Level expectedLikelihood,
            Level maxLikelihood,
            LocalDate firstHit,
            Long leadDays,
            boolean likelihoodHit,
            int expectedStage,
            Integer maxStage,
            boolean stageHit) {}

    /**
     * All episodes plus the false-alarm rate: the share of weekly (Friday) evaluations outside every episode window
     * ({@link QeEpisodes.Episode#windowFrom()} to {@link QeEpisodes.Episode#windowTo()}) that read HIGH, or at least MEDIUM.
     */
    public record Summary(
            List<EpisodeResult> episodes,
            int likelihoodHits,
            int stageHits,
            int total,
            int weeksOutside,
            double falseHighPct,
            double falseMediumPct,
            List<String> rule) {}

    private final QeAssessmentService assessment;

    QeBacktest(QeAssessmentService assessment) {
        this.assessment = assessment;
    }

    Summary run(QeRadarData.Data data, LocalDate today, Map<String, ThresholdRule> rules, boolean fred) {
        List<EpisodeResult> results = new ArrayList<>();
        for (QeEpisodes.Episode ep : QeEpisodes.ALL) results.add(episode(ep, data, today, rules, fred));

        int outside = 0;
        int high = 0;
        int medium = 0;
        LocalDate t = QeRadarService.HISTORY_START.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
        for (; !t.isAfter(today); t = t.plusWeeks(1)) {
            if (insideAnyEpisode(t)) continue;
            Level level = assessment.assess(data, t, rules, fred).likelihood().level();
            outside++;
            if (level == Level.HIGH) high++;
            if (level != Level.LOW) medium++;
        }
        return new Summary(
                results,
                (int) results.stream().filter(EpisodeResult::likelihoodHit).count(),
                (int) results.stream().filter(EpisodeResult::stageHit).count(),
                results.size(),
                outside,
                pct(high, outside),
                pct(medium, outside),
                QeLikelihood.RULE_TEXT);
    }

    EpisodeResult episode(
            QeEpisodes.Episode ep,
            QeRadarData.Data data,
            LocalDate today,
            Map<String, ThresholdRule> rules,
            boolean fred) {
        LocalDate first = ep.keyDates().get(0);
        Level max = null;
        LocalDate firstHit = null;
        for (LocalDate d = first.minusDays(LEAD_WINDOW_DAYS);
                d.isBefore(first) && !d.isAfter(today);
                d = d.plusDays(1)) {
            Level level = assessment.assess(data, d, rules, fred).likelihood().level();
            if (max == null || level.ordinal() > max.ordinal()) max = level;
            if (firstHit == null && level.ordinal() >= ep.expectedLikelihood().ordinal()) firstHit = d;
        }

        LocalDate stageTo = ep.windowTo().isAfter(today) ? today : ep.windowTo();
        Integer maxStage = null;
        if (!first.isAfter(stageTo)) {
            for (Segment s : assessment.history(data, first, stageTo, rules, false)) {
                if (maxStage == null || s.level() > maxStage) maxStage = s.level();
            }
        }
        // Below L4 the engine must also not call it QE: SVB 2023 reaching L4 would be a miss, not an over-achievement.
        boolean stageHit =
                maxStage != null && maxStage >= ep.expectedStage() && (ep.expectedStage() == 4 || maxStage < 4);
        return new EpisodeResult(
                ep.id(),
                ep.name(),
                ep.type(),
                ep.expectedLikelihood(),
                max,
                firstHit,
                firstHit == null ? null : ChronoUnit.DAYS.between(firstHit, first),
                firstHit != null,
                ep.expectedStage(),
                maxStage,
                stageHit);
    }

    static boolean insideAnyEpisode(LocalDate t) {
        return QeEpisodes.ALL.stream().anyMatch(e -> !t.isBefore(e.windowFrom()) && !t.isAfter(e.windowTo()));
    }

    private static double pct(int part, int whole) {
        return whole == 0 ? 0 : Math.round(part * 1000.0 / whole) / 10.0;
    }
}
