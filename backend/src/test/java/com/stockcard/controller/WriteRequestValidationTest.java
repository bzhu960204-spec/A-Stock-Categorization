package com.stockcard.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.entity.IndustryChain;
import com.stockcard.entity.MarketEvent;
import com.stockcard.entity.Sector;
import com.stockcard.entity.TechCycle;
import com.stockcard.entity.TechCyclePhase;
import com.stockcard.service.IndustryChainService;
import com.stockcard.service.MarketEventService;
import com.stockcard.service.ResearchService;
import com.stockcard.service.TechCycleService;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Request DTO validation for the research, market-event, tech-cycle and industry-chain write endpoints. */
@WebMvcTest({
    ResearchController.class,
    MarketEventController.class,
    TechCycleController.class,
    IndustryChainController.class
})
class WriteRequestValidationTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ResearchService researchService;

    @MockitoBean
    MarketEventService marketEventService;

    @MockitoBean
    TechCycleService techCycleService;

    @MockitoBean
    IndustryChainService industryChainService;

    private ResultActions send(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String json)
            throws Exception {
        return mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    // ── Market events ───────────────────────────────────────────────────────

    @Test
    void marketEventIgnoresClientIdAndTrimsTitle() throws Exception {
        when(marketEventService.create(any(MarketEvent.class))).thenAnswer(inv -> inv.getArgument(0));

        send(
                        post("/api/market-events"),
                        "{\"id\":5,\"createdAt\":\"2020-01-01T00:00:00\",\"title\":\" FOMC \",\"eventDate\":\"2026-06-18\",\"importance\":\"HIGH\"}")
                .andExpect(status().isOk());

        ArgumentCaptor<MarketEvent> captor = ArgumentCaptor.forClass(MarketEvent.class);
        verify(marketEventService).create(captor.capture());
        assertThat(captor.getValue().getId()).isNull();
        assertThat(captor.getValue().getCreatedAt()).isNull();
        assertThat(captor.getValue().getTitle()).isEqualTo("FOMC");
        assertThat(captor.getValue().getEventDate()).isEqualTo(LocalDate.of(2026, 6, 18));
    }

    @Test
    void marketEventRequiresTitleDateAndKnownImportance() throws Exception {
        send(post("/api/market-events"), "{\"title\":\"x\",\"eventDate\":\"2026-06-18\",\"importance\":\"URGENT\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("importance")));
        send(put("/api/market-events/1"), "{\"title\":\" \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("eventDate")))
                .andExpect(jsonPath("$.message", containsString("title")));

        verifyNoInteractions(marketEventService);
    }

    // ── Tech cycles ─────────────────────────────────────────────────────────

    @Test
    void techCycleIgnoresClientIdAndRejectsBlankName() throws Exception {
        when(techCycleService.createCycle(any(TechCycle.class))).thenAnswer(inv -> inv.getArgument(0));

        send(post("/api/tech-cycles"), "{\"id\":3,\"name\":\" AI \",\"color\":\"#6366f1\"}")
                .andExpect(status().isOk());
        ArgumentCaptor<TechCycle> captor = ArgumentCaptor.forClass(TechCycle.class);
        verify(techCycleService).createCycle(captor.capture());
        assertThat(captor.getValue().getId()).isNull();
        assertThat(captor.getValue().getName()).isEqualTo("AI");

        send(put("/api/tech-cycles/3"), "{\"name\":\"\"}").andExpect(status().isBadRequest());
        verify(techCycleService, never()).updateCycle(anyLong(), any());
    }

    @Test
    void phaseEndingBeforeItStartsIsRejected() throws Exception {
        // Same year: Q3 → Q1 is backwards even though the years match.
        send(
                        post("/api/tech-cycles/1/phases"),
                        "{\"title\":\"p\",\"startYear\":2026,\"startQuarter\":3,\"endYear\":2026,\"endQuarter\":1}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("结束时间不能早于开始时间")));
        send(
                        post("/api/tech-cycles/1/phases"),
                        "{\"title\":\"p\",\"phaseType\":\"HYPE\",\"startYear\":2026,\"endYear\":2027,\"endQuarter\":5}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("phaseType")))
                .andExpect(jsonPath("$.message", containsString("endQuarter")));

        verify(techCycleService, never()).createPhase(anyLong(), any());
    }

    @Test
    void phaseDefaultsSortOrderAndReports404ForUnknownCycle() throws Exception {
        when(techCycleService.createPhase(eq(9L), any(TechCyclePhase.class))).thenReturn(Optional.empty());

        send(post("/api/tech-cycles/9/phases"), "{\"title\":\"p\",\"startYear\":2026,\"endYear\":2026}")
                .andExpect(status().isNotFound());

        ArgumentCaptor<TechCyclePhase> captor = ArgumentCaptor.forClass(TechCyclePhase.class);
        verify(techCycleService).createPhase(eq(9L), captor.capture());
        assertThat(captor.getValue().getSortOrder()).isZero();
    }

    @Test
    void deletingAPhaseOfAnotherCycleIs404() throws Exception {
        when(techCycleService.deletePhase(1L, 7L)).thenReturn(false);
        mvc.perform(delete("/api/tech-cycles/1/phases/7")).andExpect(status().isNotFound());
    }

    // ── Industry chains ─────────────────────────────────────────────────────

    @Test
    void industryChainRejectsOverlongTitleAndBlankContent() throws Exception {
        send(post("/api/stocks/1/industry-chains"), "{\"title\":\"" + "x".repeat(201) + "\",\"content\":\"c\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("title")));
        send(put("/api/stocks/1/industry-chains/2"), "{\"title\":\"t\",\"content\":\"  \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("content")));

        verifyNoInteractions(industryChainService);
    }

    @Test
    void industryChainPassesTrimmedFieldsWithoutClientIds() throws Exception {
        when(industryChainService.create(eq(1L), any(IndustryChain.class)))
                .thenAnswer(inv -> Optional.of(inv.getArgument(1)));

        send(post("/api/stocks/1/industry-chains"), "{\"id\":4,\"stockId\":99,\"title\":\" t \",\"content\":\" c \"}")
                .andExpect(status().isOk());

        ArgumentCaptor<IndustryChain> captor = ArgumentCaptor.forClass(IndustryChain.class);
        verify(industryChainService).create(eq(1L), captor.capture());
        assertThat(captor.getValue().getId()).isNull();
        assertThat(captor.getValue().getStockId()).isNull();
        assertThat(captor.getValue().getTitle()).isEqualTo("t");
        assertThat(captor.getValue().getContent()).isEqualTo("c");
    }

    // ── Research ────────────────────────────────────────────────────────────

    @Test
    void duplicateSectorIs409WithAMessage() throws Exception {
        when(researchService.createSector(any(Sector.class))).thenReturn(Optional.empty());

        send(post("/api/research/sectors"), "{\"name\":\" 半导体 \"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("半导体")));
    }

    @Test
    void renamingASectorToBlankIs400() throws Exception {
        send(put("/api/research/sectors/1"), "{\"name\":\"  \"}").andExpect(status().isBadRequest());
        verify(researchService, never()).updateSector(anyLong(), any());
    }

    @Test
    void sectorWithReportsCannotBeDeleted() throws Exception {
        when(researchService.deleteSector(1L)).thenReturn(ResearchService.SectorDeleteResult.HAS_REPORTS);

        mvc.perform(delete("/api/research/sectors/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("研报")));
    }

    @Test
    void reportFieldsAreValidated() throws Exception {
        send(
                        post("/api/research/sectors/1/reports"),
                        "{\"title\":\"t\",\"category\":\"" + "c".repeat(101) + "\",\"rating\":6}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("category")))
                .andExpect(jsonPath("$.message", containsString("rating")));
        send(put("/api/research/sectors/1/reports/2"), "{\"title\":\"\"}").andExpect(status().isBadRequest());
        send(patch("/api/research/sectors/1/reports/2/rating"), "{\"rating\":-1}")
                .andExpect(status().isBadRequest());
        send(patch("/api/research/sectors/1/reports/2/move"), "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("targetSectorId")));

        verify(researchService, never()).createReport(anyLong(), any(), any(), any(), any(), any(), any());
        verify(researchService, never())
                .updateReport(anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any());
    }
}
