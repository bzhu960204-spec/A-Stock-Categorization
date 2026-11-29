package com.stockcard.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

@NoRepositoryBean
public interface DocEntryRepository<E> extends JpaRepository<E, Long> {
    long countByCategoryId(Long categoryId);

    /** Case-insensitive match on title / content; each module declares it as a native query on its own table. */
    List<E> searchByKeyword(String kw);
}
