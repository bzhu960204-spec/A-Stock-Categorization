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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ideas add archiving (per idea and per folder), attachments and comments on top of {@link DocEntryService}. */
@Service
public class IdeaService extends DocEntryService<Idea, IdeaCategory> {

    private final IdeaCategoryRepository ideaCategoryRepository;
    private final IdeaRepository ideaRepository;
    private final IdeaAttachmentRepository attachmentRepository;
    private final IdeaCommentRepository commentRepository;
    private final AttachmentStorage attachmentStorage;

    public IdeaService(
            IdeaCategoryRepository categoryRepository,
            IdeaRepository ideaRepository,
            IdeaAttachmentRepository attachmentRepository,
            IdeaCommentRepository commentRepository,
            AttachmentStorage attachmentStorage) {
        super(categoryRepository, ideaRepository, IdeaCategory::new, Idea::new);
        this.ideaCategoryRepository = categoryRepository;
        this.ideaRepository = ideaRepository;
        this.attachmentRepository = attachmentRepository;
        this.commentRepository = commentRepository;
        this.attachmentStorage = attachmentStorage;
    }

    // ── Categories ────────────────────────────────────────────────────────────

    /** 归档整个文件夹：把该文件夹下所有未归档文章一并归档，并把文件夹标记为归档。 */
    @Transactional
    public Optional<IdeaCategory> archiveCategory(Long id) {
        return ideaCategoryRepository.findById(id).map(cat -> {
            LocalDateTime now = LocalDateTime.now();
            List<Idea> active = ideaRepository.findByCategoryIdAndArchivedFalseOrderByCreatedAtDesc(id);
            active.forEach(idea -> {
                idea.setArchived(true);
                idea.setArchivedAt(now);
            });
            ideaRepository.saveAll(active);
            cat.setArchived(true);
            return ideaCategoryRepository.save(cat);
        });
    }

    /** 恢复整个文件夹：把该文件夹下所有已归档文章一并恢复，并把文件夹标记为活跃。 */
    @Transactional
    public Optional<IdeaCategory> unarchiveCategory(Long id) {
        return ideaCategoryRepository.findById(id).map(cat -> {
            List<Idea> archived = ideaRepository.findByCategoryIdAndArchivedTrueOrderByCreatedAtDesc(id);
            archived.forEach(idea -> {
                idea.setArchived(false);
                idea.setArchivedAt(null);
            });
            ideaRepository.saveAll(archived);
            cat.setArchived(false);
            return ideaCategoryRepository.save(cat);
        });
    }

    // ── Ideas ─────────────────────────────────────────────────────────────────

    /** Active (non-archived) ideas only; archived ones are listed by {@link #getArchived()}. */
    @Override
    public List<Idea> getAll(Long categoryId) {
        if (categoryId != null) {
            return ideaRepository.findByCategoryIdAndArchivedFalseOrderByCreatedAtDesc(categoryId);
        }
        return ideaRepository.findByArchivedFalseOrderByCreatedAtDesc();
    }

    public List<Idea> getArchived() {
        return ideaRepository.findByArchivedTrueOrderByCreatedAtDesc();
    }

    /** The rows of its attachments go with the idea (ON DELETE CASCADE, V10); their files are removed after commit. */
    @Override
    @Transactional
    public boolean delete(Long id) {
        List<String> files = attachmentRepository.findByIdeaIdOrderByCreatedAtDesc(id).stream()
                .map(IdeaAttachment::getStoragePath)
                .toList();
        boolean deleted = super.delete(id);
        if (deleted) attachmentStorage.deleteAfterCommit(files);
        return deleted;
    }

    @Transactional
    public Optional<Idea> setArchived(Long id, boolean archived) {
        return ideaRepository.findById(id).map(idea -> {
            idea.setArchived(archived);
            idea.setArchivedAt(archived ? LocalDateTime.now() : null);
            // 恢复单篇时，若其文件夹处于归档态，则一并恢复文件夹（否则该文章无处显示）
            if (!archived && idea.getCategory() != null && idea.getCategory().isArchived()) {
                idea.getCategory().setArchived(false);
                ideaCategoryRepository.save(idea.getCategory());
            }
            return ideaRepository.save(idea);
        });
    }

    // ── Attachments ───────────────────────────────────────────────────────────

    public Optional<List<IdeaAttachment>> listAttachments(Long ideaId) {
        if (!ideaRepository.existsById(ideaId)) {
            return Optional.empty();
        }
        return Optional.of(attachmentRepository.findByIdeaIdOrderByCreatedAtDesc(ideaId));
    }

    public IdeaAttachment saveAttachment(Long ideaId, String fileName, String contentType, long size, byte[] data) {
        String path = attachmentStorage.store(ideaId, data);
        try {
            IdeaAttachment attachment = new IdeaAttachment();
            attachment.setIdeaId(ideaId);
            attachment.setFileName(fileName);
            attachment.setContentType(contentType);
            attachment.setFileSize(size);
            attachment.setStoragePath(path);
            return attachmentRepository.save(attachment);
        } catch (RuntimeException e) {
            attachmentStorage.discard(path);
            throw e;
        }
    }

    public Optional<IdeaAttachment> getAttachment(Long ideaId, Long attachmentId) {
        return attachmentRepository
                .findById(attachmentId)
                .filter(a -> a.getIdeaId().equals(ideaId));
    }

    /** Empty when the attachment's file is missing from {@code app.files.dir}. */
    public Optional<byte[]> readAttachment(IdeaAttachment attachment) {
        return attachmentStorage.read(attachment.getStoragePath());
    }

    @Transactional
    public boolean deleteAttachment(Long ideaId, Long attachmentId) {
        return attachmentRepository
                .findById(attachmentId)
                .filter(a -> a.getIdeaId().equals(ideaId))
                .map(a -> {
                    attachmentRepository.delete(a);
                    attachmentStorage.deleteAfterCommit(List.of(a.getStoragePath()));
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
