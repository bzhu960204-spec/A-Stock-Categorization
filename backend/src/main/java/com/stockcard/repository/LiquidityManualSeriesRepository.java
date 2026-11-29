package com.stockcard.repository;

import com.stockcard.entity.LiquidityManualSeries;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface LiquidityManualSeriesRepository extends JpaRepository<LiquidityManualSeries, String> {

    List<LiquidityManualSeries> findAllByOrderByCodeAsc();
}
