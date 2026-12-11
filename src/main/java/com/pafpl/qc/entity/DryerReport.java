package com.pafpl.qc.entity;

import com.pafpl.qc.domain.Enums.*;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Paddy dryer (paraboil) analysis report: one per unit and date, covering day and night. */
@Entity
@Table(name = "dryer_reports")
public class DryerReport {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Raised on every change; a save made from an out-of-date screen is refused (see ReportSupport.requireVersion). */
    @Version
    @Column(nullable = false)
    private long version;

    public long getVersion() { return version; }
    @Column(name = "unit_id", nullable = false)
    private Long unitId;
    @Column(name = "report_date", nullable = false)
    private LocalDate reportDate;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private ReportStatus status = ReportStatus.DRAFT;
    @Column(name = "out_of_limit_count", nullable = false)
    private int outOfLimitCount;
    @Column(name = "created_by", length = 50)
    private String createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_by", length = 50)
    private String updatedBy;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
    @Column(name = "submitted_by", length = 50)
    private String submittedBy;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @OneToMany(mappedBy = "report", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineId ASC, serialNo ASC")
    private List<DryerReading> readings = new ArrayList<>();
    /** The state of each dryer line that has rows (submitted on its own). */
    @OneToMany(mappedBy = "report", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<DryerReportLine> lines = new ArrayList<>();

    public List<DryerReportLine> getLines() { return lines; }

    public Long getId() { return id; }
    public Long getUnitId() { return unitId; }
    public void setUnitId(Long unitId) { this.unitId = unitId; }
    public LocalDate getReportDate() { return reportDate; }
    public void setReportDate(LocalDate reportDate) { this.reportDate = reportDate; }
    public ReportStatus getStatus() { return status; }
    public void setStatus(ReportStatus status) { this.status = status; }
    public int getOutOfLimitCount() { return outOfLimitCount; }
    public void setOutOfLimitCount(int outOfLimitCount) { this.outOfLimitCount = outOfLimitCount; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(String submittedBy) { this.submittedBy = submittedBy; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public List<DryerReading> getReadings() { return readings; }
    public void setReadings(List<DryerReading> readings) { this.readings = readings; }
}
