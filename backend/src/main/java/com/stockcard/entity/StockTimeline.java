package com.stockcard.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "stock_timeline")
@Data
@NoArgsConstructor
@NullMarked // API docs: every property present; @Nullable ones may be null (see OpenApiConfig)
public class StockTimeline {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long stockId;

    @Column(nullable = false)
    private String stockCode;

    @Column(nullable = false)
    private String stockName;

    @Column(nullable = false, length = 50)
    private String actionType; // CREATE / UPDATE / CATEGORY / DELETE

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String description;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
