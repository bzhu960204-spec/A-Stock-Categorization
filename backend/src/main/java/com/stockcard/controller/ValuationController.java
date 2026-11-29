package com.stockcard.controller;

import com.stockcard.dto.ValuationCompany;
import com.stockcard.dto.ValuationSnapshotRequest;
import com.stockcard.entity.ValuationSnapshot;
import com.stockcard.service.ValuationService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/valuations")
public class ValuationController {

    private final ValuationService valuationService;

    public ValuationController(ValuationService valuationService) {
        this.valuationService = valuationService;
    }

    // ── Snapshots ──────────────────────────────────────────────────────────

    @GetMapping("/snapshots")
    public List<ValuationSnapshot> getSnapshots(@RequestParam(required = false) String ticker) {
        return valuationService.list(ticker);
    }

    @PostMapping("/snapshots")
    public ValuationSnapshot create(@Valid @RequestBody ValuationSnapshotRequest snapshot) {
        return valuationService.create(snapshot.toEntity());
    }

    @PutMapping("/snapshots/{id}")
    public ResponseEntity<ValuationSnapshot> update(
            @PathVariable Long id, @Valid @RequestBody ValuationSnapshotRequest snapshot) {
        return valuationService
                .update(id, snapshot.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/snapshots/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        return valuationService.delete(id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    // ── Companies (distinct tickers) ───────────────────────────────────────

    @GetMapping("/companies")
    public List<ValuationCompany> getCompanies() {
        return valuationService.companies();
    }
}
