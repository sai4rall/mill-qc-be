package com.pafpl.qc.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** One rice-mill line inside a rice report: its readings through the shift and its yield for the day. */
@Entity
@Table(name = "rice_report_lines")
public class RiceReportLine {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id")
    private RiceReport report;
    @Column(name = "line_id", nullable = false)
    private Long lineId;
    @Column(name = "variety_label", length = 30)
    private String varietyLabel;
    @Column(precision = 6, scale = 2)
    private BigDecimal yielding;
    @OneToMany(mappedBy = "reportLine", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("readingTime ASC")
    private List<RiceReading> readings = new ArrayList<>();
    @Embedded
    private LineState state = new LineState();

    public LineState getState() { return state; }

    public Long getId() { return id; }
    public RiceReport getReport() { return report; }
    public void setReport(RiceReport report) { this.report = report; }
    public Long getLineId() { return lineId; }
    public void setLineId(Long lineId) { this.lineId = lineId; }
    public String getVarietyLabel() { return varietyLabel; }
    public void setVarietyLabel(String varietyLabel) { this.varietyLabel = varietyLabel; }
    public BigDecimal getYielding() { return yielding; }
    public void setYielding(BigDecimal yielding) { this.yielding = yielding; }
    public List<RiceReading> getReadings() { return readings; }
    public void setReadings(List<RiceReading> readings) { this.readings = readings; }
}
