package com.stockcard.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "valuation_snapshots")
@Data
@NoArgsConstructor
@NullMarked // API docs: every property present; @Nullable ones may be null (see OpenApiConfig)
public class ValuationSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 股票代码，如 "AAPL" / "600519" */
    @NotBlank
    @Size(max = 20)
    @Column(nullable = false, length = 20)
    private String ticker;

    /** 公司名称，如 "Apple Inc." */
    @NotBlank
    @Size(max = 100)
    @Column(nullable = false, length = 100)
    private String companyName;

    /** 本次估值的快照日期（可以是任意历史日期） */
    @NotNull
    @Column(nullable = false)
    private LocalDate snapshotDate;

    /** 市盈率 Price / Earnings */
    private @Nullable Double pe;

    /** 市销率 Price / Sales */
    private @Nullable Double ps;

    /** 预期市盈率 Next Twelve Months P/E */
    private @Nullable Double ntmPe;

    /** 预期市销率 Next Twelve Months P/S */
    private @Nullable Double ntmPs;

    /** 毛利率（百分比，如 45.2 表示 45.2%） */
    private @Nullable Double grossMargin;

    /** 过去四季度毛利率（Q1=最新季度，Q4=最早），百分比，如 45.2 表示 45.2% */
    private @Nullable Double grossMarginQ1;

    private @Nullable Double grossMarginQ2;
    private @Nullable Double grossMarginQ3;
    private @Nullable Double grossMarginQ4;

    /** 净利率（百分比） */
    private @Nullable Double netMargin;

    /** 扣非净利润率 TTM Non-GAAP Net Margin（百分比） */
    private @Nullable Double nonGaapNetMargin;

    /** 过去四季度净利率（Q1=最新季度，Q4=最早），百分比，如 5.2 表示 5.2% */
    private @Nullable Double netMarginQ1;

    private @Nullable Double netMarginQ2;
    private @Nullable Double netMarginQ3;
    private @Nullable Double netMarginQ4;

    /** FCF multiple（自由现金流倍数）*/
    private @Nullable Double fcfMultiple;

    /** Forward FCF multiple（预期自由现金流倍数）*/
    private @Nullable Double fwdFcfMultiple;

    /** TTM ROIC 最近四年（Y1=最早，Y4=最新），百分比，如 18.5 表示 18.5% */
    private @Nullable Double ttmRoicY1;

    private @Nullable Double ttmRoicY2;
    private @Nullable Double ttmRoicY3;
    private @Nullable Double ttmRoicY4;

    /** 可选备注 */
    @Size(max = 500)
    @Column(length = 500)
    private @Nullable String notes;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    public void prePersist() {
        createdAt = LocalDateTime.now();
    }
}
