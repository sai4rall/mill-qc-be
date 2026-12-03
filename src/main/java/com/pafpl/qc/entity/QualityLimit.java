package com.pafpl.qc.entity;

import com.pafpl.qc.domain.Enums.*;
import jakarta.persistence.*;

import java.math.BigDecimal;

/** Acceptable range of one reading. A null lineId applies to every line of the report type; a line-specific row wins. */
@Entity
@Table(name = "quality_limits")
public class QualityLimit {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "org_id", nullable = false)
    private Long orgId;
    @Enumerated(EnumType.STRING)
    @Column(name = "report_type", nullable = false, length = 10)
    private ReportType reportType;
    @Column(name = "line_id")
    private Long lineId;
    @Column(nullable = false, length = 30)
    private String parameter;
    @Column(name = "min_value", precision = 7, scale = 2)
    private BigDecimal minValue;
    @Column(name = "max_value", precision = 7, scale = 2)
    private BigDecimal maxValue;

    public Long getId() { return id; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public ReportType getReportType() { return reportType; }
    public void setReportType(ReportType reportType) { this.reportType = reportType; }
    public Long getLineId() { return lineId; }
    public void setLineId(Long lineId) { this.lineId = lineId; }
    public String getParameter() { return parameter; }
    public void setParameter(String parameter) { this.parameter = parameter; }
    public BigDecimal getMinValue() { return minValue; }
    public void setMinValue(BigDecimal minValue) { this.minValue = minValue; }
    public BigDecimal getMaxValue() { return maxValue; }
    public void setMaxValue(BigDecimal maxValue) { this.maxValue = maxValue; }
}
