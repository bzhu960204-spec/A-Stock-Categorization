package com.stockcard.repository;

import com.stockcard.entity.MarketEvent;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MarketEventRepository extends JpaRepository<MarketEvent, Long> {

    List<MarketEvent> findByEventDateBetweenOrderByEventDateAsc(LocalDate start, LocalDate end);

    List<MarketEvent> findByEventDateOrderByCreatedAtAsc(LocalDate date);
}
