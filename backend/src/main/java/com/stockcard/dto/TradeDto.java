package com.stockcard.dto;

import com.stockcard.entity.Trade;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public record TradeDto(
        Long id,
        @Nullable Long categoryId,
        @Nullable String categoryName,
        @Nullable String subCategory,
        String title,
        @Nullable String content,
        int rating,
        String createdAt,
        String updatedAt) {

    public static TradeDto from(Trade trade) {
        DocEntryFields f = DocEntryFields.of(trade);
        return new TradeDto(
                trade.getId(),
                f.categoryId(),
                f.categoryName(),
                trade.getSubCategory(),
                trade.getTitle(),
                trade.getContent(),
                trade.getRating(),
                f.createdAt(),
                f.updatedAt());
    }
}
