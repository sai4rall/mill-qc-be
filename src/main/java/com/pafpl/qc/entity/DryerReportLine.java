package com.pafpl.qc.entity;

import jakarta.persistence.*;

/** The state of one dryer line inside a paraboil report (its rows stay in dryer_readings). */
@Entity
@Table(name = "dryer_report_lines")
public class DryerReportLine {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id")
    private DryerReport report;
    @Column(name = "line_id", nullable = false)
    private Long lineId;
    @Embedded
    private LineState state = new LineState();

    public Long getId() { return id; }
    public DryerReport getReport() { return report; }
    public void setReport(DryerReport report) { this.report = report; }
    public Long getLineId() { return lineId; }
    public void setLineId(Long lineId) { this.lineId = lineId; }
    public LineState getState() { return state; }
}
