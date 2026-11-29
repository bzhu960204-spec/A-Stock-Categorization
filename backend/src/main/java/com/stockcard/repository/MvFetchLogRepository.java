package com.stockcard.repository;

import com.stockcard.entity.MvFetchLog;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public interface MvFetchLogRepository extends FetchLogRepository<MvFetchLog> {

    Optional<MvFetchLog> findFirstBySourceOrderByIdDesc(String source);

    List<MvFetchLog> findTop10BySourceOrderByIdDesc(String source);

    Optional<MvFetchLog> findFirstBySourceAndStatusInOrderByIdDesc(String source, Collection<String> statuses);

    Optional<MvFetchLog> findFirstByStatusInOrderByIdDesc(Collection<String> statuses);
}
