package com.pafpl.qc.repository;

import com.pafpl.qc.entity.QualityLimit;
import com.pafpl.qc.domain.Enums.ReportType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QualityLimitRepository extends JpaRepository<QualityLimit, Long> {
    List<QualityLimit> findByOrgIdAndReportType(Long orgId, ReportType reportType);
    List<QualityLimit> findByOrgId(Long orgId);
}
