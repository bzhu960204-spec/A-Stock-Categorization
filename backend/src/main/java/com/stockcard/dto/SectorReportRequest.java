package com.stockcard.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Editable report fields for create/update. {@code targetSectorId} (update only) moves the report;
 * {@code rating} is optional and left unchanged when absent.
 */
public record SectorReportRequest(
        @NotBlank @Size(max = 255) String title,
        String content,
        @Size(max = 255) String source,
        @Size(max = 255) String reportDate,
        @Size(max = 100) String category,
        @Min(0) @Max(5) Integer rating,
        Long targetSectorId
) {
}