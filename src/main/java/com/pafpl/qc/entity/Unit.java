package com.pafpl.qc.entity;

import jakarta.persistence.*;

/** A production unit of the plant (Unit 1, Unit 2 ...). */
@Entity
@Table(name = "units")
public class Unit {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 50)
    private String name;
    @Column(name = "org_id", nullable = false)
    private Long orgId;

    @Column(nullable = false)
    private boolean active = true;

    public Long getId() { return id; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
