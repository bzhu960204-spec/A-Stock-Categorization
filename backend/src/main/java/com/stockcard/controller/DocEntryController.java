package com.stockcard.controller;

import com.stockcard.dto.DocCategoryPayload;
import com.stockcard.dto.DocEntryPayload;
import com.stockcard.dto.DocRatingPayload;
import com.stockcard.entity.DocCategory;
import com.stockcard.entity.DocEntry;
import com.stockcard.service.DocEntryService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Category and entry endpoints shared by Idea and Trade; subclasses add {@code @RestController} and the base path.
 *
 * @param <D> response DTO of an entry
 */
public abstract class DocEntryController<E extends DocEntry<C>, C extends DocCategory, D> {

    private final DocEntryService<E, C> service;

    protected DocEntryController(DocEntryService<E, C> service) {
        this.service = service;
    }

    protected abstract D toDto(E entry);

    // ── Category endpoints ────────────────────────────────────────────────────

    @GetMapping("/categories")
    public List<C> getAllCategories() {
        return service.getAllCategories();
    }

    @PostMapping("/categories")
    public ResponseEntity<C> createCategory(@Valid @RequestBody DocCategoryPayload payload) {
        if (payload.name() == null || payload.name().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        return service.createCategory(payload.name().trim())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(409).build());
    }

    @PutMapping("/categories/{id}")
    public ResponseEntity<C> updateCategory(@PathVariable Long id, @Valid @RequestBody DocCategoryPayload payload) {
        return service.updateCategory(id, payload.name())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/categories/{id}")
    public ResponseEntity<Void> deleteCategory(@PathVariable Long id) {
        return switch (service.deleteCategory(id)) {
            case NOT_FOUND -> ResponseEntity.notFound().build();
            case HAS_ENTRIES -> ResponseEntity.status(409).build();
            case DELETED -> ResponseEntity.ok().build();
        };
    }

    // ── Entry endpoints ───────────────────────────────────────────────────────

    @GetMapping
    public List<D> getAll(@RequestParam(required = false) Long categoryId) {
        return toDtos(service.getAll(categoryId));
    }

    @GetMapping("/search")
    public List<D> search(@RequestParam String keyword) {
        if (keyword.isBlank()) return List.of();
        return toDtos(service.search(keyword));
    }

    @PostMapping
    public ResponseEntity<D> create(@Valid @RequestBody DocEntryPayload payload) {
        if (payload.title() == null || payload.title().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        E saved = service.create(
                payload.title(), payload.content(), payload.subCategory(), payload.rating(), payload.categoryId());
        return ResponseEntity.ok(toDto(saved));
    }

    @PutMapping("/{id}")
    public ResponseEntity<D> update(@PathVariable Long id, @Valid @RequestBody DocEntryPayload payload) {
        return service.update(
                        id,
                        payload.title(),
                        payload.content(),
                        payload.subCategory(),
                        payload.rating(),
                        payload.categoryId())
                .map(entry -> ResponseEntity.ok(toDto(entry)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PatchMapping("/{id}/rating")
    public ResponseEntity<D> updateRating(@PathVariable Long id, @RequestBody DocRatingPayload body) {
        if (body.rating() == null || body.rating() < 0 || body.rating() > 5) {
            return ResponseEntity.badRequest().build();
        }
        return service.updateRating(id, body.rating())
                .map(entry -> ResponseEntity.ok(toDto(entry)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        return service.delete(id)
                ? ResponseEntity.ok().build()
                : ResponseEntity.notFound().build();
    }

    protected List<D> toDtos(List<E> entries) {
        return entries.stream().map(this::toDto).toList();
    }
}
