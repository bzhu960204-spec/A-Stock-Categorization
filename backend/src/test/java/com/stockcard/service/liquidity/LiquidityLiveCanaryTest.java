package com.stockcard.service.liquidity;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.service.common.SeriesPoint;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Canary against the real NY Fed and Treasury APIs: catches a changed response format before the scheduled sync silently stores
 * nothing. Excluded from the normal build; run with {@code mvn -o test -Dsurefire.excludedGroups= -Dgroups=live}.
 */
@Tag("live")
class LiquidityLiveCanaryTest {

    private static LiquidityHttp http() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(15_000);
        factory.setReadTimeout(60_000);
        return new LiquidityHttp(RestClient.builder().requestFactory(factory).build(), new ObjectMapper(), 1, 2000);
    }

    private static final LocalDate TO = LocalDate.now();
    private static final LocalDate FROM = TO.minusDays(21);

    @Test
    void nyFedStillServesTheRatesTheRadarReads() {
        Map<String, List<SeriesPoint>> out = new NyFedClient(http()).fetch(FROM, TO);

        for (String code : List.of("SOFR", "EFFR", "FFTR_HIGH", "TGCR", "SOFR_P99")) {
            assertThat(out.get(code)).as(code).isNotEmpty();
        }
        assertThat(out.get("SOFR")).allSatisfy(p -> assertThat(p.value()).isBetween(0.0, 20.0));
        assertThat(out.get("SOMA_TOTAL"))
                .as("weekly SOMA holdings")
                .isNotEmpty()
                .allSatisfy(p -> assertThat(p.value()).isBetween(1000.0, 20000.0));
    }

    @Test
    void treasuryStillServesTheTga() {
        Map<String, List<SeriesPoint>> out = new TreasuryClient(http()).fetch(FROM, TO);

        assertThat(out.get("TGA"))
                .isNotEmpty()
                .allSatisfy(p -> assertThat(p.value()).isBetween(0.0, 3000.0));
    }
}
