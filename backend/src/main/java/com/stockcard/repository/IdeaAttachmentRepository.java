package com.stockcard.repository;

import com.stockcard.entity.IdeaAttachment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdeaAttachmentRepository extends JpaRepository<IdeaAttachment, Long> {
    List<IdeaAttachment> findByIdeaIdOrderByCreatedAtDesc(Long ideaId);
}
