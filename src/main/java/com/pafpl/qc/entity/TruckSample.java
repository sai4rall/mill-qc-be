package com.pafpl.qc.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One sample taken from a truck, and when it was handed in at the lab. */
@Entity
@Table(name = "truck_samples")
public class TruckSample {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    @Column(nullable = false)
    private long version;
    @Column(name = "org_id", nullable = false)
    private Long orgId;
    @Column(name = "unit_id", nullable = false)
    private Long unitId;
    @Column(name = "sample_date", nullable = false)
    private LocalDate sampleDate;
    @Column(name = "truck_number", nullable = false, length = 20)
    private String truckNumber;
    @Column(name = "truck_key", nullable = false, length = 20)
    private String truckKey;
    @Column(name = "repeat_no", nullable = false)
    private int repeatNo = 1;
    @Column(name = "collected_by", nullable = false, length = 50)
    private String collectedBy;
    @Column(name = "collected_by_name", nullable = false, length = 100)
    private String collectedByName;
    @Column(name = "collected_at", nullable = false)
    private LocalDateTime collectedAt;
    @Column(name = "lab_submitted_by", length = 50)
    private String labSubmittedBy;
    @Column(name = "lab_submitted_by_name", length = 100)
    private String labSubmittedByName;
    @Column(name = "lab_submitted_at")
    private LocalDateTime labSubmittedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public long getVersion() { return version; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public Long getUnitId() { return unitId; }
    public void setUnitId(Long unitId) { this.unitId = unitId; }
    public LocalDate getSampleDate() { return sampleDate; }
    public void setSampleDate(LocalDate sampleDate) { this.sampleDate = sampleDate; }
    public String getTruckNumber() { return truckNumber; }
    public void setTruckNumber(String truckNumber) { this.truckNumber = truckNumber; }
    public String getTruckKey() { return truckKey; }
    public void setTruckKey(String truckKey) { this.truckKey = truckKey; }
    public int getRepeatNo() { return repeatNo; }
    public void setRepeatNo(int repeatNo) { this.repeatNo = repeatNo; }
    public String getCollectedBy() { return collectedBy; }
    public void setCollectedBy(String collectedBy) { this.collectedBy = collectedBy; }
    public String getCollectedByName() { return collectedByName; }
    public void setCollectedByName(String collectedByName) { this.collectedByName = collectedByName; }
    public LocalDateTime getCollectedAt() { return collectedAt; }
    public void setCollectedAt(LocalDateTime collectedAt) { this.collectedAt = collectedAt; }
    public String getLabSubmittedBy() { return labSubmittedBy; }
    public void setLabSubmittedBy(String labSubmittedBy) { this.labSubmittedBy = labSubmittedBy; }
    public String getLabSubmittedByName() { return labSubmittedByName; }
    public void setLabSubmittedByName(String labSubmittedByName) { this.labSubmittedByName = labSubmittedByName; }
    public LocalDateTime getLabSubmittedAt() { return labSubmittedAt; }
    public void setLabSubmittedAt(LocalDateTime labSubmittedAt) { this.labSubmittedAt = labSubmittedAt; }
}
