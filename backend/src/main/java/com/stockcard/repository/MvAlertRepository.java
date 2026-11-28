package com.stockcard.repository;

import com.stockcard.entity.MvAlert;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MvAlertRepository extends JpaRepository<MvAlert, Long> {

    List<MvAlert> findAllByOrderByIdDesc(Pageable pageable);

    List<MvAlert> findByAcknowledgedFalseOrderByIdDesc(Pageable pageable);

    long countByAcknowledgedFalse();

    @Modifying
    @Query("update MvAlert a set a.acknowledged = true where a.acknowledged = false")
    int acknowledgeAll();
}
