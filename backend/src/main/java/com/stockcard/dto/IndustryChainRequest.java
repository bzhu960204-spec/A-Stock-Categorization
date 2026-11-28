package com.stockcard.dto;

import com.stockcard.entity.IndustryChain;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record IndustryChainRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank String content
) {
    public IndustryChain toEntity() {
        IndustryChain c = new IndustryChain();
        c.setTitle(title.trim());
        c.setContent(content.trim());
        return c;
    }
}