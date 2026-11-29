package com.stockcard.service.liquidity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stockcard.entity.LiquidityObservation;
import com.stockcard.repository.LiquidityManualSeriesRepository;
import com.stockcard.repository.LiquidityObservationRepository;
import com.stockcard.service.AppConfigService;
import com.stockcard.service.common.Freshness;
import com.stockcard.service.liquidity.LiquidityDashboardService.Card;
import com.stockcard.service.liquidity.LiquidityDashboardService.Dashboard;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The overview on top of the real derived-series maths, with the observations held in memory. */
class LiquidityDashboardServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-22T15:00:00Z"), ZoneOffset.UTC);

    private final LiquidityObservationRepository obsRepo = mock(LiquidityObservationRepository.class);
    private final LiquidityManualService manual = mock(LiquidityManualService.class);
    private final LiquidityThresholdService thresholds = mock(LiquidityThresholdService.class);
    private final LiquiditySyncService sync = mock(LiquiditySyncService.class);
    private final AppConfigService config = mock(AppConfigService.class);
    private final List<LiquidityObservation> stored = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(thresholds.effectiveRules()).thenReturn(LiquidityThresholdService.defaultRules());
        when(config.resolveFredApiKey()).thenReturn("key");
        when(obsRepo.findBySeriesCodeInAndObsDateBetweenOrderBySeriesCodeAscObsDateAsc(anyCollection(), any(), any()))
                .thenAnswer(inv -> select(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)));
        when(obsRepo.findBySeriesCodeAndObsDateBetweenOrderByObsDateAsc(anyString(), any(), any()))
                .thenAnswer(
                        inv -> select(List.of((String) inv.getArgument(0)), inv.getArgument(1), inv.getArgument(2)));
    }

    private List<LiquidityObservation> select(Collection<String> codes, LocalDate from, LocalDate to) {
        return stored.stream()
                .filter(o -> codes.contains(o.getSeriesCode()))
                .filter(o -> !o.getObsDate().isBefore(from) && !o.getObsDate().isAfter(to))
                .sorted(java.util.Comparator.comparing(LiquidityObservation::getSeriesCode)
                        .thenComparing(LiquidityObservation::getObsDate))
                .toList();
    }

    private void put(String code, String date, double value) {
        LiquidityObservation o = new LiquidityObservation();
        o.setSeriesCode(code);
        o.setObsDate(LocalDate.parse(date));
        o.setObsValue(value);
        stored.add(o);
    }

    private Dashboard dashboard() {
        LiquidityCalcService calc = new LiquidityCalcService(obsRepo, mock(LiquidityManualSeriesRepository.class));
        return new LiquidityDashboardService(calc, thresholds, manual, sync, obsRepo, config, CLOCK).dashboard();
    }

    private static Card card(Dashboard d, String code) {
        return d.cards().stream().filter(c -> c.code().equals(code)).findFirst().orElseThrow();
    }

    /** SOFR and IORB on two days with an unchanged policy range. */
    private void calmRates(double sofr) {
        for (String d : List.of("2026-11-19", "2026-11-20")) {
            put("SOFR", d, sofr);
            put("IORB", d, 3.90);
            put("FFTR_HIGH", d, 4.00);
        }
    }

    @Test
    void theOverallStatusOnlyCountsTheFiveCoreIndicators() {
        calmRates(3.85); // SOFR − IORB = −5bp: green
        put("HY_OAS", "2026-11-20", 7.0); // red, but not one of the core five

        Dashboard d = dashboard();

        assertThat(card(d, "SOFR_IORB").status()).isEqualTo(LiquidityStatus.GREEN);
        assertThat(card(d, "HY_OAS").status()).isEqualTo(LiquidityStatus.RED);
        assertThat(d.overallStatus()).isEqualTo(LiquidityStatus.GREEN);
        assertThat(d.warnings()).isEmpty();
        assertThat(card(d, "SOFR_IORB").warning()).isNull();
    }

    @Test
    void aRedCoreIndicatorMakesTheOverviewRedAndAsOfIgnoresTheRmpCardDatedToday() {
        calmRates(3.93); // +3bp: red

        Dashboard d = dashboard();

        assertThat(d.overallStatus()).isEqualTo(LiquidityStatus.RED);
        assertThat(card(d, "RMP_4W").latest().date()).isEqualTo(LocalDate.of(2026, 11, 22));
        assertThat(d.asOf()).isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(d.cards()).extracting(Card::row).startsWith(1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3);
    }

    @Test
    void anIorbThatMissedTheLastRateChangeWarnsOnTheIorbSpreadsAndTheOverview() {
        calmRates(3.85);
        put("SOFR", "2026-11-21", 4.10);
        put("FFTR_HIGH", "2026-11-21", 4.25); // hike; IORB still ends on 11-20
        put("TGCR", "2026-11-20", 3.84);
        put("HY_OAS", "2026-11-20", 3.0);

        Dashboard d = dashboard();

        assertThat(d.warnings()).singleElement().asString().contains("早于 2026-11-21 的政策利率调整");
        assertThat(card(d, "SOFR_IORB").warning()).isEqualTo(d.warnings().get(0));
        assertThat(card(d, "TGCR_IORB").warning()).isEqualTo(d.warnings().get(0));
        assertThat(card(d, "SOFR_EFFR").warning()).isNull();
        assertThat(card(d, "HY_OAS").warning()).isNull();
        // the 11-21 spread is not computed against the pre-hike IORB
        assertThat(card(d, "SOFR_IORB").latest().date()).isEqualTo(LocalDate.of(2026, 11, 20));
    }

    @Test
    void withoutAFredKeyOnlyTheFredCardsWithoutDataAskForIt() {
        when(config.resolveFredApiKey()).thenReturn("");
        put("ONRRP_AMT", "2026-11-20", 5);

        Dashboard d = dashboard();

        assertThat(d.fredConfigured()).isFalse();
        assertThat(card(d, "LIQ_RATIO").needsFredKey()).isTrue();
        assertThat(card(d, "ONRRP_AMT").needsFredKey()).isFalse();
        assertThat(card(d, "TGA").needsFredKey()).isFalse(); // Treasury, not FRED
    }

    @Test
    void freshnessFlagsAnOverdueRawSeries() {
        when(obsRepo.maxObsDateByCode())
                .thenReturn(List.of(
                        new Object[] {"SOFR", LocalDate.of(2026, 11, 10)},
                        new Object[] {"FED_ASSETS", LocalDate.of(2026, 11, 18)}));
        LiquidityCalcService calc = new LiquidityCalcService(obsRepo, mock(LiquidityManualSeriesRepository.class));

        List<Freshness.Row> rows =
                new LiquidityDashboardService(calc, thresholds, manual, sync, obsRepo, config, CLOCK).freshness();

        assertThat(rows)
                .filteredOn(r -> r.code().equals("SOFR"))
                .singleElement()
                .satisfies(r -> assertThat(r.status()).isEqualTo(Freshness.Status.STALE));
        assertThat(rows)
                .filteredOn(r -> r.code().equals("FED_ASSETS"))
                .singleElement()
                .satisfies(r -> assertThat(r.status()).isEqualTo(Freshness.Status.OK));
        assertThat(rows)
                .filteredOn(r -> r.code().equals("TGA_WED"))
                .singleElement()
                .satisfies(r -> assertThat(r.status()).isEqualTo(Freshness.Status.NO_DATA));
        assertThat(rows)
                .noneMatch(r -> LiquiditySeries.find(r.code())
                        .map(LiquiditySeries::isDerived)
                        .orElse(false));
    }
}
