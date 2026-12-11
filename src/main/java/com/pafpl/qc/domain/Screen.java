package com.pafpl.qc.domain;

import com.pafpl.qc.domain.Enums.Role;

import java.util.EnumSet;
import java.util.Set;

/**
 * The screens a dev admin can switch on or off per role or per user. A switch only takes a screen away: what a role
 * may do on a screen (e.g. a viewer cannot edit) is still decided by the role.
 */
public enum Screen {
    DASHBOARD("Dashboard", EnumSet.of(Role.SUPPORT, Role.ADMIN, Role.QC_SUPERVISOR, Role.VIEWER)),
    RICE_ENTRY("Rice — enter readings", EnumSet.of(Role.SUPPORT, Role.ADMIN, Role.QC_SUPERVISOR, Role.VIEWER)),
    RICE_REPORTS("Rice reports", EnumSet.of(Role.SUPPORT, Role.ADMIN, Role.QC_SUPERVISOR, Role.VIEWER)),
    PARABOIL_ENTRY("Paraboil — add batches", EnumSet.of(Role.SUPPORT, Role.ADMIN, Role.QC_SUPERVISOR, Role.VIEWER)),
    PARABOIL_REPORTS("Paraboil reports", EnumSet.of(Role.SUPPORT, Role.ADMIN, Role.QC_SUPERVISOR, Role.VIEWER)),
    SETTINGS("Settings (limits, lines, lists, units)", EnumSet.of(Role.ADMIN)),
    USERS("Users (add, reset password, delete)", EnumSet.of(Role.SUPPORT, Role.ADMIN)),
    // New screens go at the end: switches are stored by position (ScreenAccessService.ruleKey).
    SAMPLE_COLLECTION("Sample collection (record a truck)", EnumSet.of(Role.SUPPORT, Role.ADMIN, Role.QC_SUPERVISOR, Role.SAMPLE_COLLECTOR)),
    SAMPLES("Samples (collected list, submitted at lab)", EnumSet.of(Role.SUPPORT, Role.ADMIN, Role.QC_SUPERVISOR, Role.VIEWER, Role.SAMPLE_COLLECTOR)),
    SAMPLE_REPORT("Sample turnaround report (collection to lab)", EnumSet.of(Role.SUPPORT, Role.ADMIN)),
    CATALOG("Varieties and sample sources (per organization)", EnumSet.of(Role.SUPPORT));

    private final String label;
    private final Set<Role> roles;

    Screen(String label, Set<Role> roles) {
        this.label = label;
        this.roles = roles;
    }

    public String label() { return label; }

    /** Roles that can use this screen at all (the others never see it, whatever the switches say). */
    public Set<Role> roles() { return roles; }
}
