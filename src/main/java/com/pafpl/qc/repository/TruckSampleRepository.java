package com.pafpl.qc.repository;

import com.pafpl.qc.entity.TruckSample;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TruckSampleRepository extends JpaRepository<TruckSample, Long> {

    /** One organization's samples of a day, newest first. */
    List<TruckSample> findByOrgIdAndSampleDateOrderByCollectedAtDescIdDesc(Long orgId, LocalDate sampleDate);

    /** Earlier samples of the same truck that day (repeats), oldest first. */
    List<TruckSample> findByOrgIdAndSampleDateAndTruckKeyOrderByCollectedAtAscIdAsc(Long orgId, LocalDate sampleDate, String truckKey);

    /** The turnaround report: one organization's samples in a date range, filtered, newest first, one page at a time. */
    @Query(value = """
            select s from TruckSample s
            where s.orgId = :orgId and s.sampleDate >= :from and s.sampleDate <= :to
              and (:unitId is null or s.unitId = :unitId)
              and (:truck is null or s.truckKey like :truck)
              and (:status is null or (:status = 'AT_LAB' and s.labSubmittedAt is not null) or (:status = 'WAITING' and s.labSubmittedAt is null))
            order by s.collectedAt desc, s.id desc""",
           countQuery = """
            select count(s) from TruckSample s
            where s.orgId = :orgId and s.sampleDate >= :from and s.sampleDate <= :to
              and (:unitId is null or s.unitId = :unitId)
              and (:truck is null or s.truckKey like :truck)
              and (:status is null or (:status = 'AT_LAB' and s.labSubmittedAt is not null) or (:status = 'WAITING' and s.labSubmittedAt is null))""")
    org.springframework.data.domain.Page<TruckSample> report(@Param("orgId") Long orgId, @Param("from") LocalDate from, @Param("to") LocalDate to,
                                                              @Param("unitId") Long unitId, @Param("truck") String truck, @Param("status") String status,
                                                              org.springframework.data.domain.Pageable page);

    /** Collection and lab times of every sample matching the same filters (for the report's totals and averages). */
    @Query("""
            select s.collectedAt, s.labSubmittedAt from TruckSample s
            where s.orgId = :orgId and s.sampleDate >= :from and s.sampleDate <= :to
              and (:unitId is null or s.unitId = :unitId)
              and (:truck is null or s.truckKey like :truck)
              and (:status is null or (:status = 'AT_LAB' and s.labSubmittedAt is not null) or (:status = 'WAITING' and s.labSubmittedAt is null))""")
    List<Object[]> reportTimes(@Param("orgId") Long orgId, @Param("from") LocalDate from, @Param("to") LocalDate to,
                               @Param("unitId") Long unitId, @Param("truck") String truck, @Param("status") String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from TruckSample s where s.id = :id")
    Optional<TruckSample> lockById(@Param("id") Long id);
}
