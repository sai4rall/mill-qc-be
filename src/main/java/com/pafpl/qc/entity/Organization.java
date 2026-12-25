package com.pafpl.qc.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/** A company using the system. Its units, lines, pick-lists, limits, reports and users are its own. */
@Entity
@Table(name = "organizations")
public class Organization {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 100)
    private String name;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    /** Standard rice reading times, "09:00,12:00,…" (null: the built-in ones). See {@code RiceTimes}. */
    @Column(name = "rice_day_times", length = 120)
    private String riceDayTimes;
    @Column(name = "rice_night_times", length = 120)
    private String riceNightTimes;

    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getRiceDayTimes() { return riceDayTimes; }
    public void setRiceDayTimes(String riceDayTimes) { this.riceDayTimes = riceDayTimes; }
    public String getRiceNightTimes() { return riceNightTimes; }
    public void setRiceNightTimes(String riceNightTimes) { this.riceNightTimes = riceNightTimes; }
}
