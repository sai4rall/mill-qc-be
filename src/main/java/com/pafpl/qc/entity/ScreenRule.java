package com.pafpl.qc.entity;

import com.pafpl.qc.domain.Screen;
import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A screen switched on or off for a role ("ROLE:VIEWER") or one user ("USER:42"). */
@Entity
@Table(name = "screen_rules")
public class ScreenRule {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 40)
    private String subject;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Screen screen;
    @Column(nullable = false)
    private boolean enabled;
    @Column(name = "updated_by", length = 50)
    private String updatedBy;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public Screen getScreen() { return screen; }
    public void setScreen(Screen screen) { this.screen = screen; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
