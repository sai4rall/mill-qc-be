package com.pafpl.qc.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** One batch row of a dryer line. Numbers are optional (a blank or "-" cell on the sheet). */
@Entity
@Table(name = "dryer_readings")
public class DryerReading {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_id")
    private DryerReport report;
    @Column(name = "line_id", nullable = false)
    private Long lineId;
    @Column(name = "s_no", nullable = false)
    private int serialNo;
    @Column(name = "reading_time", length = 5)
    private String readingTime;
    @Column(length = 30)
    private String variety;
    @Column(precision = 6, scale = 2)
    private BigDecimal mc;
    @Column(name = "batch_no", length = 20)
    private String batchNo;
    @Column(name = "dryers_no", length = 20)
    private String dryersNo;
    @Column(precision = 6, scale = 2)
    private BigDecimal broken;
    @Column(precision = 6, scale = 2)
    private BigDecimal dd;
    @Column(name = "half_boiled", precision = 6, scale = 2)
    private BigDecimal halfBoiled;
    @Column(name = "over_boiled", precision = 6, scale = 2)
    private BigDecimal overBoiled;
    // Shown as "Chakey" on steam and raw lines.
    @Column(precision = 6, scale = 2)
    private BigDecimal cracks;
    @Column(name = "batch_hours", precision = 6, scale = 2)
    private BigDecimal batchHours;
    @Column(name = "silo_no", length = 20)
    private String siloNo;
    @Column(name = "operator_name", length = 100)
    private String operatorName;
    @Column(name = "qc_supervisor", length = 100)
    private String qcSupervisor;
    @Column(length = 200)
    private String remarks;
    @Column(precision = 6, scale = 2)
    private BigDecimal adm;
    @Column(precision = 6, scale = 2)
    private BigDecimal shade;

    public Long getId() { return id; }
    public DryerReport getReport() { return report; }
    public void setReport(DryerReport report) { this.report = report; }
    public Long getLineId() { return lineId; }
    public void setLineId(Long lineId) { this.lineId = lineId; }
    public int getSerialNo() { return serialNo; }
    public void setSerialNo(int serialNo) { this.serialNo = serialNo; }
    public String getReadingTime() { return readingTime; }
    public void setReadingTime(String readingTime) { this.readingTime = readingTime; }
    public String getVariety() { return variety; }
    public void setVariety(String variety) { this.variety = variety; }
    public BigDecimal getMc() { return mc; }
    public void setMc(BigDecimal mc) { this.mc = mc; }
    public String getBatchNo() { return batchNo; }
    public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
    public String getDryersNo() { return dryersNo; }
    public void setDryersNo(String dryersNo) { this.dryersNo = dryersNo; }
    public BigDecimal getBroken() { return broken; }
    public void setBroken(BigDecimal broken) { this.broken = broken; }
    public BigDecimal getDd() { return dd; }
    public void setDd(BigDecimal dd) { this.dd = dd; }
    public BigDecimal getHalfBoiled() { return halfBoiled; }
    public void setHalfBoiled(BigDecimal halfBoiled) { this.halfBoiled = halfBoiled; }
    public BigDecimal getOverBoiled() { return overBoiled; }
    public void setOverBoiled(BigDecimal overBoiled) { this.overBoiled = overBoiled; }
    public BigDecimal getCracks() { return cracks; }
    public void setCracks(BigDecimal cracks) { this.cracks = cracks; }
    public BigDecimal getBatchHours() { return batchHours; }
    public void setBatchHours(BigDecimal batchHours) { this.batchHours = batchHours; }
    public String getSiloNo() { return siloNo; }
    public void setSiloNo(String siloNo) { this.siloNo = siloNo; }
    public String getOperatorName() { return operatorName; }
    public void setOperatorName(String operatorName) { this.operatorName = operatorName; }
    public String getQcSupervisor() { return qcSupervisor; }
    public void setQcSupervisor(String qcSupervisor) { this.qcSupervisor = qcSupervisor; }
    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
    public BigDecimal getAdm() { return adm; }
    public void setAdm(BigDecimal adm) { this.adm = adm; }
    public BigDecimal getShade() { return shade; }
    public void setShade(BigDecimal shade) { this.shade = shade; }
}
