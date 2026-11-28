package com.stockcard.repository;

import com.stockcard.entity.MvFactsetReport;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface MvFactsetReportRepository extends JpaRepository<MvFactsetReport, LocalDate> {

    List<MvFactsetReport> findAllByOrderByWeekFridayDesc(Pageable pageable);

    List<MvFactsetReport> findByWeekFridayGreaterThanEqual(LocalDate from);

    /** The newest week with this status (the outage guard re-fetches the newest PARSED file). */
    Optional<MvFactsetReport> findFirstByStatusOrderByWeekFridayDesc(String status);

    /** The newest weeks with this status, for the per-field hit rates. */
    List<MvFactsetReport> findByStatusOrderByWeekFridayDesc(String status, Pageable pageable);
}
