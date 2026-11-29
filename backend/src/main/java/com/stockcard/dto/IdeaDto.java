package com.stockcard.dto;

import com.stockcard.entity.Idea;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@NullMarked
public record IdeaDto(
        Long id,
        @Nullable Long categoryId,
        @Nullable String categoryName,
        @Nullable String subCategory,
        String title,
        @Nullable String content,
        int rating,
        boolean archived,
        @Nullable String archivedAt,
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
