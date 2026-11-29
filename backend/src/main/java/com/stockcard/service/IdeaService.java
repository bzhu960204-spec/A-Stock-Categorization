package com.stockcard.service;

import com.stockcard.entity.Idea;
import com.stockcard.entity.IdeaAttachment;
import com.stockcard.entity.IdeaCategory;
import com.stockcard.entity.IdeaComment;
import com.stockcard.repository.IdeaAttachmentRepository;
import com.stockcard.repository.IdeaCategoryRepository;
import com.stockcard.repository.IdeaCommentRepository;
import com.stockcard.repository.IdeaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class IdeaService {

    private final IdeaCategoryRepository categoryRepository;
    private final IdeaRepository ideaRepository;
    private final IdeaAttachmentRepository attachmentRepository;
    private final IdeaCommentRepository commentRepository;

    public enum CategoryDeleteResult {
        NOT_FOUND,
        HAS_IDEAS,
        DELETED
    }

    // ── Categories ────────────────────────────────────────────────────────────

    public List<IdeaCategory> getAllCategories() {
        return categoryRepository.findAll();
    }

    /** empty = a category with this name already exists (conflict). */
    public Optional<IdeaCategory> createCategory(String name) {
        if (categoryRepository.existsByName(name)) {
            return Optional.empty();
        }
        IdeaCategory cat = new IdeaCategory();
        cat.setName(name);
        return Optional.of(categoryRepository.save(cat));
    }

    public Optional<IdeaCategory> updateCategory(Long id, String name) {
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
        if (ideaRepository.countByCategoryId(id) > 0) {
            return CategoryDeleteResult.HAS_IDEAS;
        }
        categoryRepository.deleteById(id);
        return CategoryDeleteResult.DELETED;
    }

    /** 归档整个文件夹：把该文件夹下所有未归档文章一并归档，并把文件夹标记为归档。 */
    @Transactional
    public Optional<IdeaCategory> archiveCategory(Long id) {
        return categoryRepository.findById(id).map(cat -> {
            LocalDateTime now = LocalDateTime.now();
            List<Idea> active = ideaRepository.findByCategoryIdAndArchivedFalseOrderByCreatedAtDesc(id);
            active.forEach(idea -> {
                idea.setArchived(true);
                idea.setArchivedAt(now);
            });
            ideaRepository.saveAll(active);
            cat.setArchived(true);
            return categoryRepository.save(cat);
        });
    }

    /** 恢复整个文件夹：把该文件夹下所有已归档文章一并恢复，并把文件夹标记为活跃。 */
    @Transactional
    public Optional<IdeaCategory> unarchiveCategory(Long id) {
        return categoryRepository.findById(id).map(cat -> {
            List<Idea> archived = ideaRepository.findByCategoryIdAndArchivedTrueOrderByCreatedAtDesc(id);
            archived.forEach(idea -> {
                idea.setArchived(false);
                idea.setArchivedAt(null);
            });
            ideaRepository.saveAll(archived);
            cat.setArchived(false);
            return categoryRepository.save(cat);
        });
    }

    // ── Ideas ─────────────────────────────────────────────────────────────────

    public boolean ideaExists(Long id) {
        return ideaRepository.existsById(id);
    }

    public List<Idea> getAll(Long categoryId) {
        if (categoryId != null) {
            return ideaRepository.findByCategoryIdAndArchivedFalseOrderByCreatedAtDesc(categoryId);
        }
        return ideaRepository.findByArchivedFalseOrderByCreatedAtDesc();
    }

    public List<Idea> getArchived() {
        return ideaRepository.findByArchivedTrueOrderByCreatedAtDesc();
    }

    @Transactional
    public Optional<Idea> setArchived(Long id, boolean archived) {
        return ideaRepository.findById(id).map(idea -> {
            idea.setArchived(archived);
            idea.setArchivedAt(archived ? LocalDateTime.now() : null);
            // 恢复单篇时，若其文件夹处于归档态，则一并恢复文件夹（否则该文章无处显示）
            if (!archived && idea.getCategory() != null && idea.getCategory().isArchived()) {
                idea.getCategory().setArchived(false);
                categoryRepository.save(idea.getCategory());
            }
            return ideaRepository.save(idea);
        });
    }

    public List<Idea> search(String keyword) {
        return ideaRepository.searchByKeyword(SearchPatterns.contains(keyword));
    }

    public Idea create(String title, String content, String subCategory, Integer rating, Long categoryId) {
        Idea idea = new Idea();
        idea.setTitle(title.trim());
        idea.setContent(content);
        idea.setSubCategory(subCategory);
        if (rating != null) idea.setRating(Math.max(0, Math.min(5, rating)));
        if (categoryId != null) {
            categoryRepository.findById(categoryId).ifPresent(idea::setCategory);
        }
        return ideaRepository.save(idea);
    }

    public Optional<Idea> update(
            Long id, String title, String content, String subCategory, Integer rating, Long categoryId) {
        return ideaRepository.findById(id).map(idea -> {
            if (title != null && !title.isBlank()) {
                idea.setTitle(title.trim());
            }
            idea.setContent(content);
            idea.setSubCategory(subCategory);
            if (rating != null) idea.setRating(Math.max(0, Math.min(5, rating)));
            if (categoryId != null) {
                categoryRepository.findById(categoryId).ifPresent(idea::setCategory);
            } else {
                idea.setCategory(null);
            }
            return ideaRepository.save(idea);
        });
    }

    public Optional<Idea> updateRating(Long id, int rating) {
        return ideaRepository.findById(id).map(idea -> {
            idea.setRating(rating);
            return ideaRepository.save(idea);
        });
    }

    @Transactional
    public boolean delete(Long id) {
        return ideaRepository
                .findById(id)
                .map(idea -> {
                    // Comments and attachments go with it (ON DELETE CASCADE, V10).
                    ideaRepository.delete(idea);
                    return true;
                })
                .orElse(false);
    }

    // ── Attachments ───────────────────────────────────────────────────────────

    public Optional<List<IdeaAttachment>> listAttachments(Long ideaId) {
        if (!ideaRepository.existsById(ideaId)) {
            return Optional.empty();
        }
        return Optional.of(attachmentRepository.findByIdeaIdOrderByCreatedAtDesc(ideaId));
    }

    public IdeaAttachment saveAttachment(Long ideaId, String fileName, String contentType, long size, byte[] data) {
        IdeaAttachment attachment = new IdeaAttachment();
        attachment.setIdeaId(ideaId);
        attachment.setFileName(fileName);
        attachment.setContentType(contentType);
        attachment.setFileSize(size);
        attachment.setData(data);
        return attachmentRepository.save(attachment);
    }

    public Optional<IdeaAttachment> getAttachment(Long ideaId, Long attachmentId) {
        return attachmentRepository
                .findById(attachmentId)
                .filter(a -> a.getIdeaId().equals(ideaId));
    }

    @Transactional
    public boolean deleteAttachment(Long ideaId, Long attachmentId) {
        return attachmentRepository
                .findById(attachmentId)
                .filter(a -> a.getIdeaId().equals(ideaId))
                .map(a -> {
                    attachmentRepository.delete(a);
                    return true;
                })
                .orElse(false);
    }

    // ── Comments ──────────────────────────────────────────────────────────────

    public Optional<List<IdeaComment>> listComments(Long ideaId) {
        if (!ideaRepository.existsById(ideaId)) {
            return Optional.empty();
        }
        return Optional.of(commentRepository.findByIdeaIdOrderByCreatedAtAsc(ideaId));
    }

    public IdeaComment createComment(Long ideaId, String content) {
        IdeaComment comment = new IdeaComment();
        comment.setIdeaId(ideaId);
        comment.setContent(content);
        return commentRepository.save(comment);
    }

    public Optional<IdeaComment> updateComment(Long ideaId, Long commentId, String content) {
        return commentRepository
                .findById(commentId)
                .filter(c -> c.getIdeaId().equals(ideaId))
                .map(c -> {
                    if (content != null && !content.isBlank()) {
                        c.setContent(content);
                    }
                    return commentRepository.save(c);
                });
    }

    @Transactional
    public boolean deleteComment(Long ideaId, Long commentId) {
        return commentRepository
                .findById(commentId)
                .filter(c -> c.getIdeaId().equals(ideaId))
                .map(c -> {
                    commentRepository.delete(c);
                    return true;
                })
                .orElse(false);
    }
}
