package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.stockcard.service.common.SeriesPoint;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class MvHistoryServiceTest {

    private static SeriesPoint pt(String date, double value) {
        return new SeriesPoint(LocalDate.parse(date), value);
    }

    @Test
    void realPriceMultipliesTheMonthsPeAndEpsAndSkipsMonthsWithoutEps() {
        NavigableMap<YearMonth, Double> price = MvHistoryService.realPrice(
                List.of(pt("2000-01-01", 20), pt("2000-02-01", 25), pt("2000-03-01", 30)),
                List.of(pt("2000-01-31", 10), pt("2000-03-31", 12)));
        assertThat(price).containsOnlyKeys(YearMonth.of(2000, 1), YearMonth.of(2000, 3));
        assertThat(price.get(YearMonth.of(2000, 3))).isEqualTo(360.0);
    }

    @Test
    void totalReturnAddsATwelfthOfTheDividendYieldEachMonth() {
        NavigableMap<YearMonth, Double> price = new TreeMap<>();
        price.put(YearMonth.of(2000, 1), 100.0);
        price.put(YearMonth.of(2000, 2), 110.0);
        NavigableMap<YearMonth, Double> index = MvHistoryService.totalReturnIndex(price, List.of(pt("2000-02-29", 12)));
        assertThat(index.get(YearMonth.of(2000, 1))).isEqualTo(100.0);
        assertThat(index.get(YearMonth.of(2000, 2))).isCloseTo(100 * (1.10 + 0.01), within(1e-9));
    }

    @Test
    void forwardReturnIsAnnualisedAndNeedsBothEnds() {
        NavigableMap<YearMonth, Double> index = new TreeMap<>();
        index.put(YearMonth.of(2000, 6), 100.0);
        index.put(YearMonth.of(2002, 6), 121.0);
        assertThat(MvHistoryService.forwardReturn(index, LocalDate.of(2000, 6, 30), 2))
                .isCloseTo(10.0, within(1e-9));
        assertThat(MvHistoryService.forwardReturn(index, LocalDate.of(2000, 6, 30), 3))
                .isNull();
    }

    @Test
    void bandsGroupReadingsSummariseReturnsAndMarkTheCurrentBand() {
        NavigableMap<YearMonth, Double> index = new TreeMap<>();
        YearMonth start = YearMonth.of(2000, 1);
        // The index grows 10% a year: every reading is followed by a 10% annualised return over any horizon.
        for (int m = 0; m <= 12 * 12; m++) index.put(start.plusMonths(m), 100 * Math.pow(1.1, m / 12.0));
        List<SeriesPoint> readings =
                List.of(pt("2000-01-31", 10), pt("2000-02-29", 85), pt("2000-03-31", 100), pt("2011-01-31", 50));
        List<MvHistoryService.Band> bands =
                MvHistoryService.bands(readings, index, MvHistoryService.TEMPERATURE_EDGES, 99.0, true);

        assertThat(bands)
                .extracting(MvHistoryService.Band::label)
                .containsExactly("极便宜", "偏便宜", "中性", "偏贵", "昂贵", "历史极端");
        assertThat(bands).extracting(MvHistoryService.Band::months).containsExactly(1, 0, 1, 0, 1, 1);
        // 100 belongs to the last band, which includes its upper edge; 99 is "current" there.
        assertThat(bands.get(5).current()).isTrue();
        assertThat(bands.get(0).forward())
                .extracting(MvHistoryService.ForwardStats::years)
                .containsExactly(1, 3, 5, 10);
        MvHistoryService.ForwardStats tenYears = bands.get(0).forward().get(3);
        assertThat(tenYears.n()).isEqualTo(1);
        assertThat(tenYears.mean()).isEqualTo(10.0);
        // The 2011 reading has one year ahead in the index, but not 3, 5 or 10.
        assertThat(bands.get(2).forward())
                .extracting(MvHistoryService.ForwardStats::n)
                .containsExactly(1, 0, 0, 0);
    }

    @Test
    void rollingPercentileRanksEachMonthAgainstItsTrailingWindow() {
        List<SeriesPoint> monthly = new ArrayList<>();
        for (int i = 0; i < 5; i++)
            monthly.add(new SeriesPoint(LocalDate.of(2000, 1, 1).plusMonths(i), i));
        List<SeriesPoint> ranks = MvHistoryService.rollingPercentile(monthly, 2, LocalDate.of(2000, 3, 1));
        // Each value is the highest of itself and the two before it: (2 below + 0.5 tie) / 3.
        assertThat(ranks).hasSize(3);
        assertThat(ranks).allSatisfy(p -> assertThat(p.value()).isCloseTo(250.0 / 3, within(1e-9)));
    }

    @Test
    void fitRecoversALinearRelationAndNeedsEnoughMonths() {
        List<MvHistoryService.Sample> samples = new ArrayList<>();
        for (int i = 0; i < 150; i++) {
            double logCape = 2 + i * 0.01;
            samples.add(new MvHistoryService.Sample(LocalDate.of(1900, 1, 1).plusMonths(i), logCape, 30 - 8 * logCape));
        }
        MvHistoryService.Fit fit = MvHistoryService.fit(samples);
        assertThat(fit.slope()).isCloseTo(-8, within(1e-9));
        assertThat(fit.r2()).isCloseTo(1, within(1e-9));
        assertThat(fit.predict(Math.log(40))).isCloseTo(30 - 8 * Math.log(40), within(1e-9));
        assertThat(MvHistoryService.fit(samples.subList(0, 100))).isNull();
    }

    @Test
    void monthEndsEndWithTodayWhenTheMonthIsNotOver() {
        assertThat(MvHistoryService.monthEnds(LocalDate.of(2026, 9, 15), LocalDate.of(2026, 11, 28)))
                .containsExactly(LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 28));
    }
}
