package com.stockcard.controller;

import com.stockcard.dto.TechCyclePhaseRequest;
import com.stockcard.dto.TechCycleRequest;
import com.stockcard.entity.TechCycle;
import com.stockcard.entity.TechCyclePhase;
import com.stockcard.service.TechCycleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tech-cycles")
@RequiredArgsConstructor
public class TechCycleController {

    private final TechCycleService techCycleService;

    // ── Tech Cycles ──────────────────────────────────────────────────────────

    @GetMapping
    public List<TechCycle> getAllCycles() {
        return techCycleService.getAllCycles();
    }

    @PostMapping
    public TechCycle createCycle(@Valid @RequestBody TechCycleRequest cycle) {
        return techCycleService.createCycle(cycle.toEntity());
    }

    @PutMapping("/{id}")
    public ResponseEntity<TechCycle> updateCycle(@PathVariable Long id,
                                                  @Valid @RequestBody TechCycleRequest details) {
        return techCycleService.updateCycle(id, details.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCycle(@PathVariable Long id) {
        techCycleService.deleteCycle(id);
        return ResponseEntity.ok().build();
    }

    // ── Phases ───────────────────────────────────────────────────────────────

    @GetMapping("/{id}/phases")
    public List<TechCyclePhase> getPhases(@PathVariable Long id) {
        return techCycleService.getPhases(id);
    }

    @PostMapping("/{id}/phases")
    public ResponseEntity<TechCyclePhase> createPhase(@PathVariable Long id,
                                                       @Valid @RequestBody TechCyclePhaseRequest phase) {
        return techCycleService.createPhase(id, phase.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/{id}/phases/{phaseId}")
    public ResponseEntity<TechCyclePhase> updatePhase(@PathVariable Long id,
                                                       @PathVariable Long phaseId,
                                                       @Valid @RequestBody TechCyclePhaseRequest details) {
        return techCycleService.updatePhase(id, phaseId, details.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}/phases/{phaseId}")
    public ResponseEntity<Void> deletePhase(@PathVariable Long id,
                                             @PathVariable Long phaseId) {
        return techCycleService.deletePhase(id, phaseId)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }
}
