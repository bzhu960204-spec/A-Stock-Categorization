package com.stockcard.service;

import com.stockcard.entity.DocCategory;
import com.stockcard.entity.DocEntry;
import com.stockcard.repository.DocCategoryRepository;
import com.stockcard.repository.DocEntryRepository;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.transaction.annotation.Transactional;

/** Rules shared by Idea and Trade: uniquely named folders, rated rich-text entries, keyword search. */
public abstract class DocEntryService<E extends DocEntry<C>, C extends DocCategory> {

    public enum CategoryDeleteResult {
        NOT_FOUND,
        HAS_ENTRIES,
        DELETED
    }

    protected final DocCategoryRepository<C> categoryRepository;
    protected final DocEntryRepository<E> entryRepository;
    private final Supplier<C> newCategory;
    private final Supplier<E> newEntry;

    protected DocEntryService(
            DocCategoryRepository<C> categoryRepository,
            DocEntryRepository<E> entryRepository,
            Supplier<C> newCategory,
            Supplier<E> newEntry) {
        this.categoryRepository = categoryRepository;
        this.entryRepository = entryRepository;
        this.newCategory = newCategory;
        this.newEntry = newEntry;
    }

    /** Entries listed in the module, newest first; {@code categoryId == null} means all folders. */
    public abstract List<E> getAll(Long categoryId);

    // ── Categories ────────────────────────────────────────────────────────────

    public List<C> getAllCategories() {
        return categoryRepository.findAll();
    }

    /** empty = a category with this name already exists (conflict). */
    public Optional<C> createCategory(String name) {
        if (categoryRepository.existsByName(name)) {
            return Optional.empty();
        }
        C cat = newCategory.get();
        cat.setName(name);
        return Optional.of(categoryRepository.save(cat));
    }

    public Optional<C> updateCategory(Long id, String name) {
        return categoryRepository.findById(id).map(cat -> {
            if (name != null && !name.isBlank()) {
                cat.setName(name.trim());
            }
            return categoryRepository.save(cat);
        });
    }

    @Transactional
    public CategoryDeleteResult deleteCategory(Long id) {
        if (!categoryRepository.existsById(id)) {
            return CategoryDeleteResult.NOT_FOUND;
        }
        if (entryRepository.countByCategoryId(id) > 0) {
            return CategoryDeleteResult.HAS_ENTRIES;
        }
        categoryRepository.deleteById(id);
        return CategoryDeleteResult.DELETED;
    }

    // ── Entries ───────────────────────────────────────────────────────────────

    public boolean exists(Long id) {
        return entryRepository.existsById(id);
    }

    public List<E> search(String keyword) {
        return entryRepository.searchByKeyword(SearchPatterns.contains(keyword));
    }

    public E create(String title, String content, String subCategory, Integer rating, Long categoryId) {
        E entry = newEntry.get();
        entry.setTitle(title.trim());
        entry.setContent(content);
        entry.setSubCategory(subCategory);
        if (rating != null) entry.setRating(clampRating(rating));
        if (categoryId != null) {
            categoryRepository.findById(categoryId).ifPresent(entry::setCategory);
        }
        return entryRepository.save(entry);
    }

    public Optional<E> update(
            Long id, String title, String content, String subCategory, Integer rating, Long categoryId) {
        return entryRepository.findById(id).map(entry -> {
            if (title != null && !title.isBlank()) {
                entry.setTitle(title.trim());
            }
            entry.setContent(content);
            entry.setSubCategory(subCategory);
            if (rating != null) entry.setRating(clampRating(rating));
            if (categoryId != null) {
                categoryRepository.findById(categoryId).ifPresent(entry::setCategory);
            } else {
                entry.setCategory(null);
            }
            return entryRepository.save(entry);
        });
    }

    public Optional<E> updateRating(Long id, int rating) {
        return entryRepository.findById(id).map(entry -> {
            entry.setRating(rating);
            return entryRepository.save(entry);
        });
    }

    @Transactional
    public boolean delete(Long id) {
        return entryRepository
                .findById(id)
                .map(entry -> {
                    // Child rows (idea comments / attachments) go with it (ON DELETE CASCADE, V10).
                    entryRepository.delete(entry);
                    return true;
                })
                .orElse(false);
    }

    private static int clampRating(int rating) {
        return Math.max(0, Math.min(5, rating));
    }
}
