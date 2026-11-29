package com.stockcard.repository;

import com.stockcard.entity.StockDocument;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockDocumentRepository extends JpaRepository<StockDocument, Long> {
    List<StockDocument> findByStockIdOrderByCreatedAtDesc(Long stockId);

    @Query(
            value =
                    "SELECT DISTINCT stock_id FROM stock_documents WHERE LOWER(title) LIKE :pattern OR LOWER(content) LIKE :pattern OR LOWER(COALESCE(category,'')) LIKE :pattern",
            nativeQuery = true)
    Set<Long> findStockIdsByTitleOrContentContaining(@Param("pattern") String pattern);

    List<StockDocument> findByStockIdAndCategoryIgnoreCaseOrderByCreatedAtDesc(Long stockId, String category);
}
