package com.stockcard.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.repository.MvFactsetReportRepository;
import com.stockcard.service.marketvaluation.MvAlertService;
import com.stockcard.service.marketvaluation.MvCalcService;
import com.stockcard.service.marketvaluation.MvDashboardService;
import com.stockcard.service.marketvaluation.MvDecompositionService;
import com.stockcard.service.marketvaluation.MvHistoryService;
import com.stockcard.service.marketvaluation.MvManualService;
import com.stockcard.service.marketvaluation.MvMarketService;
import com.stockcard.service.marketvaluation.MvStatsService;
import com.stockcard.service.marketvaluation.MvSyncService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Request validation of the market valuation API: bad input is a 400 with a message and never reaches the services. */
@WebMvcTest(MarketValuationController.class)
class MarketValuationControllerTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-11-22T10:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvc mvc;

    @MockitoBean
    MvManualService manualService;

    @MockitoBean
    MvCalcService calcService;

    @MockitoBean
    MvStatsService statsService;

    @MockitoBean
    MvDashboardService dashboardService;

    @MockitoBean
    MvMarketService marketService;

    @MockitoBean
    MvDecompositionService decompositionService;

    @MockitoBean
    MvSyncService syncService;

    @MockitoBean
    MvFactsetReportRepository factsetRepo;

    @MockitoBean
    MvHistoryService historyService;

    @MockitoBean
    MvAlertService alertService;

    @Test
    void seriesRejectsEmptyOrTooManyCodesAnInvertedRangeAndAnUnknownWindow() throws Exception {
        mvc.perform(get("/api/market-valuation/series").param("codes", " , "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("codes")));
        mvc.perform(get("/api/market-valuation/series").param("codes", "A,B,C,D,E,F,G,H,I,J,K,L,M"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("12")));
        mvc.perform(get("/api/market-valuation/series")
                        .param("codes", "PX_SPX")
                        .param("from", "2026-11-20")
                        .param("to", "2026-01-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/market-valuation/series").param("codes", "PX_SPX").param("from", "2026-13-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/market-valuation/series").param("codes", "PX_SPX").param("window", "5Y"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("window")));
        verifyNoInteractions(calcService);
    }

    @Test
    void factsetReportLimitIsBounded() throws Exception {
        mvc.perform(get("/api/market-valuation/factset/reports").param("limit", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/market-valuation/factset/reports").param("limit", "201"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/market-valuation/factset/reports").param("limit", "abc"))
                .andExpect(status().isBadRequest());

        when(factsetRepo.findAllByOrderByWeekFridayDesc(any())).thenReturn(List.of());
        mvc.perform(get("/api/market-valuation/factset/reports").param("limit", "200"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reports").isArray());
    }

    @Test
    void temperatureOnlyAcceptsTheTwoSampleModes() throws Exception {
        mvc.perform(get("/api/market-valuation/temperature").param("sample", "shared"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(dashboardService);

        when(dashboardService.temperature("10Y", true))
                .thenReturn(new MvStatsService.Temperature(70.0, "偏贵", List.of(), 3, 5, true, List.of()));
        mvc.perform(get("/api/market-valuation/temperature")
                        .param("window", "10Y")
                        .param("sample", "common"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level").value("偏贵"));
    }

    @Test
    void syncRejectsAnUnknownModeOrSource() throws Exception {
        mvc.perform(post("/api/market-valuation/sync").param("mode", "EVERYTHING"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/market-valuation/sync").param("source", "BLOOMBERG"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/market-valuation/factset/reports/2026-02-30/retry"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(syncService);
    }

    @Test
    void manualObservationsAreValidatedBeforeAnythingIsSaved() throws Exception {
        String url = "/api/market-valuation/manual-series/M_X/observations";
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-12-01\",\"value\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("date")));
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"1799-12-31\",\"value\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"20261120\",\"value\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-11-20\"}"))
                .andExpect(status().isBadRequest());
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 5001; i++) many.append(i == 0 ? "" : ",").append("{\"date\":\"2026-11-20\",\"value\":1}");
        mvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(many.append("]").toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("5000")));
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
        verify(manualService, never()).upsertObservations(anyString(), any());
    }

    @Test
    void creatingAManualSeriesNeedsCodeNameAndUnit() throws Exception {
        mvc.perform(post("/api/market-valuation/manual-series")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"M_X\",\"unit\":\"%\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(manualService);
    }

    @Test
    void stageFiveEndpointsValidateTheirInput() throws Exception {
        mvc.perform(put("/api/market-valuation/manual-series/M_X/pinned")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/market-valuation/factset/reports/2026-11-20/manual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportDate\":\"2026-11-20\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/market-valuation/alert-rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seriesCode\":\"ERP_REAL_D\",\"ruleType\":\"BELOW\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/market-valuation/alerts").param("limit", "abc")).andExpect(status().isBadRequest());
        verifyNoInteractions(alertService);
        verify(manualService, never()).setPinned(anyString(), org.mockito.ArgumentMatchers.anyBoolean());

        mvc.perform(get("/api/market-valuation/series.csv").param("codes", " ")).andExpect(status().isBadRequest());
        when(manualService.catalog()).thenReturn(List.of());
        MvCalcService.Session session = org.mockito.Mockito.mock(MvCalcService.Session.class);
        when(calcService.session()).thenReturn(session);
        when(session.get(org.mockito.ArgumentMatchers.eq("VIX"), any()))
                .thenReturn(List.of(
                        new com.stockcard.service.common.SeriesPoint(java.time.LocalDate.of(2026, 11, 20), 15.5)));
        mvc.perform(get("/api/market-valuation/series.csv").param("codes", "VIX"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Disposition", containsString("attachment")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(containsString("2026-11-20,15.5")));
    }
}
