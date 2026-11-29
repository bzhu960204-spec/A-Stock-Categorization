package com.stockcard.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.dto.StockSummary;
import com.stockcard.entity.Stock;
import com.stockcard.service.StockService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(StockController.class)
class StockControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    StockService stockService;

    @Test
    void researchValueOutsideZeroToFiveIsRejected() throws Exception {
        mvc.perform(patch("/api/stocks/1/research-value")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"researchValue\":6}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/stocks/1/research-value")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verify(stockService, never()).updateResearchValue(anyLong(), anyInt());
    }

    @Test
    void oversizedJsonBodyIsRejectedWith413BeforeReachingTheController() throws Exception {
        String hugeNotes = "x".repeat(10 * 1024 * 1024 + 1);
        mvc.perform(post("/api/stocks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"600519\",\"name\":\"MT\",\"notes\":\"" + hugeNotes + "\"}"))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.message", containsString("请求内容过大")));

        verify(stockService, never()).create(any());
    }

    @Test
    void researchValueForUnknownStockIs404() throws Exception {
        when(stockService.updateResearchValue(eq(42L), eq(3))).thenReturn(Optional.empty());

        mvc.perform(patch("/api/stocks/42/research-value")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"researchValue\":3}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void documentWithBlankTitleOrContentIsRejected() throws Exception {
        mvc.perform(post("/api/stocks/1/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"  \",\"content\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/stocks/1/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"t\"}"))
                .andExpect(status().isBadRequest());

        verify(stockService, never()).createDocument(anyLong(), any());
    }

    @Test
    void updatingUnknownStockIs404() throws Exception {
        when(stockService.update(eq(7L), any(Stock.class))).thenReturn(Optional.empty());

        mvc.perform(put("/api/stocks/7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"1\",\"name\":\"n\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void createIgnoresServerManagedFields() throws Exception {
        when(stockService.create(any(Stock.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(post("/api/stocks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":99,\"code\":\" 600519 \",\"name\":\"茅台\",\"archived\":true,"
                                + "\"categories\":[{\"id\":1}],\"market\":\"\"}"))
                .andExpect(status().isOk());

        ArgumentCaptor<Stock> captor = ArgumentCaptor.forClass(Stock.class);
        verify(stockService).create(captor.capture());
        Stock passed = captor.getValue();
        assertThat(passed.getId()).isNull();
        assertThat(passed.isArchived()).isFalse();
        assertThat(passed.getCategories()).isEmpty();
        assertThat(passed.getCode()).isEqualTo("600519");
        assertThat(passed.getMarket()).isNull(); // service applies the CN default
    }

    @Test
    void validationErrorsAreReportedWithFieldNames() throws Exception {
        mvc.perform(post("/api/stocks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"\",\"name\":\"n\",\"researchValue\":9}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("code")))
                .andExpect(jsonPath("$.message").value(containsString("researchValue")));

        mvc.perform(post("/api/stocks/1/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + "x".repeat(201) + "\",\"content\":\"c\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("title")));
    }

    @Test
    void malformedJsonIs400() throws Exception {
        mvc.perform(post("/api/stocks").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求体格式错误"));
    }

    @Test
    void listReturnsSummariesAndDetailReturnsFullProfile() throws Exception {
        when(stockService.findAll())
                .thenReturn(List.of(new StockSummary(1L, "600519", "茅台", "备注", "CN", 3, null, false, null)));
        Stock full = new Stock();
        full.setId(1L);
        full.setCode("600519");
        full.setName("茅台");
        full.setBusiness("白酒");
        when(stockService.findById(1L)).thenReturn(Optional.of(full));
        when(stockService.findById(2L)).thenReturn(Optional.empty());

        mvc.perform(get("/api/stocks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].notes").value("备注"))
                .andExpect(jsonPath("$[0].categories").isArray())
                .andExpect(jsonPath("$[0].business").doesNotExist());
        mvc.perform(get("/api/stocks/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.business").value("白酒"));
        mvc.perform(get("/api/stocks/2")).andExpect(status().isNotFound());
    }

    @Test
    void missingRequiredParameterReturnsJsonError() throws Exception {
        mvc.perform(get("/api/stocks/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").exists());
    }
}
