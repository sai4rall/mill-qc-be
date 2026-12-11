package com.pafpl.qc.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** Readings of one rice-mill line at one time of the shift. Every value is optional (a blank cell on the sheet). */
@Entity
@Table(name = "rice_readings")
public class RiceReading {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "report_line_id")
    private RiceReportLine reportLine;
    @Column(name = "reading_time", nullable = false, length = 5)
    private String readingTime;
    @Column(name = "brown_rice_broken", precision = 6, scale = 2)
    private BigDecimal brownRiceBroken;
    @Column(name = "vta1_broken", precision = 6, scale = 2)
    private BigDecimal vta1Broken;
    @Column(name = "vta2_broken", precision = 6, scale = 2)
    private BigDecimal vta2Broken;
    @Column(name = "vta3_broken", precision = 6, scale = 2)
    private BigDecimal vta3Broken;
    @Column(name = "silky1_broken", precision = 6, scale = 2)
    private BigDecimal silky1Broken;
    @Column(name = "silky1_dd", precision = 6, scale = 2)
    private BigDecimal silky1Dd;
    @Column(name = "silky2_broken", precision = 6, scale = 2)
    private BigDecimal silky2Broken;
    @Column(name = "silky2_dd", precision = 6, scale = 2)
    private BigDecimal silky2Dd;
    @Column(name = "final_broken", precision = 6, scale = 2)
    private BigDecimal finalBroken;
    @Column(name = "final_dd", precision = 6, scale = 2)
    private BigDecimal finalDd;
    @Column(name = "rejection_white", precision = 6, scale = 2)
    private BigDecimal rejectionWhite;
    @Column(name = "rejection_paddy", precision = 6, scale = 2)
    private BigDecimal rejectionPaddy;
    @Column(precision = 6, scale = 2)
    private BigDecimal mc;
    @Column(precision = 6, scale = 2)
    private BigDecimal kett;
    /** JSON {parameterKey: [source names]} for readings whose sample was not mixed; null when all were mixed. */
    @Column(columnDefinition = "TEXT")
    private String sources;

    public Long getId() { return id; }
    public RiceReportLine getReportLine() { return reportLine; }
    public void setReportLine(RiceReportLine reportLine) { this.reportLine = reportLine; }
    public String getReadingTime() { return readingTime; }
    public void setReadingTime(String readingTime) { this.readingTime = readingTime; }
    public BigDecimal getBrownRiceBroken() { return brownRiceBroken; }
    public void setBrownRiceBroken(BigDecimal brownRiceBroken) { this.brownRiceBroken = brownRiceBroken; }
    public BigDecimal getVta1Broken() { return vta1Broken; }
    public void setVta1Broken(BigDecimal vta1Broken) { this.vta1Broken = vta1Broken; }
    public BigDecimal getVta2Broken() { return vta2Broken; }
    public void setVta2Broken(BigDecimal vta2Broken) { this.vta2Broken = vta2Broken; }
    public BigDecimal getVta3Broken() { return vta3Broken; }
    public void setVta3Broken(BigDecimal vta3Broken) { this.vta3Broken = vta3Broken; }
    public BigDecimal getSilky1Broken() { return silky1Broken; }
    public void setSilky1Broken(BigDecimal silky1Broken) { this.silky1Broken = silky1Broken; }
    public BigDecimal getSilky1Dd() { return silky1Dd; }
    public void setSilky1Dd(BigDecimal silky1Dd) { this.silky1Dd = silky1Dd; }
    public BigDecimal getSilky2Broken() { return silky2Broken; }
    public void setSilky2Broken(BigDecimal silky2Broken) { this.silky2Broken = silky2Broken; }
    public BigDecimal getSilky2Dd() { return silky2Dd; }
    public void setSilky2Dd(BigDecimal silky2Dd) { this.silky2Dd = silky2Dd; }
    public BigDecimal getFinalBroken() { return finalBroken; }
    public void setFinalBroken(BigDecimal finalBroken) { this.finalBroken = finalBroken; }
    public BigDecimal getFinalDd() { return finalDd; }
    public void setFinalDd(BigDecimal finalDd) { this.finalDd = finalDd; }
    public BigDecimal getRejectionWhite() { return rejectionWhite; }
    public void setRejectionWhite(BigDecimal rejectionWhite) { this.rejectionWhite = rejectionWhite; }
    public BigDecimal getRejectionPaddy() { return rejectionPaddy; }
    public void setRejectionPaddy(BigDecimal rejectionPaddy) { this.rejectionPaddy = rejectionPaddy; }
    public BigDecimal getMc() { return mc; }
    public void setMc(BigDecimal mc) { this.mc = mc; }
    public BigDecimal getKett() { return kett; }
    public void setKett(BigDecimal kett) { this.kett = kett; }
    public String getSources() { return sources; }
    public void setSources(String sources) { this.sources = sources; }
}
