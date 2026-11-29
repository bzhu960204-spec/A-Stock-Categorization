package com.stockcard.dto;

import com.stockcard.entity.MarketEvent;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public record MarketEventRequest(
        @NotBlank @Size(max = 255) String title,
        @NotNull LocalDate eventDate,
        String description,
        @Size(max = 50) String category,

        @Pattern(regexp = "HIGH|MEDIUM|LOW", message = "必须是 HIGH / MEDIUM / LOW")
        @Schema(allowableValues = {"HIGH", "MEDIUM", "LOW"})
        String importance) {
    public MarketEvent toEntity() {
        MarketEvent e = new MarketEvent();
        e.setTitle(title.trim());
        e.setEventDate(eventDate);
        e.setDescription(description);
        e.setCategory(category);
        e.setImportance(importance);
        return e;
    }
}
