package com.stockcard.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "ideas")
@Data
@NoArgsConstructor
public class Idea implements DocEntry<IdeaCategory> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "category_id")
    private IdeaCategory category;

    @Column(nullable = false, length = 200)
    private String title;

    /** 子分类标签（自由文本，隶属于文件夹分类之下） */
    @Column(length = 100)
    private String subCategory;

    /** Investment thesis / notes in rich-text (HTML from Tiptap) */
    @Lob
    @Column(columnDefinition = "CLOB")
    private String content;

    /** 评星 0-5，0 表示未评星 */
    @Column(nullable = false, columnDefinition = "integer default 0")
    private int rating = 0;

    /** 是否已归档 */
    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean archived = false;

    /** 归档时间，恢复时置 null */
    private LocalDateTime archivedAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
