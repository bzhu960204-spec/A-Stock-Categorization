package com.stockcard.entity;

import java.time.LocalDateTime;

/**
 * Rich-text entry filed under an optional {@link DocCategory}, with a free-text sub-category and a 0-5 rating. Shared
 * by Idea and Trade; implemented by Lombok-generated accessors.
 */
public interface DocEntry<C extends DocCategory> {
    Long getId();

    C getCategory();

    void setCategory(C category);

    String getTitle();

    void setTitle(String title);

    String getSubCategory();

    void setSubCategory(String subCategory);

    String getContent();

    void setContent(String content);

    int getRating();

    void setRating(int rating);

    LocalDateTime getCreatedAt();

    LocalDateTime getUpdatedAt();
}
