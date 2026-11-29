package com.stockcard.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "tech_cycles")
@Data
@NoArgsConstructor
@NullMarked // API docs: every property present; @Nullable ones may be null (see OpenApiConfig)
public class TechCycle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 技术/板块名称，如"人工智能"、"新能源汽车" */
    @Column(nullable = false, length = 200)
    private String name;

    /** 简短描述 */
    @Column(length = 500)
    private @Nullable String description;

    /** 标识颜色（hex，如 #6366f1） */
    @Column(length = 20)
    private @Nullable String color;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
