package com.stockcard.entity;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One source's part of one sync run; the liquidity and market valuation monitors each keep these in their own table. */
@MappedSuperclass
@Getter
@Setter
public abstract class FetchLogBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Shared by every source of one run (C3); null for rows written before run ids existed. */
    @Column(length = 36)
    private String runId;

    @Column(nullable = false, length = 20)
    private String source;

    /** INCREMENTAL / FULL */
    @Column(nullable = false, length = 20)
    private String mode;

    private LocalDate rangeFrom;

    private LocalDate rangeTo;

    @Column(nullable = false)
    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    /** RUNNING / SUCCESS / PARTIAL / FAILED / SKIPPED */
    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false)
    private int rowsUpserted;

    @Column(length = 1000)
    private String message;
}
