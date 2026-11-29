package com.stockcard.dto;

import com.stockcard.entity.TechCycle;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TechCycleRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 500) String description,
        @Size(max = 20) String color) {
    public TechCycle toEntity() {
        TechCycle c = new TechCycle();
        c.setName(name.trim());
        c.setDescription(description);
        c.setColor(color);
        return c;
    }
}
