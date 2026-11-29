package com.stockcard.entity;

import jakarta.persistence.*;
import java.util.HashSet;
import java.util.Set;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

@Entity
@Table(name = "stocks")
@Data
@NoArgsConstructor
@NullMarked // API docs: every property present; @Nullable ones may be null (see OpenApiConfig)
public class Stock {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String code; // 股票代码，如 "600519"

    @Column(nullable = false)
    private String name; // 股票名称，如 "贵州茅台"

    @Column(length = 1000)
    private @Nullable String notes; // 备注/基本情况

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String business; // 业务

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String customers; // 客户

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String competitors; // 竞争对手

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String strengths; // 竞争优势

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String structuralWeaknesses; // 结构性弱点

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String future; // 面向未来

    @Lob
    @Column(name = "strengths_weaknesses", insertable = false, updatable = false)
    private @Nullable String strengthsWeaknessesLegacy; // 兼容历史单字段数据

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String founderCeoHolding; // 创始人CEO及持股

    @Lob
    @Column(columnDefinition = "CLOB")
    private @Nullable String industryPosition; // 行业地位（行业排名、各业务市占率等）

    @Column(length = 10)
    private String market = "CN"; // CN = A股, US = 美股

    @Column(name = "research_value")
    private @Nullable Integer researchValue = 0; // 研究价值评级 0-5星

    @Column(length = 100)
    private @Nullable String recommender; // 推荐人（可选）

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean archived = false; // 是否已归档

    private java.time.@Nullable LocalDateTime archivedAt; // 归档时间，恢复时置 null

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "stock_categories",
            joinColumns = @JoinColumn(name = "stock_id"),
            inverseJoinColumns = @JoinColumn(name = "category_id"))
    private Set<Category> categories = new HashSet<>();
}
