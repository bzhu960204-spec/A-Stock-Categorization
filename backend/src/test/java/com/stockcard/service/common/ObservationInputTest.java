package com.stockcard.service.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ObservationInputTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 28);

    @Test
    void acceptsOneObjectOrAnArray() throws Exception {
        assertThat(ObservationInput.parse(MAPPER.readTree("{\"date\":\"2026-11-20\",\"value\":14.9}"), TODAY))
                .containsExactly(new SeriesPoint(LocalDate.of(2026, 11, 20), 14.9));
        assertThat(ObservationInput.parse(
                        MAPPER.readTree(
                                "[{\"date\":\"1800-01-01\",\"value\":1},{\"date\":\"2026-11-28\",\"value\":2}]"),
                        TODAY))
                .hasSize(2);
    }

    @Test
    void rejectsDatesOutsideTheRangeMalformedInputAndOversizedBatches() throws Exception {
        assertThatThrownBy(
                        () -> ObservationInput.parse(MAPPER.readTree("{\"date\":\"2026-11-29\",\"value\":1}"), TODAY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1800-01-01");
        assertThatThrownBy(
                        () -> ObservationInput.parse(MAPPER.readTree("{\"date\":\"1799-12-31\",\"value\":1}"), TODAY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () -> ObservationInput.parse(MAPPER.readTree("{\"date\":\"2026-13-01\",\"value\":1}"), TODAY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("YYYY-MM-DD");
        assertThatThrownBy(() ->
                        ObservationInput.parse(MAPPER.readTree("{\"date\":\"2026-11-01\",\"value\":\"x\"}"), TODAY))
                .isInstanceOf(IllegalArgumentException.class);

        StringBuilder big = new StringBuilder("[");
        for (int i = 0; i <= ObservationInput.MAX_POINTS; i++)
            big.append(i == 0 ? "" : ",").append("{\"date\":\"2026-11-01\",\"value\":1}");
        String json = big.append("]").toString();
        assertThatThrownBy(() -> ObservationInput.parse(MAPPER.readTree(json), TODAY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5000");
    }
}
