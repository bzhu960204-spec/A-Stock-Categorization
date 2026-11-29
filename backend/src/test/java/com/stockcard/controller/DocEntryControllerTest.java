package com.stockcard.controller;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.entity.Idea;
import com.stockcard.entity.IdeaCategory;
import com.stockcard.entity.Trade;
import com.stockcard.entity.TradeCategory;
import com.stockcard.service.DocEntryService;
import com.stockcard.service.DocEntryService.CategoryDeleteResult;
import com.stockcard.service.IdeaService;
import com.stockcard.service.TradeService;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The endpoints Idea and Trade inherit from {@link DocEntryController} behave the same under both base paths. */
@WebMvcTest({IdeaController.class, TradeController.class})
class DocEntryControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    IdeaService ideaService;

    @MockitoBean
    TradeService tradeService;

    private DocEntryService<?, ?> service(String base) {
        return base.equals("/api/ideas") ? ideaService : tradeService;
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/ideas", "/api/trades"})
    void categoryNameMustBePresentAndUnique(String base) throws Exception {
        mvc.perform(post(base + "/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(startsWith("name ")));
        mvc.perform(put(base + "/categories/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest());
        verify(service(base), never()).createCategory(anyString());
        verify(service(base), never()).updateCategory(anyLong(), any());

        doReturn(Optional.empty()).when(service(base)).createCategory("AI");
        mvc.perform(post(base + "/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" AI \"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("分类「AI」已存在"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/ideas", "/api/trades"})
    void deletingCategoryMapsResultToStatus(String base) throws Exception {
        doReturn(CategoryDeleteResult.HAS_ENTRIES).when(service(base)).deleteCategory(1L);
        doReturn(CategoryDeleteResult.NOT_FOUND).when(service(base)).deleteCategory(2L);
        doReturn(CategoryDeleteResult.DELETED).when(service(base)).deleteCategory(3L);

        mvc.perform(delete(base + "/categories/1")).andExpect(status().isConflict());
        mvc.perform(delete(base + "/categories/2")).andExpect(status().isNotFound());
        mvc.perform(delete(base + "/categories/3")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/ideas", "/api/trades"})
    void entryNeedsTitleAndRatingWithinZeroToFive(String base) throws Exception {
        mvc.perform(post(base).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(startsWith("title ")));
        mvc.perform(put(base + "/1").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch(base + "/1/rating")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":6}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(startsWith("rating ")));
        mvc.perform(patch(base + "/1/rating")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verify(service(base), never()).create(any(), any(), any(), any(), any());
        verify(service(base), never()).update(anyLong(), any(), any(), any(), any(), any());
        verify(service(base), never()).updateRating(anyLong(), anyInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/ideas", "/api/trades"})
    void blankSearchReturnsNothingWithoutQuerying(String base) throws Exception {
        mvc.perform(get(base + "/search").param("keyword", "  "))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        verify(service(base), never()).search(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/ideas", "/api/trades"})
    void entryDtoFlattensCategoryAndFormatsTimestamps(String base) throws Exception {
        LocalDateTime created = LocalDateTime.of(2026, 11, 29, 9, 30, 15);
        Object entry = base.equals("/api/ideas") ? idea(created) : trade(created);
        doReturn(entry).when(service(base)).create("t", null, null, null, null);

        mvc.perform(post(base).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"t\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.categoryId").value(3))
                .andExpect(jsonPath("$.categoryName").value("AI"))
                .andExpect(jsonPath("$.rating").value(4))
                .andExpect(jsonPath("$.createdAt").value("2026-11-29T09:30:15"))
                .andExpect(jsonPath("$.updatedAt").value("2026-11-29T09:30:15"));
    }

    @Test
    void ideaCommentNeedsContent() throws Exception {
        mvc.perform(post("/api/ideas/1/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(startsWith("content ")));
        mvc.perform(put("/api/ideas/1/comments/2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        verify(ideaService, never()).createComment(anyLong(), any());
        verify(ideaService, never()).updateComment(anyLong(), anyLong(), any());
    }

    private static Idea idea(LocalDateTime time) {
        IdeaCategory cat = new IdeaCategory();
        cat.setId(3L);
        cat.setName("AI");
        Idea idea = new Idea();
        idea.setId(7L);
        idea.setTitle("t");
        idea.setCategory(cat);
        idea.setRating(4);
        idea.setCreatedAt(time);
        idea.setUpdatedAt(time);
        return idea;
    }

    private static Trade trade(LocalDateTime time) {
        TradeCategory cat = new TradeCategory();
        cat.setId(3L);
        cat.setName("AI");
        Trade trade = new Trade();
        trade.setId(7L);
        trade.setTitle("t");
        trade.setCategory(cat);
        trade.setRating(4);
        trade.setCreatedAt(time);
        trade.setUpdatedAt(time);
        return trade;
    }
}
