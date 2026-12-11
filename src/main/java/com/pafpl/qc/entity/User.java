package com.pafpl.qc.entity;

import com.pafpl.qc.domain.Enums.*;
import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A person who signs in. Passwords are stored BCrypt-hashed. */
@Entity
@Table(name = "users")
public class User {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 50)
    private String username;
    @Column(nullable = false, length = 100)
    private String password;
    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;
    /** Null only for a dev admin. */
    @Column(name = "org_id")
    private Long orgId;
    @Column(nullable = false)
    private boolean active = true;
    // Remembered look and language, so every device opens the way the user left it.
    @Column(length = 20)
    private String theme;
    @Column(length = 5)
    private String language;
    @Column(name = "password_changed_at")
    private LocalDateTime passwordChangedAt;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    /** Set for a generated or default password: the user must choose their own before doing anything else. */
    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword;

    /** The one unit this account works in; null: the whole organization (admins, and accounts not assigned yet). */
    @Column(name = "unit_id")
    private Long unitId;
    /** In that unit: every line (also ones added later), or only {@link #lineIds}. */
    @Column(name = "all_lines", nullable = false)
    private boolean allLines = true;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_lines", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "line_id")
    private java.util.Set<Long> lineIds = new java.util.HashSet<>();

    public Long getUnitId() { return unitId; }
    public void setUnitId(Long unitId) { this.unitId = unitId; }
    public boolean isAllLines() { return allLines; }
    public void setAllLines(boolean allLines) { this.allLines = allLines; }
    public java.util.Set<Long> getLineIds() { return lineIds; }

    public boolean isMustChangePassword() { return mustChangePassword; }
    public void setMustChangePassword(boolean mustChangePassword) { this.mustChangePassword = mustChangePassword; }

    public Long getId() { return id; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public String getTheme() { return theme; }
    public void setTheme(String theme) { this.theme = theme; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public LocalDateTime getPasswordChangedAt() { return passwordChangedAt; }
    public void setPasswordChangedAt(LocalDateTime passwordChangedAt) { this.passwordChangedAt = passwordChangedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
