package com.stockcard.service.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeriesDownsamplerTest {

    private static List<SeriesPoint> daily(LocalDate from, LocalDate to) {
        List<SeriesPoint> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) out.add(new SeriesPoint(d, d.toEpochDay()));
        return out;
    }

    @Test
    void aSpanOfUpToTenYearsIsReturnedAsIs() {
        List<SeriesPoint> points = daily(LocalDate.of(2017, 1, 1), LocalDate.of(2026, 11, 27));
        assertThat(SeriesDownsampler.downsample(points)).isSameAs(points);
    }

    @Test
    void moreThanTenYearsKeepsTheLastPointOfEachWeekIncludingTheLatest() {
        LocalDate end = LocalDate.of(2026, 11, 27); // a Friday
        List<SeriesPoint> out = SeriesDownsampler.downsample(daily(LocalDate.of(2006, 1, 2), end));

        assertThat(out).hasSizeBetween(1085, 1095);
        assertThat(out.get(out.size() - 1).date()).isEqualTo(end);
        assertThat(out.get(out.size() - 2).date()).isEqualTo(LocalDate.of(2026, 11, 22)); // the Sunday before
    }

    @Test
    void moreThanThirtyYearsKeepsTheLastPointOfEachMonth() {
        List<SeriesPoint> out =
                SeriesDownsampler.downsample(daily(LocalDate.of(1990, 1, 1), LocalDate.of(2026, 11, 27)));

        assertThat(out).hasSize(36 * 12 + 11);
        assertThat(out.get(0).date()).isEqualTo(LocalDate.of(1990, 1, 31));
        assertThat(out.get(out.size() - 1).date()).isEqualTo(LocalDate.of(2026, 11, 27));
    }
}
