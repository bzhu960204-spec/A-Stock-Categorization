package com.stockcard.controller;

import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.entity.IdeaAttachment;
import com.stockcard.service.IdeaService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(IdeaController.class)
class IdeaAttachmentControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    IdeaService ideaService;

    private IdeaAttachment attachment(byte[] bytes) {
        IdeaAttachment a = new IdeaAttachment();
        a.setId(5L);
        a.setIdeaId(1L);
        a.setFileName("研报 v2.pdf");
        a.setContentType("application/pdf");
        a.setFileSize((long) bytes.length);
        a.setStoragePath("idea-attachments/1/abc");
        a.setCreatedAt(LocalDateTime.of(2026, 11, 29, 10, 0));
        doReturn(Optional.of(a)).when(ideaService).getAttachment(1L, 5L);
        return a;
    }

    @Test
    void downloadServesTheFileWithTheOriginalHeaders() throws Exception {
        byte[] bytes = "%PDF-1.7".getBytes(StandardCharsets.US_ASCII);
        IdeaAttachment a = attachment(bytes);
        doReturn(Optional.of(bytes)).when(ideaService).readAttachment(a);

        mvc.perform(get("/api/ideas/1/attachments/5/download"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().longValue("Content-Length", bytes.length))
                .andExpect(header().string(
                                "Content-Disposition",
                                "attachment; filename=\"__ v2.pdf\"; "
                                        + "filename*=UTF-8''%E7%A0%94%E6%8A%A5%20v2.pdf"))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void missingFileIs404WithAMessage() throws Exception {
        IdeaAttachment a = attachment(new byte[] {1});
        doReturn(Optional.empty()).when(ideaService).readAttachment(a);

        mvc.perform(get("/api/ideas/1/attachments/5/download"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("附件文件不存在"));
    }

    @Test
    void unknownAttachmentIs404() throws Exception {
        doReturn(Optional.empty()).when(ideaService).getAttachment(1L, 6L);

        mvc.perform(get("/api/ideas/1/attachments/6/download")).andExpect(status().isNotFound());
    }
}
