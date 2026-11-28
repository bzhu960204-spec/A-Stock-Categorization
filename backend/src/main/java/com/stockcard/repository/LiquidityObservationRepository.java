package com.stockcard.repository;

import com.stockcard.entity.LiquidityObservation;
import com.stockcard.entity.LiquidityObservationId;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface LiquidityObservationRepository extends JpaRepository<LiquidityObservation, LiquidityObservationId> {

    List<LiquidityObservation> findBySeriesCodeAndObsDateBetweenOrderByObsDateAsc(String seriesCode, LocalDate from, LocalDate to);

    List<LiquidityObservation> findBySeriesCodeInAndObsDateBetweenOrderBySeriesCodeAscObsDateAsc(Collection<String> seriesCodes,
                                                                                                  LocalDate from, LocalDate to);

    boolean existsBySeriesCode(String seriesCode);

    boolean existsBySource(String source);

    /** The newest observations of one series, newest first. */
    List<LiquidityObservation> findBySeriesCodeOrderByObsDateDesc(String seriesCode, Pageable page);

    /** Any row at all: an EXISTS-style probe instead of count() over the whole table. */
    Optional<LiquidityObservation> findFirstBy();

    /** [source, max(obsDate)] for every source, in one scan instead of one query per source. */
    @Query("select o.source, max(o.obsDate) from LiquidityObservation o group by o.source")
    List<Object[]> maxObsDateBySourceGrouped();

    @Query("select min(o.obsDate) from LiquidityObservation o where o.seriesCode = :code")
    LocalDate minObsDate(@Param("code") String code);

    @Query("select max(o.obsDate) from LiquidityObservation o where o.source = :source")
    LocalDate maxObsDateBySource(@Param("source") String source);

    /** [seriesCode, max(obsDate)] for every stored series. */
    @Query("select o.seriesCode, max(o.obsDate) from LiquidityObservation o group by o.seriesCode")
    List<Object[]> maxObsDateByCode();

    @Modifying
    @Query("delete from LiquidityObservation o where o.seriesCode = :code")
    int deleteAllBySeriesCode(@Param("code") String code);
}
