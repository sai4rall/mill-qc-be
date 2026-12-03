package com.pafpl.qc.repository;

import com.pafpl.qc.entity.RiceReport;
import com.pafpl.qc.domain.Enums.Shift;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RiceReportRepository extends JpaRepository<RiceReport, Long> {
    Optional<RiceReport> findByUnitIdAndReportDateAndShift(Long unitId, LocalDate reportDate, Shift shift);

    /** The same, with the row locked until the transaction ends: saves and submits of one report run one at a time. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from RiceReport r where r.unitId = :unitId and r.reportDate = :date and r.shift = :shift")
    Optional<RiceReport> lockByKey(@org.springframework.data.repository.query.Param("unitId") Long unitId,
                                   @org.springframework.data.repository.query.Param("date") LocalDate date,
                                   @org.springframework.data.repository.query.Param("shift") Shift shift);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select r from RiceReport r where r.id = :id")
    Optional<RiceReport> lockById(@org.springframework.data.repository.query.Param("id") Long id);
    List<RiceReport> findByReportDateBetweenOrderByReportDateDescShiftAsc(LocalDate from, LocalDate to);
}
