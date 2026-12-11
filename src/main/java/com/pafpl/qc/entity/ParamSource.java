package com.pafpl.qc.entity;

import jakarta.persistence.*;

/** A place a rice sample can be collected from, for one parameter of one organization (e.g. VTA 1st pass: Machine A). */
@Entity
@Table(name = "param_sources")
public class ParamSource {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "org_id", nullable = false)
    private Long orgId;
    @Column(nullable = false, length = 30)
    private String parameter;
    @Column(nullable = false, length = 50)
    private String name;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;
    @Column(nullable = false)
    private boolean active = true;

    public Long getId() { return id; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public String getParameter() { return parameter; }
    public void setParameter(String parameter) { this.parameter = parameter; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
