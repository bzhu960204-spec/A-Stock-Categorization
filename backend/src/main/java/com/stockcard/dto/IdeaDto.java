package com.stockcard.dto;

import com.stockcard.entity.Idea;

public record IdeaDto(
        Long id,
        Long categoryId,
        String categoryName,
        String subCategory,
        String title,
        String content,
        int rating,
        boolean archived,
        String archivedAt,
        String createdAt,
        String updatedAt) {

    public static IdeaDto from(Idea idea) {
        DocEntryFields f = DocEntryFields.of(idea);
        return new IdeaDto(
                idea.getId(),
                f.categoryId(),
                f.categoryName(),
                idea.getSubCategory(),
                idea.getTitle(),
                idea.getContent(),
                idea.getRating(),
                idea.isArchived(),
                DocEntryFields.timestamp(idea.getArchivedAt()),
                f.createdAt(),
                f.updatedAt());
    }
}
