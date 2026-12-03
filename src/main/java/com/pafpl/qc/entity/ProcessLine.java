package com.pafpl.qc.entity;

import com.pafpl.qc.domain.Enums.*;
import jakarta.persistence.*;

/** A rice-mill line (RM-1 ...) or a paddy-dryer line (PB-1, IP-4 ...) of a unit. */
@Entity
@Table(name = "process_lines")
public class ProcessLine {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "unit_id", nullable = false)
    private Long unitId;
    @Column(nullable = false, length = 20)
    private String code;
    @Enumerated(EnumType.STRING)
    @Column(name = "line_type", nullable = false, length = 10)
    private ReportType lineType;
    @Column(name = "process_label", length = 50)
    private String processLabel;
    @Column(name = "default_variety", length = 30)
    private String defaultVariety;
    // Dryer lines only: what the third defect column is called on the sheet (Cracks or Chakey).
    @Column(name = "defect_label", length = 20)
    private String defectLabel;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(nullable = false)
    private boolean active = true;

    public Long getId() { return id; }
    public Long getUnitId() { return unitId; }
    public void setUnitId(Long unitId) { this.unitId = unitId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public ReportType getLineType() { return lineType; }
    public void setLineType(ReportType lineType) { this.lineType = lineType; }
    public String getProcessLabel() { return processLabel; }
    public void setProcessLabel(String processLabel) { this.processLabel = processLabel; }
    public String getDefaultVariety() { return defaultVariety; }
    public void setDefaultVariety(String defaultVariety) { this.defaultVariety = defaultVariety; }
    public String getDefectLabel() { return defectLabel; }
    public void setDefectLabel(String defectLabel) { this.defectLabel = defectLabel; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
