package com.stockcard.dto;

import com.stockcard.entity.Category;
import java.time.LocalDateTime;
import java.util.List;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Stock list row: everything the list views need, without the long profile (CLOB) fields.
 * The full record is served by {@code GET /api/stocks/{id}}.
 */
@NullMarked
public record StockSummary(
        Long id,
        String code,
        String name,
        @Nullable String notes,
        String market,
        @Nullable Integer researchValue,
        @Nullable String recommender,
        boolean archived,
        @Nullable LocalDateTime archivedAt,
        List<Category> categories) {
    /** JPQL constructor projection; categories are attached afterwards with {@link #withCategories}. */
    public StockSummary(
            Long id,
            String code,
            String name,
            String notes,
            String market,
            Integer researchValue,
            String recommender,
            boolean archived,
            LocalDateTime archivedAt) {
        this(id, code, name, notes, market, researchValue, recommender, archived, archivedAt, List.of());
    }

    public StockSummary withCategories(List<Category> newCategories) {
        return new StockSummary(
                id,
                code,
                name,
                notes,
                market,
                researchValue,
                recommender,
                archived,
                archivedAt,
                List.copyOf(newCategories));
    }
}
