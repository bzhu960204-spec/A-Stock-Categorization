package com.stockcard.service.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SeriesCsvTest {

    @Test
    void writesOneRowPerDateWithEmptyCellsForMissingValues() {
        String csv = SeriesCsv.write(List.of(
                new SeriesCsv.Column(
                        "CAPE, 日度 [SPX_CAPE_D]",
                        List.of(
                                new SeriesPoint(LocalDate.of(2026, 11, 20), 38.123456789),
                                new SeriesPoint(LocalDate.of(2026, 11, 21), 38.5))),
                new SeriesCsv.Column(
                        "ERP",
                        List.of(
                                new SeriesPoint(LocalDate.of(2026, 11, 19), -0.00009),
                                new SeriesPoint(LocalDate.of(2026, 11, 21), 1e-7)))));
        assertThat(csv).isEqualTo("""
                date,"CAPE, 日度 [SPX_CAPE_D]",ERP\r
                2026-11-19,,-0.00009\r
                2026-11-20,38.123457,\r
                2026-11-21,38.5,0\r
                """);
    }
}
