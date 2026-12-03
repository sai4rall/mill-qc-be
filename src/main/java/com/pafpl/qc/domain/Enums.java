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
    public enum LookupKind { VARIETY, OPERATOR, SUPERVISOR }
}
