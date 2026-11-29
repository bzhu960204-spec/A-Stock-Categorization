package com.stockcard.repository;

import com.stockcard.entity.LiquidityFetchLog;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public interface LiquidityFetchLogRepository extends FetchLogRepository<LiquidityFetchLog> {

    Optional<LiquidityFetchLog> findFirstBySourceOrderByIdDesc(String source);

    List<LiquidityFetchLog> findTop10BySourceOrderByIdDesc(String source);

    Optional<LiquidityFetchLog> findFirstBySourceAndStatusOrderByIdDesc(String source, String status);

    Optional<LiquidityFetchLog> findFirstByStatusOrderByIdDesc(String status);
}
