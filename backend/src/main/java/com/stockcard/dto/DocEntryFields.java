package com.stockcard.dto;

import com.stockcard.entity.DocCategory;
import com.stockcard.entity.DocEntry;
import java.time.LocalDateTime;

/** Derived fields shared by the {@link DocEntry} response DTOs (flattened category, ISO-8601 timestamps). */
record DocEntryFields(Long categoryId, String categoryName, String createdAt, String updatedAt) {

    static DocEntryFields of(DocEntry<?> entry) {
        DocCategory category = entry.getCategory();
        return new DocEntryFields(
                category != null ? category.getId() : null,
                category != null ? category.getName() : null,
                timestamp(entry.getCreatedAt()),
                timestamp(entry.getUpdatedAt()));
    }

    static String timestamp(LocalDateTime time) {
        return time != null ? time.toString() : null;
    }
}
