package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.ReportStatus;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.domain.LimitBook;
import com.pafpl.qc.entity.ProcessLine;
import com.pafpl.qc.entity.Unit;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.ProcessLineRepository;
import com.pafpl.qc.repository.QualityLimitRepository;
import com.pafpl.qc.repository.UnitRepository;
import com.pafpl.qc.security.OrgContext;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Look-ups and rules shared by the rice and the dryer report services. */
@Component
public class ReportSupport {

    private static final BigDecimal MAX_VALUE = new BigDecimal("999.99");

    private final UnitRepository units;
    private final ProcessLineRepository lines;
    private final QualityLimitRepository limits;
    private final OrgContext org;

    public ReportSupport(UnitRepository units, ProcessLineRepository lines, QualityLimitRepository limits, OrgContext org) {
        this.units = units;
        this.lines = lines;
        this.limits = limits;
        this.org = org;
    }

    /** The organization of the current request (see {@link OrgContext}). */
    public Long orgId() {
        return org.orgId();
    }

    /** The unit and lines the current user may see (everything for admins and platform staff). */
    public com.pafpl.qc.security.AccessScope scope() {
        return org.scope();
    }

    /** A unit of the current organization that the user may see; any other id is reported as not found. */
    public Unit unit(Long id) {
        Long orgId = orgId();
        com.pafpl.qc.security.AccessScope scope = scope();
        return units.findById(id).filter(u -> u.getOrgId().equals(orgId) && scope.unit(u.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Unit not found: " + id));
    }

    /** Whether the user may see (and, with a recording role, change) this line of the organization. */
    public boolean canSee(Long lineId, Map<Long, ProcessLine> all) {
        ProcessLine l = all.get(lineId);
        return l != null && scope().line(l);
    }

    /** Fails as "not found" when the unit is not in the current organization (so other organizations' reports stay hidden). */
    public void requireOwnUnit(Long unitId, String what) {
        if (!unitIds().contains(unitId)) throw new ResourceNotFoundException(what + " not found");
    }

    /** The units of the current organization the user may see. */
    public Set<Long> unitIds() {
        com.pafpl.qc.security.AccessScope scope = scope();
        return unitIds(orgId()).stream().filter(scope::unit).collect(Collectors.toSet());
    }

    public Set<Long> unitIds(Long orgId) {
        return units.findByOrgIdOrderByNameAsc(orgId).stream().map(Unit::getId).collect(Collectors.toSet());
    }

    /** Names of the units the user may see. */
    public Map<Long, String> unitNames() {
        com.pafpl.qc.security.AccessScope scope = scope();
        return units.findByOrgIdOrderByNameAsc(orgId()).stream().filter(u -> scope.unit(u.getId())).collect(Collectors.toMap(Unit::getId, Unit::getName));
    }

    /** Every line of the current organization by id, in sheet order (rice lines first, then by sort order). */
    public Map<Long, ProcessLine> linesById() {
        Set<Long> own = unitIds();
        Map<Long, ProcessLine> map = new LinkedHashMap<>();
        lines.findAllByOrderByLineTypeAscSortOrderAscCodeAsc().stream().filter(l -> own.contains(l.getUnitId())).forEach(l -> map.put(l.getId(), l));
        return map;
    }

    /** The line, which must belong to this unit, be of this kind and be one the user may see. */
    public ProcessLine line(Map<Long, ProcessLine> all, Long lineId, Long unitId, ReportType type) {
        ProcessLine line = all.get(lineId);
        if (line == null || !line.getUnitId().equals(unitId) || line.getLineType() != type || !scope().line(line)) {
            throw new ResourceNotFoundException("Line not found: " + lineId);
        }
        return line;
    }

    public LimitBook limits(ReportType type) {
        return limits(orgId(), type);
    }

    public LimitBook limits(Long orgId, ReportType type) {
        return new LimitBook(limits.findByOrgIdAndReportType(orgId, type));
    }

    /** A reading must be between 0 and 999.99 with at most 2 decimals. */
    public static BigDecimal checkedValue(String label, BigDecimal value) {
        if (value == null) return null;
        if (value.signum() < 0 || value.compareTo(MAX_VALUE) > 0) {
            throw new IllegalArgumentException(label + " must be between 0 and 999.99");
        }
        if (value.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(label + " can have at most 2 decimal places");
        }
        return value.setScale(2);
    }

    public static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim().replaceAll("\\s+", " ");
    }

    /** Submitted reports are locked for everyone until an admin reopens them. */
    public static void requireDraft(ReportStatus status) {
        if (status == ReportStatus.SUBMITTED) {
            throw new ConflictException("This report has been submitted and is locked. Ask an admin to reopen it.");
        }
    }

    /**
     * The screen must have the report as it is now: {@code sent} is the version it loaded (null: it saw no report yet).
     * Otherwise someone else saved in between and this save would overwrite their work, so it is refused.
     */
    public static void requireVersion(Long id, long current, Long sent, String updatedBy, java.time.LocalDateTime updatedAt) {
        if (id == null) {
            if (sent != null) throw new ConflictException("This report has been deleted by someone else. Reload the page.");
            return;
        }
        if (sent == null || sent != current) {
            String when = updatedAt == null ? "" : " at " + com.pafpl.qc.config.AppTime.time12(updatedAt.toLocalTime());
            String who = updatedBy == null ? "someone else" : updatedBy;
            throw new ConflictException("This report was changed by " + who + when + " while you were working on it. "
                    + "Reload to see the latest version, then enter your change again.");
        }
    }

    /** Reopening only makes sense for a submitted report. */
    public static void requireSubmitted(ReportStatus status) {
        if (status != ReportStatus.SUBMITTED) throw new ConflictException("This report is not submitted, so there is nothing to reopen.");
    }

    public static void requireAdmin(UserPrincipal who, String action) {
        if (who.getRole() != Role.ADMIN && who.getRole() != Role.DEV_ADMIN && who.getRole() != Role.SUPPORT) throw new AccessDeniedException("Only an admin can " + action);
    }
}
