package com.pafpl.qc.dto;

import com.pafpl.qc.domain.Enums.LookupKind;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.entity.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** How a record looked at one moment, stored in the activity log so a change can be rolled back. */
public final class Snapshots {
    private Snapshots() {}

    /** Includes the password hash (needed to undo a reset); the API never shows it. */
    public record UserSnap(Long id, Long orgId, String username, String fullName, Role role, boolean active, String password,
                           LocalDateTime passwordChangedAt, LocalDateTime createdAt,
                           /** Null in snapshots written before the flag existed (read as false). */
                           Boolean mustChangePassword,
                           /** The assignment; null in snapshots written before it existed (read as the whole organization). */
                           Long unitId, Boolean allLines, java.util.List<Long> lineIds) {
        public static UserSnap of(User u) {
            return new UserSnap(u.getId(), u.getOrgId(), u.getUsername(), u.getFullName(), u.getRole(), u.isActive(), u.getPassword(),
                    u.getPasswordChangedAt(), u.getCreatedAt(), u.isMustChangePassword(),
                    u.getUnitId(), u.isAllLines(), u.getLineIds().stream().sorted().toList());
        }
    }

    public record UnitSnap(Long id, Long orgId, String name, boolean active) {
        public static UnitSnap of(Unit u) { return new UnitSnap(u.getId(), u.getOrgId(), u.getName(), u.isActive()); }
    }

    public record LineSnap(Long id, Long unitId, String code, ReportType lineType, String processLabel, String defaultVariety,
                           String defectLabel, int sortOrder, boolean active) {
        public static LineSnap of(ProcessLine l) {
            return new LineSnap(l.getId(), l.getUnitId(), l.getCode(), l.getLineType(), l.getProcessLabel(), l.getDefaultVariety(),
                    l.getDefectLabel(), l.getSortOrder(), l.isActive());
        }
    }

    public record LookupSnap(Long id, Long orgId, LookupKind kind, String name, boolean active) {
        public static LookupSnap of(LookupItem i) { return new LookupSnap(i.getId(), i.getOrgId(), i.getKind(), i.getName(), i.isActive()); }
    }

    public record SourceSnap(Long id, Long orgId, String parameter, String name, int sortOrder, boolean active) {
        public static SourceSnap of(com.pafpl.qc.entity.ParamSource s) { return new SourceSnap(s.getId(), s.getOrgId(), s.getParameter(), s.getName(), s.getSortOrder(), s.isActive()); }
    }

    /** A limit; min and max both null means "no limit set". */
    public record LimitSnap(Long orgId, ReportType reportType, Long lineId, String parameter, BigDecimal minValue, BigDecimal maxValue) {}

    public record OrgSnap(Long id, String name, boolean active) {
        public static OrgSnap of(Organization o) { return new OrgSnap(o.getId(), o.getName(), o.isActive()); }
    }
}
