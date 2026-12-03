package com.pafpl.qc.repository;

import com.pafpl.qc.entity.DryerReport;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DryerReportRepository extends JpaRepository<DryerReport, Long> {
    Optional<DryerReport> findByUnitIdAndReportDate(Long unitId, LocalDate reportDate);

    /** The same, with the row locked until the transaction ends: saves and submits of one report run one at a time. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from DryerReport r where r.unitId = :unitId and r.reportDate = :date")
    Optional<DryerReport> lockByKey(@org.springframework.data.repository.query.Param("unitId") Long unitId,
                                    @org.springframework.data.repository.query.Param("date") LocalDate date);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from DryerReport r where r.id = :id")
    Optional<DryerReport> lockById(@org.springframework.data.repository.query.Param("id") Long id);
    List<DryerReport> findByReportDateBetweenOrderByReportDateDesc(LocalDate from, LocalDate to);
}
