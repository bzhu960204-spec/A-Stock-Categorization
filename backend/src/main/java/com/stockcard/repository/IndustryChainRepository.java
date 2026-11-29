package com.stockcard.repository;

import com.stockcard.entity.IndustryChain;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IndustryChainRepository extends JpaRepository<IndustryChain, Long> {
    List<IndustryChain> findByStockIdOrderByCreatedAtAsc(Long stockId);
}
