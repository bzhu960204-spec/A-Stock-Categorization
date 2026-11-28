package com.stockcard.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** A valuation alert rule (stage 5): see V9__stage5_alerts_pinned.sql for the semantics. */
@Entity
@Table(name = "mv_alert_rule")
@Data
@NoArgsConstructor
public class MvAlertRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** LEVEL_CHANGE / ABOVE / BELOW */
    @Column(nullable = false, length = 20)
    private String ruleType;

    /** TEMPERATURE or a series code. */
    @Column(nullable = false, length = 48)
    private String seriesCode;

    private Double threshold;

    @Column(nullable = false)
    private double hysteresis;

    @Column(nullable = false)
    private boolean enabled;

    @Column(nullable = false)
    private boolean builtin;

    /** Confirmed state: ON / OFF, or the thermometer level; null before the first evaluation. */
    @Column(length = 40)
    private String state;

    /** "STATE|yyyy-mm-dd": a new state first seen on that day, confirmed when it is still there on a later day. */
    @Column(length = 60)
    private String pendingState;

    @Column(nullable = false)
    private LocalDateTime updatedAt;
}
