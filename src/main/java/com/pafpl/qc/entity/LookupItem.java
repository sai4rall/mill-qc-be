package com.pafpl.qc.entity;

import com.pafpl.qc.domain.Enums.*;
import jakarta.persistence.*;

/** An entry of a pick-list on the entry screens (variety, operator, QC supervisor). */
@Entity
@Table(name = "lookup_items")
public class LookupItem {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "org_id", nullable = false)
    private Long orgId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LookupKind kind;
    @Column(nullable = false, length = 100)
    private String name;
    @Column(nullable = false)
    private boolean active = true;

    public Long getId() { return id; }
    public Long getOrgId() { return orgId; }
    public void setOrgId(Long orgId) { this.orgId = orgId; }
    public LookupKind getKind() { return kind; }
    public void setKind(LookupKind kind) { this.kind = kind; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
