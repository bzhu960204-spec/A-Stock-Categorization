package com.stockcard.repository;

import com.stockcard.entity.FetchLogBase;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** What the shared sync framework needs from either monitor's fetch-log table. */
@NoRepositoryBean
public interface FetchLogRepository<E extends FetchLogBase> extends JpaRepository<E, Long> {

    List<E> findTop20ByOrderByIdDesc();

    List<E> findByStatus(String status);

    List<E> findByRunIdOrderByIdAsc(String runId);

    Optional<E> findFirstByRunIdNotNullOrderByIdDesc();
}
