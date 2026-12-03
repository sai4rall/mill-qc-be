package com.pafpl.qc.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** One signed-in session (one JWT, by its id "jti"). Open while {@code endedAt} is null and it has been used recently. */
@Entity
@Table(name = "user_sessions")
public class UserSession {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "user_id", nullable = false)
    private Long userId;
    @Column(nullable = false, length = 64, unique = true)
    private String jti;
    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;
    @Column(name = "last_seen_at", nullable = false)
    private LocalDateTime lastSeenAt;
    @Column(name = "ended_at")
    private LocalDateTime endedAt;
    @Column(name = "end_reason", length = 20)
    private String endReason;
    @Column(length = 45)
    private String ip;

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getJti() { return jti; }
    public void setJti(String jti) { this.jti = jti; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public LocalDateTime getEndedAt() { return endedAt; }
    public void setEndedAt(LocalDateTime endedAt) { this.endedAt = endedAt; }
    public String getEndReason() { return endReason; }
    public void setEndReason(String endReason) { this.endReason = endReason; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
}
