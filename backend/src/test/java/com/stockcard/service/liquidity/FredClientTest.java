package com.stockcard.service.liquidity;

import static com.stockcard.service.liquidity.Fixtures.json;
import static com.stockcard.service.liquidity.Fixtures.valueOn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.FredApi;
import com.stockcard.service.common.MissingApiKeyException;
import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.common.ThrottledHttp;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class FredClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void skipsMissingValuesAndConvertsMillionsToBillions() {
        double divisor = FredApi.unitDivisor(json("fred-series-millions.json"));
        List<SeriesPoint> points = FredApi.parseObservations(json("fred-observations.json"), divisor);

        assertThat(divisor).isEqualTo(1000.0);
        assertThat(points).hasSize(1); // the "." observation on 2026-11-19 is dropped
        assertThat(points.get(0).date()).isEqualTo(LocalDate.of(2026, 11, 12));
        assertThat(points.get(0).value()).isCloseTo(2965.4, within(1e-9));
    }

    @Test
    void billionsAndPercentSeriesAreKeptAsIs() throws Exception {
        JsonNode billions = MAPPER.readTree("{\"seriess\":[{\"units\":\"Billions of U.S. Dollars\"}]}");
        JsonNode percent = MAPPER.readTree("{\"seriess\":[{\"units\":\"Percent\"}]}");
        assertThat(FredApi.unitDivisor(billions)).isEqualTo(1.0);
        assertThat(FredApi.unitDivisor(percent)).isEqualTo(1.0);
        // the QE radar series: index levels and percentage points are not rescaled, only the H.4.1 balances in millions
        // are
        assertThat(FredApi.unitDivisor(MAPPER.readTree("{\"seriess\":[{\"units\":\"Index\"}]}")))
                .isEqualTo(1.0);
        assertThat(FredApi.unitDivisor(MAPPER.readTree("{\"seriess\":[{\"units\":\"Percentage Points\"}]}")))
                .isEqualTo(1.0);
        assertThat(FredApi.unitDivisor(MAPPER.readTree("{\"seriess\":[{\"units\":\"Millions of U.S. Dollars\"}]}")))
                .isEqualTo(1000.0);
    }

    @Test
    void fetchWithoutAnApiKeyThrowsMissingApiKey() {
        AppConfigService config = mock(AppConfigService.class);
        when(config.resolveFredApiKey()).thenReturn("");
        FredClient client = new FredClient(new FredApi(mock(ThrottledHttp.class), config));

        assertThatThrownBy(() -> client.fetch(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 11, 22)))
                .isInstanceOf(MissingApiKeyException.class);
    }

    @Test
    void mergesIoerAndIorbIntoOneSeriesAndOnlyAsksForTheValidPeriods() throws Exception {
        AppConfigService config = mock(AppConfigService.class);
        when(config.resolveFredApiKey()).thenReturn("KEY123");
        ThrottledHttp http = mock(ThrottledHttp.class);
        when(http.getJson(any(URI.class))).thenAnswer(inv -> {
            String uri = inv.<URI>getArgument(0).toString();
            if (uri.contains("/series?")) {
                return MAPPER.readTree("{\"seriess\":[{\"units\":\"Percent\"}]}");
            }
            if (uri.contains("series_id=IOER"))
                return MAPPER.readTree(
                        "{\"observations\":[{\"date\":\"2021-07-28\",\"value\":\"0.15\"},{\"date\":\"2021-07-29\",\"value\":\"0.15\"}]}");
            if (uri.contains("series_id=IORB&"))
                return MAPPER.readTree(
                        "{\"observations\":[{\"date\":\"2021-07-29\",\"value\":\"0.15\"},{\"date\":\"2025-12-11\",\"value\":\"3.65\"}]}");
            return MAPPER.readTree("{\"observations\":[]}");
        });

        Map<String, List<SeriesPoint>> out =
                new FredClient(new FredApi(http, config)).fetch(LocalDate.of(2018, 4, 1), LocalDate.of(2026, 11, 22));

        assertThat(out.get("IORB"))
                .extracting(p -> p.date().toString())
                .containsExactly("2021-07-28", "2021-07-29", "2025-12-11");
        assertThat(valueOn(out, "IORB", "2025-12-11")).isEqualTo(3.65);
    }

    @Test
    void incrementalFetchNeverRequestsTheRetiredIoerSeries() {
        AppConfigService config = mock(AppConfigService.class);
        when(config.resolveFredApiKey()).thenReturn("KEY123");
        ThrottledHttp http = mock(ThrottledHttp.class);
        when(http.getJson(any(URI.class))).thenReturn(json("fred-series-millions.json"));

        new FredClient(new FredApi(http, config)).fetch(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 22));

        verify(http, never()).getJson(argThat((URI u) -> u.toString().contains("series_id=IOER")));
    }
}
