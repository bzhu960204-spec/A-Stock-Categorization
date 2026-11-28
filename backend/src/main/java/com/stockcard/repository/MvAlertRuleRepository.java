package com.stockcard.repository;

import com.stockcard.entity.MvAlertRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MvAlertRuleRepository extends JpaRepository<MvAlertRule, Long> {

    List<MvAlertRule> findAllByOrderByIdAsc();
}
