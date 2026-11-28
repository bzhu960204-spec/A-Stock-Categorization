package com.stockcard.controller;

import com.stockcard.dto.IndustryChainRequest;
import com.stockcard.entity.IndustryChain;
import com.stockcard.service.IndustryChainService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/stocks/{stockId}/industry-chains")
@RequiredArgsConstructor
public class IndustryChainController {

    private final IndustryChainService industryChainService;

    @GetMapping
    public ResponseEntity<List<IndustryChain>> getIndustryChains(@PathVariable Long stockId) {
        return industryChainService.list(stockId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<IndustryChain> createIndustryChain(
            @PathVariable Long stockId,
            @Valid @RequestBody IndustryChainRequest payload) {
        return industryChainService.create(stockId, payload.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/{chainId}")
    public ResponseEntity<IndustryChain> updateIndustryChain(
            @PathVariable Long stockId,
            @PathVariable Long chainId,
            @Valid @RequestBody IndustryChainRequest payload) {
        return industryChainService.update(stockId, chainId, payload.toEntity())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{chainId}")
    public ResponseEntity<Void> deleteIndustryChain(
            @PathVariable Long stockId,
            @PathVariable Long chainId) {
        return industryChainService.delete(stockId, chainId)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }
}
