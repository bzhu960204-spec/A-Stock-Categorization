package com.stockcard.repository;

import com.stockcard.dto.StockSummary;
import com.stockcard.entity.Stock;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockRepository extends JpaRepository<Stock, Long> {
    Optional<Stock> findByCode(String code);

    List<Stock> findByNameContaining(String name);

    // 一次性抓取分类，避免序列化时的 N+1
    @Override
    @EntityGraph(attributePaths = "categories")
    List<Stock> findAll();

    // 详情：完整档案 + 分类
    @EntityGraph(attributePaths = "categories")
    Optional<Stock> findWithCategoriesById(Long id);

    // ── 列表摘要（不读取 CLOB 档案字段；分类由 findCategoryPairs 另行批量加载）──

    String SUMMARY_SELECT = "SELECT new com.stockcard.dto.StockSummary(s.id, s.code, s.name, s.notes, s.market, "
            + "s.researchValue, s.recommender, s.archived, s.archivedAt) FROM Stock s ";

    @Query(SUMMARY_SELECT + "WHERE s.archived = :archived ORDER BY s.id")
    List<StockSummary> findSummariesByArchived(@Param("archived") boolean archived);

    @Query(SUMMARY_SELECT + "WHERE s.id IN :ids ORDER BY s.id")
    List<StockSummary> findSummariesByIdIn(@Param("ids") Collection<Long> ids);

    /** [stockId, Category] pairs for the given stocks. */
    @Query("SELECT s.id, c FROM Stock s JOIN s.categories c WHERE s.id IN :ids ORDER BY c.id")
    List<Object[]> findCategoryPairs(@Param("ids") Collection<Long> ids);

    // 并集：包含任意一个分类的股票（排除归档）
    @EntityGraph(attributePaths = "categories")
    @Query("SELECT DISTINCT s FROM Stock s JOIN s.categories c WHERE c.id IN :categoryIds AND s.archived = false")
    List<Stock> findByAnyCategoryIds(@Param("categoryIds") Set<Long> categoryIds);

    @Query("SELECT DISTINCT s.id FROM Stock s JOIN s.categories c WHERE c.id IN :categoryIds AND s.archived = false")
    List<Long> findIdsByAnyCategoryIds(@Param("categoryIds") Set<Long> categoryIds);

    // 交集：同时包含所有分类的股票（排除归档）
    @Query(
            "SELECT s.id FROM Stock s JOIN s.categories c WHERE c.id IN :categoryIds AND s.archived = false GROUP BY s.id HAVING COUNT(DISTINCT c.id) = :count")
    List<Long> findIdsByAllCategoryIds(@Param("categoryIds") Set<Long> categoryIds, @Param("count") long count);

    // 关键字搜索：匹配任一档案字段，或命中文档/日志/财报的股票 id（排除归档；多个字段为 @Lob CLOB，走原生 SQL）
    @Query(
            value = "SELECT id FROM stocks WHERE archived = false AND ("
                    + "LOWER(code) LIKE :kw OR LOWER(name) LIKE :kw OR LOWER(notes) LIKE :kw OR "
                    + "LOWER(recommender) LIKE :kw OR LOWER(business) LIKE :kw OR LOWER(customers) LIKE :kw OR "
                    + "LOWER(competitors) LIKE :kw OR LOWER(strengths) LIKE :kw OR LOWER(structural_weaknesses) LIKE :kw OR "
                    + "LOWER(future) LIKE :kw OR LOWER(founder_ceo_holding) LIKE :kw OR LOWER(industry_position) LIKE :kw OR id IN (:ids)) "
                    + "ORDER BY id",
            nativeQuery = true)
    List<Long> searchIdsByFieldsOrIds(@Param("kw") String kw, @Param("ids") Set<Long> ids);
}
