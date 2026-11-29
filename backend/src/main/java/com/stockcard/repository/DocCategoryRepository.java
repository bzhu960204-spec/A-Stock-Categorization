package com.stockcard.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

@NoRepositoryBean
public interface DocCategoryRepository<C> extends JpaRepository<C, Long> {
    boolean existsByName(String name);
}
