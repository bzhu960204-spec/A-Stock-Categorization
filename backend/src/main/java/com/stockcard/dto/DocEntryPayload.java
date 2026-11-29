package com.stockcard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/**
 * Create / update a {@code DocEntry}; the title is trimmed. On update every field is replaced: a null {@code categoryId}
 * moves the entry out of its folder. {@code rating} is clamped to 0-5.
 */
public record DocEntryPayload(
        @Nullable Long categoryId,
        @Nullable @Size(max = 100) String subCategory,
        @NotBlank @Size(max = 200) String title,
        @Nullable String content,
        @Nullable Integer rating) {}
