package com.stockcard.controller;

import com.stockcard.dto.EarningsReportRequest;
import com.stockcard.dto.StockDocumentRequest;
import com.stockcard.dto.StockRequest;
import com.stockcard.dto.StockSummary;
import com.stockcard.entity.EarningsReport;
import com.stockcard.entity.Stock;
import com.stockcard.entity.StockDocument;
import com.stockcard.entity.StockTimeline;
import com.stockcard.service.StockService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/stocks")
@RequiredArgsConstructor
public class StockController {

    private final StockService stockService;

    /** Summaries only (no long profile fields); open a stock via {@code GET /api/stocks/{id}}. */
    @GetMapping
    public List<StockSummary> getAllStocks() {
        return stockService.findAll();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Stock> getStock(@PathVariable Long id) {
        return stockService
                .findById(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    public Stock createStock(@Valid @RequestBody StockRequest stock) {
        return stockService.create(stock.toEntity());
    }

    @PutMapping("/{id}")
    public ResponseEntity<Stock> updateStock(@PathVariable Long id, @Valid @RequestBody StockRequest stockDetails) {
        return stockService
                .update(id, stockDetails.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteStock(@PathVariable Long id) {
        return stockService.delete(id)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }

    // ── Archive ───────────────────────────────────────────────────────────────

    @GetMapping("/archived")
    public List<StockSummary> getArchivedStocks() {
        return stockService.findArchived();
    }

    @PatchMapping("/{id}/archive")
    public ResponseEntity<Stock> archiveStock(@PathVariable Long id) {
        return stockService
                .setArchived(id, true)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/{id}/unarchive")
    public ResponseEntity<Stock> unarchiveStock(@PathVariable Long id) {
        return stockService
                .setArchived(id, false)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/documents")
    public ResponseEntity<List<StockDocument>> getStockDocuments(@PathVariable Long id) {
        return stockService
                .listDocuments(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/documents")
    public ResponseEntity<StockDocument> createStockDocument(
            @PathVariable Long id, @Valid @RequestBody StockDocumentRequest payload) {
        return stockService
                .createDocument(id, payload.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/{stockId}/documents/{docId}")
    public ResponseEntity<StockDocument> updateStockDocument(
            @PathVariable Long stockId, @PathVariable Long docId, @Valid @RequestBody StockDocumentRequest payload) {
        return stockService
                .updateDocument(stockId, docId, payload.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{stockId}/documents/{docId}")
    public ResponseEntity<Void> deleteStockDocument(@PathVariable Long stockId, @PathVariable Long docId) {
        return stockService.deleteDocument(stockId, docId)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }

    // ── Earnings Reports ──────────────────────────────────────────────────────

    @GetMapping("/{id}/earnings")
    public ResponseEntity<List<EarningsReport>> getEarningsReports(@PathVariable Long id) {
        return stockService
                .listEarnings(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/earnings")
    public ResponseEntity<EarningsReport> createEarningsReport(
            @PathVariable Long id, @Valid @RequestBody EarningsReportRequest payload) {
        return stockService
                .createEarnings(id, payload.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/{stockId}/earnings/{reportId}")
    public ResponseEntity<EarningsReport> updateEarningsReport(
            @PathVariable Long stockId,
            @PathVariable Long reportId,
            @Valid @RequestBody EarningsReportRequest payload) {
        return stockService
                .updateEarnings(stockId, reportId, payload.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{stockId}/earnings/{reportId}")
    public ResponseEntity<Void> deleteEarningsReport(@PathVariable Long stockId, @PathVariable Long reportId) {
        return stockService.deleteEarnings(stockId, reportId)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }

    // 单独更新研究价值评级
    @PatchMapping("/{id}/research-value")
    public ResponseEntity<Stock> updateResearchValue(@PathVariable Long id, @RequestBody Map<String, Integer> body) {
        Integer value = body.get("researchValue");
        if (value == null || value < 0 || value > 5) {
            return ResponseEntity.badRequest().build();
        }
        return stockService
                .updateResearchValue(id, value)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // 给股票设置分类
    @PutMapping("/{id}/categories")
    public ResponseEntity<Stock> setCategories(@PathVariable Long id, @RequestBody Set<Long> categoryIds) {
        return stockService
                .setCategories(id, categoryIds)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/timeline")
    public ResponseEntity<List<StockTimeline>> getStockTimeline(@PathVariable Long id) {
        return stockService
                .getTimeline(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // 筛选：按分类过滤 (mode: union/intersection)
    @GetMapping("/filter")
    public List<StockSummary> filterByCategories(
            @RequestParam Set<Long> categoryIds, @RequestParam(defaultValue = "union") String mode) {
        return stockService.filter(categoryIds, mode);
    }

    // 搜索股票（代码、名称及所有档案字段 + 文档内容 + 日志描述，数据库查询）
    @GetMapping("/search")
    public List<StockSummary> searchStocks(@RequestParam String keyword) {
        return stockService.search(keyword);
    }
}
