package com.stockcard.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.service.liquidity.qe.QeRadarAlertService;
import com.stockcard.service.liquidity.qe.QeRadarService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

/** Request validation of the QE radar API: malformed parameters are a 400 and never reach the services. */
@WebMvcTest(QeRadarController.class)
class QeRadarControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    QeRadarService radarService;

    @MockitoBean
    QeRadarAlertService alertService;

    @Test
    void malformedParametersAreRejected() throws Exception {
        mvc.perform(get("/api/liquidity/qe-radar/stage-history").param("from", "2007-02-30"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/liquidity/qe-radar/texts").param("limit", "many")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/liquidity/qe-radar/texts/abc")).andExpect(status().isBadRequest());
        verifyNoInteractions(radarService);

        mvc.perform(get("/api/liquidity/qe-radar/alerts").param("unreadOnly", "maybe"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/liquidity/qe-radar/alerts/abc/ack")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/liquidity/qe-radar/alerts/prefs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(alertService);
    }

    @Test
    void stageHistoryDefaultsTo2007AndAnUnknownEpisodeIs404() throws Exception {
        when(radarService.stageHistory(any())).thenReturn(List.of());
        mvc.perform(get("/api/liquidity/qe-radar/stage-history")).andExpect(status().isOk());
        verify(radarService).stageHistory(LocalDate.of(2007, 1, 1));

        when(radarService.replay("NOPE")).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "未知事件: NOPE"));
        mvc.perform(get("/api/liquidity/qe-radar/replay/NOPE")).andExpect(status().isNotFound());
    }
}
