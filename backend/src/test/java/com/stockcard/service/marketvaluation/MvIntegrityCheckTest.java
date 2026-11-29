package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MvIntegrityCheckTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 27);

    private static MvPoint p(String date, double value) {
        return new MvPoint(LocalDate.parse(date), value, false);
    }

    /** Month-end points, {@code months} of them ending at 2026-10-31. */
    private static List<MvPoint> monthly(int months, double value) {
        List<MvPoint> out = new ArrayList<>();
        LocalDate end = LocalDate.of(2026, 10, 31);
        for (int i = months - 1; i >= 0; i--) {
            LocalDate d = end.minusMonths(i);
            out.add(new MvPoint(d.withDayOfMonth(d.lengthOfMonth()), value, false));
        }
        return out;
    }

    @Test
    void aValueFarFromTheStoredOneOnTheSameDateIsDroppedAndReported() {
        Map<String, List<MvPoint>> fetched = Map.of("SPX_EPS", List.of(p("2026-09-30", 2.1), p("2026-10-31", 245.0)));
        Map<String, List<MvPoint>> stored = Map.of("SPX_EPS", List.of(p("2026-09-30", 240.0)));

        MvIntegrityCheck.Result r =
                MvIntegrityCheck.check(MvSource.MULTPL, LocalDate.of(2026, 9, 1), TODAY, fetched, stored);

        assertThat(r.points().get("SPX_EPS")).containsExactly(p("2026-10-31", 245.0));
        assertThat(r.warnings()).singleElement().asString().contains("SPX_EPS", "1 个点", "2026-09-30 240.0→2.100");
    }

    @Test
    void smallRevisionsAndValuesNearZeroAreNotChecked() {
        assertThat(MvIntegrityCheck.implausible(240, 236)).isFalse();
        assertThat(MvIntegrityCheck.implausible(0.12, 0.45))
                .as("yields around zero")
                .isFalse();
        assertThat(MvIntegrityCheck.implausible(30, 20)).isTrue();
    }

    @Test
    void aTruncatedPageIsReportedButStillWritten() {
        Map<String, List<MvPoint>> fetched = Map.of("SPX_CAPE", monthly(12, 38));
        Map<String, List<MvPoint>> stored = Map.of("SPX_CAPE", monthly(24, 38));

        MvIntegrityCheck.Result r =
                MvIntegrityCheck.check(MvSource.MULTPL, LocalDate.of(2024, 11, 1), TODAY, fetched, stored);

        assertThat(r.points().get("SPX_CAPE")).hasSize(12);
        assertThat(r.warnings()).singleElement().asString().contains("只抓到 12 行", "已存的 24 行");
    }

    @Test
    void aGapBetweenTheStoredHistoryAndTheNewRowsIsReported() {
        Map<String, List<MvPoint>> fetched = Map.of("PX_SPX", List.of(p("2026-11-25", 7100), p("2026-11-26", 7120)));
        Map<String, List<MvPoint>> stored = Map.of("PX_SPX", List.of(p("2026-11-06", 7300)));

        MvIntegrityCheck.Result r =
                MvIntegrityCheck.check(MvSource.YAHOO, LocalDate.of(2026, 11, 16), TODAY, fetched, stored);

        assertThat(r.warnings()).singleElement().asString().contains("2026-11-06 到 2026-11-25 之间断档 19 天");
    }

    @Test
    void holidaysAndWeekendsAreNotGaps() {
        Map<String, List<MvPoint>> fetched = Map.of("PX_SPX", List.of(p("2026-11-25", 7100), p("2026-11-27", 7120)));
        Map<String, List<MvPoint>> stored = Map.of("PX_SPX", List.of(p("2026-11-24", 7090)));

        assertThat(MvIntegrityCheck.check(MvSource.YAHOO, LocalDate.of(2026, 11, 17), TODAY, fetched, stored)
                        .warnings())
                .isEmpty();
    }

    @Test
    void worldperatioListsTheMissedWeekdaysOncePerRun() {
        Map<String, List<MvPoint>> fetched = new java.util.LinkedHashMap<>();
        fetched.put("WPE_SPX", List.of(p("2026-11-27", 30.1)));
        fetched.put("WPE_SPX_AVG5Y", List.of(p("2026-11-27", 25.0)));
        fetched.put("WPE_NDX", List.of(p("2026-11-27", 35.2)));
        Map<String, List<MvPoint>> stored = Map.of(
                "WPE_SPX", List.of(p("2026-11-20", 30.0)),
                "WPE_SPX_AVG5Y", List.of(p("2026-11-20", 25.0)),
                "WPE_NDX", List.of(p("2026-11-20", 35.0)));

        MvIntegrityCheck.Result r =
                MvIntegrityCheck.check(MvSource.WPR, LocalDate.of(2026, 11, 10), TODAY, fetched, stored);

        assertThat(r.warnings())
                .singleElement()
                .asString()
                .contains("漏抓 4 个工作日", "2026-11-23、2026-11-24、2026-11-25、2026-11-26", "无法回补");
    }

    @Test
    void aSingleMissedWeekdayIsTakenForAHoliday() {
        Map<String, List<MvPoint>> fetched = Map.of("WPE_SPX", List.of(p("2026-11-27", 30.1)));
        Map<String, List<MvPoint>> stored = Map.of("WPE_SPX", List.of(p("2026-11-25", 30.0)));

        assertThat(MvIntegrityCheck.check(MvSource.WPR, LocalDate.of(2026, 11, 15), TODAY, fetched, stored)
                        .warnings())
                .isEmpty();
    }
}
