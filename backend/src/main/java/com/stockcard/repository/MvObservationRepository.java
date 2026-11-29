package com.stockcard.repository;

import com.stockcard.entity.MvObservation;
import com.stockcard.entity.MvObservationId;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface MvObservationRepository extends JpaRepository<MvObservation, MvObservationId> {

    @Query(
            "select o from MvObservation o where o.seriesCode = :code and o.obsDate >= :from and o.obsDate <= :to order by o.obsDate asc")
    List<MvObservation> findRange(@Param("code") String code, @Param("from") LocalDate from, @Param("to") LocalDate to);

    boolean existsBySeriesCode(String seriesCode);

    boolean existsBySource(String source);

    /** The newest observations of one series, newest first. */
    List<MvObservation> findBySeriesCodeOrderByObsDateDesc(String seriesCode, Pageable page);

    /** Any row at all: an EXISTS-style probe instead of count() over the whole table. */
    Optional<MvObservation> findFirstBy();

    /** [source, max(obsDate)] for every source, in one scan instead of one query per source. */
    @Query("select o.source, max(o.obsDate) from MvObservation o group by o.source")
    List<Object[]> maxObsDateBySourceGrouped();

    @Query("select max(o.obsDate) from MvObservation o where o.seriesCode = :code")
    LocalDate maxObsDate(@Param("code") String code);

    @Query("select max(o.obsDate) from MvObservation o where o.source = :source")
    LocalDate maxObsDateBySource(@Param("source") String source);

    /** [seriesCode, max(obsDate)] for every stored series. */
    @Query("select o.seriesCode, max(o.obsDate) from MvObservation o group by o.seriesCode")
    List<Object[]> maxObsDateByCode();

    @Modifying
    @Query("delete from MvObservation o where o.seriesCode = :code")
    int deleteAllBySeriesCode(@Param("code") String code);
}
