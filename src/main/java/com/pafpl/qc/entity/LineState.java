package com.pafpl.qc.entity;

import com.pafpl.qc.domain.Enums.ReportStatus;
import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * The state of one line inside a report: each line is submitted (locked) and reopened on its own, and carries its own
 * version so two people working on different lines of one report never get in each other's way.
 */
@Embeddable
public class LineState {

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReportStatus status = ReportStatus.DRAFT;
    @Column(name = "submitted_by", length = 50)
    private String submittedBy;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    /** Raised by the service each time the line's contents change (not a JPA @Version). */
    @Column(name = "version", nullable = false)
    private long version;
    @Column(name = "updated_by", length = 50)
    private String updatedBy;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public boolean isSubmitted() { return status == ReportStatus.SUBMITTED; }

    /** Records a change of the line's contents. */
    public void changed(String who, LocalDateTime when) {
        version++;
        updatedBy = who;
        updatedAt = when;
    }

    public void submit(String who, LocalDateTime when) {
        status = ReportStatus.SUBMITTED;
        submittedBy = who;
        submittedAt = when;
    }

    public void reopen() {
        status = ReportStatus.DRAFT;
        submittedBy = null;
        submittedAt = null;
    }

    public ReportStatus getStatus() { return status; }
    public void setStatus(ReportStatus status) { this.status = status; }
    public String getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(String submittedBy) { this.submittedBy = submittedBy; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
