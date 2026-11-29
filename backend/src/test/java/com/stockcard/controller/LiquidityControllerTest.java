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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.service.common.SeriesPoint;
import com.stockcard.service.liquidity.LiquidityCalcService;
import com.stockcard.service.liquidity.LiquidityDashboardService;
import com.stockcard.service.liquidity.LiquidityManualService;
import com.stockcard.service.liquidity.LiquiditySyncService;
import com.stockcard.service.liquidity.LiquidityThresholdService;
import com.stockcard.service.liquidity.LiquidityWeeklyService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Request validation of the liquidity API: bad input is a 400 and never reaches the services. */
@WebMvcTest(LiquidityController.class)
class LiquidityControllerTest {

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
    LiquidityManualService manualService;

    @MockitoBean
    LiquidityCalcService calcService;

    @MockitoBean
    LiquidityDashboardService dashboardService;

    @MockitoBean
    LiquidityWeeklyService weeklyService;

    @MockitoBean
    LiquiditySyncService syncService;

    @MockitoBean
    LiquidityThresholdService thresholdService;

    @Test
    void seriesRejectsEmptyOrTooManyCodesAndAnInvertedRange() throws Exception {
        mvc.perform(get("/api/liquidity/series").param("codes", " , "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("codes")));
        mvc.perform(get("/api/liquidity/series").param("codes", "A,B,C,D,E,F,G,H,I,J,K,L,M"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("12")));
        mvc.perform(get("/api/liquidity/series")
                        .param("codes", "SOFR")
                        .param("from", "2026-11-20")
                        .param("to", "2026-01-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/liquidity/series").param("codes", "SOFR").param("from", "2026-13-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/liquidity/series.csv").param("codes", "SOFR").param("to", "yesterday"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(calcService);
    }

    @Test
    void seriesCsvIsAWideDownloadNamedAfterTheSeries() throws Exception {
        when(manualService.catalog())
                .thenReturn(List.of(new LiquidityManualService.CatalogEntry(
                        "SOFR", "SOFR", "%", "DAILY", "NYFED", "RAW", "RATE", null)));
        Map<String, List<SeriesPoint>> data = new LinkedHashMap<>();
        data.put("SOFR", List.of(new SeriesPoint(LocalDate.of(2026, 11, 20), 3.91)));
        when(calcService.getSeries(org.mockito.ArgumentMatchers.<java.util.Set<String>>any(), any(), any()))
                .thenReturn(data);

        mvc.perform(get("/api/liquidity/series.csv").param("codes", "SOFR").param("from", "2026-11-01"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("date,SOFR [SOFR]")))
                .andExpect(content().string(containsString("2026-11-20,3.91")));
    }

    @Test
    void weeklyAndSnapshotsNeedAValidWeekEnd() throws Exception {
        mvc.perform(get("/api/liquidity/weekly").param("weekEnd", "2026-11-31")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/liquidity/weekly/snapshots")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commentary\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/liquidity/weekly/snapshots/abc")).andExpect(status().isBadRequest());
        verifyNoInteractions(weeklyService);
    }

    @Test
    void syncAndThresholdsRejectUnknownValues() throws Exception {
        mvc.perform(post("/api/liquidity/sync").param("mode", "EVERYTHING")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/liquidity/sync").param("source", "BLOOMBERG")).andExpect(status().isBadRequest());
        verifyNoInteractions(syncService);

        String url = "/api/liquidity/thresholds/SOFR_IORB";
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"direction\":\"HIGHER_IS_WORSE\",\"yellow\":1,\"red\":2}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"direction\":\"SIDEWAYS\",\"yellow\":1,\"red\":2,\"enabled\":true}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(thresholdService);
    }

    @Test
    void manualSeriesAndObservationsAreValidatedBeforeAnythingIsSaved() throws Exception {
        mvc.perform(post("/api/liquidity/manual-series")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"M_X\",\"unit\":\"bn\"}"))
                .andExpect(status().isBadRequest());
        String url = "/api/liquidity/manual-series/M_X/observations";
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"date\":\"2026-12-01\",\"value\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("date")));
        mvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-11-20\",\"value\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
        verify(manualService, never()).upsertObservations(anyString(), any());
        verify(manualService, never()).create(anyString(), anyString(), anyString(), any());
    }
}
