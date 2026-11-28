package com.stockcard.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "mv_manual_series")
@Data
@NoArgsConstructor
public class MvManualSeries {

    @Id
    @Column(length = 48)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 20)
    private String unit;

    @Column(length = 500)
    private String description;

    /** Shown as a card on the overview (V-U5). */
    @Column(nullable = false)
    private boolean pinned;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
