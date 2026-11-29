package com.stockcard.repository;

import com.stockcard.entity.IdeaComment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IdeaCommentRepository extends JpaRepository<IdeaComment, Long> {
    List<IdeaComment> findByIdeaIdOrderByCreatedAtAsc(Long ideaId);
}
