package com.stockcard.repository;

import com.stockcard.entity.TechCyclePhase;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TechCyclePhaseRepository extends JpaRepository<TechCyclePhase, Long> {
    List<TechCyclePhase> findByTechCycleIdOrderBySortOrderAscStartYearAsc(Long techCycleId);
}
