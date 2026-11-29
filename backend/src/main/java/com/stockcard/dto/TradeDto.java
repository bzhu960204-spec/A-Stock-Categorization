package com.stockcard.dto;

import com.stockcard.entity.Trade;

public record TradeDto(
        Long id,
        Long categoryId,
        String categoryName,
        String subCategory,
        String title,
        String content,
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
