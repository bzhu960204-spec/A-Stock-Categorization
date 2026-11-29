package com.stockcard.repository;

import com.stockcard.entity.MvManualSeries;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MvManualSeriesRepository extends JpaRepository<MvManualSeries, String> {

    List<MvManualSeries> findAllByOrderByCodeAsc();
}
