package com.stockcard.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockcard.service.export.DataExportService;
import java.io.OutputStream;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ExportController.class)
class ExportControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DataExportService exportService;

    @Test
    void exportIsAZipDownloadWithATimestampedName() throws Exception {
        doAnswer(inv -> {
                    inv.getArgument(0, OutputStream.class).write(new byte[] {'P', 'K'});
                    return null;
                })
                .when(exportService)
                .export(any());

        mvc.perform(get("/api/admin/export"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string(
                                "Content-Disposition",
                                Matchers.matchesPattern(
                                        "attachment; filename=\"stockcard-export-\\d{8}-\\d{6}\\.zip\".*")))
                .andExpect(content().bytes(new byte[] {'P', 'K'}));
    }
}
