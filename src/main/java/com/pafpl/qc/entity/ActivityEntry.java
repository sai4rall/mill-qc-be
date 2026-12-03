package com.pafpl.qc.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** One line of the activity log: who did what to which record, with the record before and after (JSON). */
@Entity
@Table(name = "activity_log")
public class ActivityEntry {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private LocalDateTime at;
    @Column(name = "actor_id")
    private Long actorId;
    @Column(name = "actor_username", nullable = false, length = 50)
    private String actorUsername;
    @Column(name = "actor_role", nullable = false, length = 20)
    private String actorRole;
    @Column(name = "org_id")
    private Long orgId;
    @Column(nullable = false, length = 30)
    private String action;
    @Column(name = "target_type", nullable = false, length = 20)
    private String targetType;
    @Column(name = "target_id")
    private Long targetId;
    @Column(nullable = false, length = 300)
    private String summary;
    @Column(name = "before_json", columnDefinition = "TEXT")
    private String beforeJson;
    @Column(name = "after_json", columnDefinition = "TEXT")
    private String afterJson;
    @Column(length = 45)
    private String ip;
    @Column(name = "rolled_back_at")
    private LocalDateTime rolledBackAt;
    @Column(name = "rolled_back_by", length = 50)
    private String rolledBackBy;
    @Column(name = "rollback_of")
    private Long rollbackOf;

    public Long getId() { return id; }
    public LocalDateTime getAt() { return at; }
    public void setAt(LocalDateTime at) { this.at = at; }
    public Long getActorId() { return actorId; }
    public void setActorId(Long actorId) { this.actorId = actorId; }
    public String getActorUsername() { return actorUsername; }
    public void setActorUsername(String actorUsername) { this.actorUsername = actorUsername; }
    public String getActorRole() { return actorRole; }
    public void setActorRole(String actorRole) { this.actorRole = actorRole; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) { this.targetType = targetType; }
    public Long getTargetId() { return targetId; }
    public void setTargetId(Long targetId) { this.targetId = targetId; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary.length() > 300 ? summary.substring(0, 297) + "…" : summary; }
    public String getBeforeJson() { return beforeJson; }
    public void setBeforeJson(String beforeJson) { this.beforeJson = beforeJson; }
    public String getAfterJson() { return afterJson; }
    public void setAfterJson(String afterJson) { this.afterJson = afterJson; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public LocalDateTime getRolledBackAt() { return rolledBackAt; }
    public void setRolledBackAt(LocalDateTime rolledBackAt) { this.rolledBackAt = rolledBackAt; }
    public String getRolledBackBy() { return rolledBackBy; }
    public void setRolledBackBy(String rolledBackBy) { this.rolledBackBy = rolledBackBy; }
    public Long getRollbackOf() { return rollbackOf; }
    public void setRollbackOf(Long rollbackOf) { this.rollbackOf = rollbackOf; }
}
