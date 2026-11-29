package com.stockcard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SectorRequest(@NotBlank @Size(max = 255) String name) {
    public String trimmedName() {
        return name.trim();
    }
}
