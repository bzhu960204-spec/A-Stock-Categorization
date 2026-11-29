package com.stockcard.dto;

import jakarta.validation.constraints.Size;

/**
 * Create / update a {@code DocEntry}. A blank title is rejected on create (400) and keeps the old title on update; a
 * null {@code categoryId} on update moves the entry out of its folder; {@code rating} is clamped to 0-5.
 */
public record DocEntryPayload(
        Long categoryId,
        @Size(max = 100) String subCategory,
        @Size(max = 200) String title,
        String content,
        Integer rating) {}
