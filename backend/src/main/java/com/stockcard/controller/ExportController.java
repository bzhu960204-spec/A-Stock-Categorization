package com.stockcard.controller;

import com.stockcard.service.export.DataExportService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** "Export all data" (plan section 8): a zip of everything the user entered, see {@link DataExportService}. */
@RestController
@RequestMapping("/api/admin")
public class ExportController {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final DataExportService exportService;

    public ExportController(DataExportService exportService) {
        this.exportService = exportService;
    }

    /** Written straight to the response (not as an async stream, so the servlet async timeout does not apply). */
    @GetMapping("/export")
    public void export(HttpServletResponse response) throws IOException {
        String name = "stockcard-export-" + LocalDateTime.now().format(STAMP) + ".zip";
        response.setContentType("application/zip");
        response.setHeader(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment()
                        .filename(name, StandardCharsets.UTF_8)
                        .build()
                        .toString());
        exportService.export(response.getOutputStream());
        response.flushBuffer();
    }
}
