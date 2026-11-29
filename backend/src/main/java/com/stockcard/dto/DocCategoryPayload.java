package com.stockcard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Create / rename a {@code DocCategory}; the name is trimmed. */
public record DocCategoryPayload(@NotBlank @Size(max = 100) String name) {}
