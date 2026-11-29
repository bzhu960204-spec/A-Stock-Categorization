package com.stockcard.service.marketvaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.service.marketvaluation.MvDashboardService.Card;
import com.stockcard.service.marketvaluation.MvDashboardService.ProfItem;
import com.stockcard.service.marketvaluation.MvDashboardService.Signal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MvDashboardServiceTest {

    @Test
    void aPinnedManualSeriesBecomesACardComparedAtItsOwnCadence() {
        com.stockcard.entity.MvManualSeries m = new com.stockcard.entity.MvManualSeries();
        m.setCode("M_BUYBACK");
        m.setName("回购收益率");
        m.setUnit("%");
        List<com.stockcard.service.common.SeriesPoint> quarterly = List.of(
                new com.stockcard.service.common.SeriesPoint(java.time.LocalDate.of(2026, 3, 31), 2.1),
                new com.stockcard.service.common.SeriesPoint(java.time.LocalDate.of(2026, 6, 30), 2.4),
                new com.stockcard.service.common.SeriesPoint(java.time.LocalDate.of(2026, 9, 30), 2.7));
        Card card = MvDashboardService.manualCard(m, quarterly, java.time.LocalDate.of(2026, 11, 22));
        assertThat(card.group()).isEqualTo("MANUAL");
        assertThat(card.value()).isEqualTo(2.7);
        assertThat(card.changeBasis()).isEqualTo(com.stockcard.service.common.ChangeBasis.QUARTER);
        assertThat(card.change()).isCloseTo(0.3, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(MvDashboardService.manualCard(m, List.of(), java.time.LocalDate.of(2026, 11, 22))
                        .missing())
                .isEqualTo("NO_DATA");
    }

    private static Card card(String code, String name, Double value) {
        return new Card(
                code,
                name,
                "%",
                "RELATIVE",
                "NONE",
                value,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                false,
                null,
                false,
                null,
                "DAILY",
                List.of(),
                null);
    }

    private static ProfItem prof(String code, Double value) {
        return new ProfItem(
                code, code, "%", value, null, null, null, null, null, false, null, null, "WEEKLY", List.of(), null);
    }

    @Test
    void negativeRevisionsANegativeRiskPremiumAndNarrowingBreadthAreWarningsListedFirst() {
        List<Card> cards = List.of(
                card("ERP_NOM_D", "名义股权风险溢价", -0.76), card("ERP_REAL_D", "实际股权风险溢价", 1.2), card("VIX", "VIX", 12.0));

        List<Signal> signals = MvDashboardService.signals(cards, Map.of(), -1.25, -4.0);

        assertThat(signals).extracting(Signal::tone).containsExactly("WARN", "WARN", "WARN", "INFO");
        assertThat(signals.get(0).text()).contains("盈利修正转负").contains("1.3%");
        assertThat(signals.get(1).text()).contains("名义股权风险溢价 −0.8%").doesNotContain("实际");
        assertThat(signals.get(2).text()).contains("RSP/SPY").contains("−4.0%");
    }

    @Test
    void aFlatFourWeekRevisionFallsBackToTheThirteenWeekTrend() {
        Map<String, ProfItem> profitability = Map.of("fsFwdEpsChg13w", prof("FS_FWD_EPS_CHG_13W", -0.4));

        assertThat(MvDashboardService.signals(List.of(), profitability, 0.2, null))
                .extracting(Signal::text)
                .singleElement()
                .asString()
                .contains("13 周累计下修 0.4%");
        assertThat(MvDashboardService.signals(List.of(), Map.of(), 0.9, 3.5))
                .extracting(Signal::tone)
                .containsExactly("GOOD", "GOOD");
    }

    @Test
    void theDashboardIsCachedPerWindowUntilASyncFinishesOrManualDataChanges() {
        MvCalcService calc = org.mockito.Mockito.mock(MvCalcService.class);
        org.mockito.Mockito.when(calc.session())
                .thenAnswer(inv -> org.mockito.Mockito.mock(MvCalcService.Session.class));
        MvStatsService stats = org.mockito.Mockito.mock(MvStatsService.class);
        org.mockito.Mockito.when(stats.temperature(
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new MvStatsService.Temperature(null, null, List.of(), 0, 5, false, List.of()));
        MvSyncService sync = org.mockito.Mockito.mock(MvSyncService.class);
        com.stockcard.service.AppConfigService config =
                org.mockito.Mockito.mock(com.stockcard.service.AppConfigService.class);
        org.mockito.Mockito.when(config.resolveFredApiKey()).thenReturn("");
        MvDashboardService service = new MvDashboardService(
                calc,
                stats,
                sync,
                null,
                null,
                null,
                config,
                java.time.Clock.fixed(java.time.Instant.parse("2026-11-22T10:00:00Z"), java.time.ZoneOffset.UTC));

        service.dashboard("20Y");
        org.mockito.Mockito.when(sync.isRunning()).thenReturn(true);
        MvDashboardService.Dashboard again = service.dashboard("20Y");
        org.mockito.Mockito.verify(calc, org.mockito.Mockito.times(1)).session();
        assertThat(again.syncRunning()).as("live state is never cached").isTrue();

        service.dashboard("10Y");
        org.mockito.Mockito.verify(calc, org.mockito.Mockito.times(2)).session();

        service.onSyncFinished(new MvSyncFinishedEvent("run", FetchMode.INCREMENTAL, List.of()));
        service.dashboard("20Y");
        org.mockito.Mockito.verify(calc, org.mockito.Mockito.times(3)).session();

        service.onManualDataChanged(new MvManualDataChangedEvent("M_X"));
        service.dashboard("20Y");
        org.mockito.Mockito.verify(calc, org.mockito.Mockito.times(4)).session();
    }

    private static MvStatsService.Temperature temperature(String level) {
        return new MvStatsService.Temperature(
                level == null ? null : 70.0, level, List.of(), 3, 5, level != null, List.of());
    }

    @Test
    void theQuadrantPrefersNextYearGrowthAndNeedsAConclusiveTemperature() {
        Map<String, ProfItem> both =
                Map.of("fsEpsGrowthNextYear", prof("FS_EPS_G_NY", 16.4), "epsYoy", prof("SPX_EPS_YOY", -3.0));

        assertThat(MvDashboardService.quadrant(temperature(null), both)).isNull();
        MvDashboardService.Quadrant q = MvDashboardService.quadrant(temperature("偏贵"), both);
        assertThat(q.earnings()).isEqualTo("强");
        assertThat(q.text()).isEqualTo("估值偏贵，但盈利强劲可以部分消化");
        assertThat(MvDashboardService.quadrant(temperature("偏贵"), Map.of("epsYoy", prof("SPX_EPS_YOY", -3.0)))
                        .earnings())
                .isEqualTo("下滑");
        assertThat(MvDashboardService.quadrant(temperature("中性"), Map.of("epsYoy", prof("SPX_EPS_YOY", 0.0)))
                        .earnings())
                .isEqualTo("温和");
        assertThat(MvDashboardService.quadrant(temperature("中性"), Map.of()).text())
                .isEqualTo("估值中性，盈利数据暂缺");
    }

    /** A real calculation over a mocked observation table. */
    private static MvCalcService calcWith(Map<String, List<com.stockcard.service.common.SeriesPoint>> data) {
        com.stockcard.repository.MvObservationRepository repo =
                org.mockito.Mockito.mock(com.stockcard.repository.MvObservationRepository.class);
        org.mockito.Mockito.when(repo.findRange(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any()))
                .thenAnswer(inv -> {
                    java.time.LocalDate from = inv.getArgument(1);
                    List<com.stockcard.entity.MvObservation> rows = new java.util.ArrayList<>();
                    for (com.stockcard.service.common.SeriesPoint p :
                            data.getOrDefault(inv.<String>getArgument(0), List.of())) {
                        if (p.date().isBefore(from)) continue;
                        com.stockcard.entity.MvObservation o = new com.stockcard.entity.MvObservation();
                        o.setObsDate(p.date());
                        o.setObsValue(p.value());
                        rows.add(o);
                    }
                    return rows;
                });
        return new MvCalcService(
                repo, org.mockito.Mockito.mock(com.stockcard.repository.MvManualSeriesRepository.class));
    }

    private static MvDashboardService serviceWith(MvCalcService calc) {
        com.stockcard.service.AppConfigService config =
                org.mockito.Mockito.mock(com.stockcard.service.AppConfigService.class);
        org.mockito.Mockito.when(config.resolveFredApiKey()).thenReturn("");
        return new MvDashboardService(
                calc,
                new MvStatsService(calc),
                org.mockito.Mockito.mock(MvSyncService.class),
                null,
                null,
                null,
                config,
                java.time.Clock.fixed(java.time.Instant.parse("2026-11-22T10:00:00Z"), java.time.ZoneOffset.UTC));
    }

    @Test
    void cardsCarryTheEstimateAnchorStalenessAndADirectionAdjustedPercentile() {
        List<com.stockcard.service.common.SeriesPoint> px = new java.util.ArrayList<>();
        for (java.time.LocalDate d = java.time.LocalDate.of(2020, 1, 1);
                !d.isAfter(java.time.LocalDate.of(2026, 11, 20));
                d = d.plusDays(1)) {
            px.add(new com.stockcard.service.common.SeriesPoint(d, 100));
        }
        List<com.stockcard.service.common.SeriesPoint> cape = new java.util.ArrayList<>();
        int i = 0;
        for (java.time.LocalDate m = java.time.LocalDate.of(2020, 1, 1);
                !m.isAfter(java.time.LocalDate.of(2026, 10, 1));
                m = m.plusMonths(1)) {
            cape.add(new com.stockcard.service.common.SeriesPoint(
                    m, 20 + i++ * 0.1)); // rising: today is the most expensive reading
        }
        List<com.stockcard.service.common.SeriesPoint> fwd = List.of(MvFixtures.pt("2026-10-02", 21.0)); // 51 days old
        MvDashboardService service = serviceWith(calcWith(Map.of("PX_SPX", px, "SPX_CAPE", cape, "FS_FWD_PE", fwd)));

        MvDashboardService.Dashboard d = service.dashboard("20Y");

        Card capeCard = d.cards().stream()
                .filter(c -> c.code().equals("SPX_CAPE_D"))
                .findFirst()
                .orElseThrow();
        assertThat(capeCard.estimate()).isTrue();
        assertThat(capeCard.anchorDate()).isEqualTo(java.time.LocalDate.of(2026, 10, 1));
        assertThat(capeCard.percentile()).isGreaterThan(95);
        assertThat(capeCard.stale()).isFalse();
        Card fwdCard = d.cards().stream()
                .filter(c -> c.code().equals("FS_FWD_PE"))
                .findFirst()
                .orElseThrow();
        assertThat(fwdCard.stale()).as("weekly series 51 days old").isTrue();
        assertThat(fwdCard.anchorDate()).isNull();
        Card buffett = d.cards().stream()
                .filter(c -> c.code().equals("BUFFETT_D"))
                .findFirst()
                .orElseThrow();
        assertThat(buffett.value()).isNull();
        assertThat(buffett.missing()).isEqualTo("NO_FRED_KEY");
    }

    @Test
    void theCommonSampleTemperatureIsCachedSeparatelyAndClearedWithTheDashboard() {
        MvCalcService calc = org.mockito.Mockito.mock(MvCalcService.class);
        org.mockito.Mockito.when(calc.session())
                .thenAnswer(inv -> org.mockito.Mockito.mock(MvCalcService.Session.class));
        MvStatsService stats = org.mockito.Mockito.mock(MvStatsService.class);
        org.mockito.Mockito.when(stats.temperature(
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyBoolean(),
                        org.mockito.ArgumentMatchers.eq(true)))
                .thenReturn(temperature("偏贵"));
        com.stockcard.service.AppConfigService config =
                org.mockito.Mockito.mock(com.stockcard.service.AppConfigService.class);
        org.mockito.Mockito.when(config.resolveFredApiKey()).thenReturn("");
        MvDashboardService service = new MvDashboardService(
                calc,
                stats,
                org.mockito.Mockito.mock(MvSyncService.class),
                null,
                null,
                null,
                config,
                java.time.Clock.fixed(java.time.Instant.parse("2026-11-22T10:00:00Z"), java.time.ZoneOffset.UTC));

        assertThat(service.temperature("20Y", true).level()).isEqualTo("偏贵");
        service.temperature("20Y", true);
        org.mockito.Mockito.verify(calc, org.mockito.Mockito.times(1)).session();

        service.onSyncFinished(new MvSyncFinishedEvent("run", FetchMode.INCREMENTAL, List.of()));
        service.temperature("20Y", true);
        org.mockito.Mockito.verify(calc, org.mockito.Mockito.times(2)).session();
    }
}
