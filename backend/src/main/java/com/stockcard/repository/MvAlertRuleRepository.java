package com.stockcard.repository;

import com.stockcard.entity.MvAlertRule;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MvAlertRuleRepository extends JpaRepository<MvAlertRule, Long> {

    List<MvAlertRule> findAllByOrderByIdAsc();
}
