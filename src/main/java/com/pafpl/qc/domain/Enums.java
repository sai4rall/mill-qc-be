package com.pafpl.qc.domain;

/** Small shared enumerations. Stored as their names (VARCHAR), so new values need no schema change. */
public final class Enums {
    private Enums() {}

    /** New roles go at the end: screen switches store a role by its position (ScreenAccessService.ruleKey). */
    public enum Role { DEV_ADMIN, SUPPORT, ADMIN, QC_SUPERVISOR, VIEWER, SAMPLE_COLLECTOR }
    /** Kind of line and of report: rice analysis or paddy dryer (paraboil) analysis. */
    public enum ReportType { RICE, DRYER }
    public enum ReportStatus { DRAFT, SUBMITTED }
    public enum Shift { DAY, NIGHT }
    /** RICE_PROCESS / DRYER_PROCESS: the processes a line can be set to (support / dev admin; since 25 Dec 2026). New kinds go at the end. */
    public enum LookupKind { VARIETY, OPERATOR, SUPERVISOR, RICE_PROCESS, DRYER_PROCESS }
}
