package com.stockcard.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** An in-app valuation notification raised by an {@link MvAlertRule}. */
@Entity
@Table(name = "mv_alert")
@Data
@NoArgsConstructor
public class MvAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long ruleId;

    /** LEVEL_CHANGE / THRESHOLD_ON / THRESHOLD_OFF */
    @Column(nullable = false, length = 30)
    private String alertType;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 2000)
    private String detail;

    private LocalDate refDate;

    @Column(nullable = false)
    private boolean acknowledged;

    @Column(nullable = false)
    private LocalDateTime createdAt;
}
