package com.stockcard.service.common;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.service.common.ChangeBasis.Cadence;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChangeBasisTest {

    private static SeriesPoint p(String date, double value) {
        return new SeriesPoint(LocalDate.parse(date), value);
    }

    private static SeriesPoint last(List<SeriesPoint> points) {
        return points.get(points.size() - 1);
    }

    @Test
    void aDailySeriesComparesWithTheLastPointAWeekEarlier() {
        List<SeriesPoint> pts = List.of(p("2026-11-17", 1), p("2026-11-18", 2), p("2026-11-24", 3), p("2026-11-25", 4));

        assertThat(ChangeBasis.WEEK.previous(pts, last(pts), Cadence.DAILY)).isEqualTo(p("2026-11-18", 2));
    }

    @Test
    void aMonthlySeriesComparesWithThePreviousMonthNeverWithItself() {
        List<SeriesPoint> pts = List.of(p("2026-09-01", 0.2), p("2026-10-01", 0.2));

        assertThat(ChangeBasis.MONTH.previous(pts, last(pts), Cadence.MONTHLY)).isEqualTo(p("2026-09-01", 0.2));
        assertThat(ChangeBasis.MONTH.previous(List.of(p("2026-10-01", 0.2)), p("2026-10-01", 0.2), Cadence.MONTHLY))
                .isNull();
    }

    @Test
    void quarterEndDatesUseThePreviousQuarterEvenThoughThreeMonthsEarlierFallsShortOfIt() {
        List<SeriesPoint> pts = List.of(p("2025-12-31", 1), p("2026-03-31", 2), p("2026-06-30", 3));

        assertThat(ChangeBasis.QUARTER.previous(pts, last(pts), Cadence.QUARTERLY))
                .isEqualTo(p("2026-03-31", 2));
    }

    @Test
    void aGapLongerThanTheToleranceGivesNoComparison() {
        List<SeriesPoint> weekly = List.of(p("2026-09-04", 20), p("2026-11-13", 18.3), p("2026-11-20", 17.1));
        List<SeriesPoint> monthly = List.of(p("2026-05-01", 1), p("2026-10-01", 2));

        assertThat(ChangeBasis.MONTH.previous(weekly, last(weekly), Cadence.WEEKLY))
                .isNull();
        assertThat(ChangeBasis.MONTH.previous(monthly, last(monthly), Cadence.MONTHLY))
                .isNull();
    }

    @Test
    void theCadenceOfAManualSeriesIsInferredFromItsGaps() {
        List<SeriesPoint> weekly = new ArrayList<>();
        for (int i = 0; i < 6; i++)
            weekly.add(new SeriesPoint(LocalDate.of(2026, 10, 2).plusWeeks(i), i));

        assertThat(Cadence.infer(weekly)).isEqualTo(Cadence.WEEKLY);
        assertThat(Cadence.infer(List.of(p("2026-01-01", 1), p("2026-04-01", 2))))
                .isEqualTo(Cadence.QUARTERLY);
    }
}
