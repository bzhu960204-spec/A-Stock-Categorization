package com.stockcard.dto;

import com.stockcard.entity.TechCyclePhase;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Quarters are optional: a missing start quarter means Q1, a missing end quarter means Q4. */
public record TechCyclePhaseRequest(
        @NotBlank @Size(max = 200) String title,

        @Pattern(regexp = "BUDDING|GROWTH|BOOM|MATURE|DECLINE|CUSTOM", message = "不是有效的阶段类型")
        String phaseType,

        @NotNull @Min(1) @Max(9999) Integer startYear,
        @Min(1) @Max(4) Integer startQuarter,
        @NotNull @Min(1) @Max(9999) Integer endYear,
        @Min(1) @Max(4) Integer endQuarter,
        String notes,
        Integer sortOrder) {
    @Schema(hidden = true) // validation hook, not a request field
    @AssertTrue(message = "结束时间不能早于开始时间")
    public boolean isEndNotBeforeStart() {
        if (startYear == null || endYear == null) return true; // reported by @NotNull
        int start = startYear * 4 + (startQuarter == null ? 1 : startQuarter);
        int end = endYear * 4 + (endQuarter == null ? 4 : endQuarter);
        return end >= start;
    }

    public TechCyclePhase toEntity() {
        TechCyclePhase p = new TechCyclePhase();
        p.setTitle(title.trim());
        p.setPhaseType(phaseType);
        p.setStartYear(startYear);
        p.setStartQuarter(startQuarter);
        p.setEndYear(endYear);
        p.setEndQuarter(endQuarter);
        p.setNotes(notes);
        p.setSortOrder(sortOrder == null ? 0 : sortOrder);
        return p;
    }
}
