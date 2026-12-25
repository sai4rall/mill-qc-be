package com.pafpl.qc.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.pafpl.qc.dto.ActivityDtos.*;
import com.pafpl.qc.dto.MasterDtos.LimitRequest;
import com.pafpl.qc.dto.ReportDtos.DryerReportDto;
import com.pafpl.qc.dto.ReportDtos.RiceReportDto;
import com.pafpl.qc.dto.Snapshots.*;
import com.pafpl.qc.entity.*;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.*;
import com.pafpl.qc.security.OrgContext;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The activity log for dev admins: search it, look at a change, and roll a change back. A change can be rolled back
 * while it is still the newest change in effect on its record — newer changes must be rolled back first, so nobody's
 * later work is silently overwritten. A rollback is itself logged.
 */
@Service
public class RollbackService {

    private static final Set<String> NOT_REVERSIBLE = Set.of("LOGIN", "LOGOUT", "AUTO_LOGOUT", "SESSION_END", "LOGIN_BLOCKED", "ROLLBACK");

    private final ActivityRepository log;
    private final ActivityLog activity;
    private final OrganizationRepository orgs;
    private final UserRepository users;
    private final UnitRepository units;
    private final ProcessLineRepository lines;
    private final LookupItemRepository lookups;
    private final com.pafpl.qc.repository.ParamSourceRepository sources;
    private final RiceReportService rice;
    private final DryerReportService dryer;
    private final MasterService masters;
    private final ObjectMapper json;
    private final ScreenAccessService screens;
    private final SampleService samples;

    public RollbackService(SampleService samples, ScreenAccessService screens, ActivityRepository log, ActivityLog activity, OrganizationRepository orgs, UserRepository users, UnitRepository units,
                           ProcessLineRepository lines, LookupItemRepository lookups, RiceReportService rice, DryerReportService dryer,
                           MasterService masters, ObjectMapper json, com.pafpl.qc.repository.ParamSourceRepository sources) {
        this.sources = sources;
        this.log = log;
        this.activity = activity;
        this.orgs = orgs;
        this.users = users;
        this.units = units;
        this.lines = lines;
        this.lookups = lookups;
        this.rice = rice;
        this.dryer = dryer;
        this.masters = masters;
        this.json = json;
        this.screens = screens;
        this.samples = samples;
    }

    @Transactional(readOnly = true)
    public List<ActivityDto> search(Long orgId, String actor, String role, String targetType, String action, LocalDate from, LocalDate to, Integer limit) {
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.minusDays(6);
        Map<Long, String> names = orgNames();
        return log.search(orgId, blank(actor), blank(role), blank(targetType), blank(action), start.atStartOfDay(), end.plusDays(1).atStartOfDay(),
                        PageRequest.of(0, limit == null ? 300 : Math.min(limit, 1000)))
                .stream().map(e -> dto(e, names)).toList();
    }

    @Transactional(readOnly = true)
    public ActivityDetail detail(Long id) {
        ActivityEntry e = find(id);
        JsonNode before = redact(e.getBeforeJson(), "(old password)"), after = redact(e.getAfterJson(), "(new password)");
        // Hashes are never shown; say only whether the password changed.
        if (before != null && after != null && before.path("password").equals(after.path("password"))) {
            ((ObjectNode) after).put("password", "(old password)");
        } else if (before != null && after != null) {
            JsonNode raw = redact(e.getBeforeJson(), null), rawAfter = redact(e.getAfterJson(), null);
            if (raw.path("password").equals(rawAfter.path("password"))) ((ObjectNode) after).put("password", "(old password)");
        }
        return new ActivityDetail(dto(e, orgNames()), before, after);
    }

    @Transactional
    public ActivityDto rollBack(Long id, UserPrincipal who) {
        ActivityEntry e = find(id);
        String why = whyNot(e);
        if (why != null) throw new ConflictException(why);
        Function<Void, Object[]> work = ignored -> switch (e.getTargetType()) {
            case "RICE_REPORT" -> {
                RiceReportDto before = activity.read(e.getBeforeJson(), RiceReportDto.class);
                RiceReportDto after = activity.read(e.getAfterJson(), RiceReportDto.class);
                RiceReportDto restored = rice.restore(after == null ? null : after.id(), before, who.getUsername());
                yield new Object[]{restored, after, restored == null ? "Removed the rice report again" : "Put the rice report of " + restored.reportDate() + " back as it was"};
            }
            case "DRYER_REPORT" -> {
                DryerReportDto before = activity.read(e.getBeforeJson(), DryerReportDto.class);
                DryerReportDto after = activity.read(e.getAfterJson(), DryerReportDto.class);
                DryerReportDto restored = dryer.restore(after == null ? null : after.id(), before, who.getUsername());
                yield new Object[]{restored, after, restored == null ? "Removed the paraboil report again" : "Put the paraboil report of " + restored.reportDate() + " back as it was"};
            }
            case "SAMPLE" -> {
                com.pafpl.qc.dto.SampleDtos.SampleDto before = activity.read(e.getBeforeJson(), com.pafpl.qc.dto.SampleDtos.SampleDto.class);
                com.pafpl.qc.dto.SampleDtos.SampleDto after = activity.read(e.getAfterJson(), com.pafpl.qc.dto.SampleDtos.SampleDto.class);
                com.pafpl.qc.dto.SampleDtos.SampleDto restored = samples.restore(after == null ? null : after.id(), before);
                String truck = before != null ? before.truckNumber() : after.truckNumber();
                yield new Object[]{restored, after, restored == null ? "Removed the sample of truck " + truck + " again" : "Put the sample of truck " + truck + " back as it was"};
            }
            case "USER" -> restoreUser(e);
            case "UNIT" -> restoreUnit(e);
            case "LINE" -> restoreLine(e);
            case "LOOKUP" -> restoreLookup(e);
            case "SOURCE" -> restoreSource(e);
            case "LIMIT" -> restoreLimit(e);
            case "RICE_TIMES" -> {
                com.pafpl.qc.dto.MasterDtos.RiceTimesRequest before = activity.read(e.getBeforeJson(), com.pafpl.qc.dto.MasterDtos.RiceTimesRequest.class);
                com.pafpl.qc.dto.MasterDtos.RiceTimesRequest after = activity.read(e.getAfterJson(), com.pafpl.qc.dto.MasterDtos.RiceTimesRequest.class);
                masters.saveRiceTimes(before);
                yield new Object[]{before, after, "Put the rice reading times back as they were"};
            }
            case "ORG" -> restoreOrg(e);
            case "SCREEN_RULE" -> {
                com.pafpl.qc.dto.AccessDtos.RuleSnap before = activity.read(e.getBeforeJson(), com.pafpl.qc.dto.AccessDtos.RuleSnap.class);
                com.pafpl.qc.dto.AccessDtos.RuleSnap now = screens.restore(before);
                yield new Object[]{before, now, "Put the " + before.screen().label() + " switch back as it was"};
            }
            default -> throw new ConflictException("This kind of change cannot be rolled back");
        };
        Object[] result = e.getOrgId() == null ? ActivityLog.quietly(() -> work.apply(null))
                : OrgContext.runAs(e.getOrgId(), () -> ActivityLog.quietly(() -> work.apply(null)));
        ActivityEntry rb = activity.rollback(e, "Rolled back #" + e.getId() + ": " + result[2], result[0], result[1]);
        // A record re-created by the rollback gets a new id: later changes are logged against it.
        if (result[0] instanceof RiceReportDto r) rb.setTargetId(r.id());
        if (result[0] instanceof DryerReportDto d) rb.setTargetId(d.id());
        if (result[0] instanceof UserSnap u) rb.setTargetId(u.id());
        if (result[0] instanceof com.pafpl.qc.dto.SampleDtos.SampleDto s) rb.setTargetId(s.id());
        return dto(rb, orgNames());
    }

    private Object[] restoreUser(ActivityEntry e) {
        UserSnap before = activity.read(e.getBeforeJson(), UserSnap.class);
        UserSnap after = activity.read(e.getAfterJson(), UserSnap.class);
        Long affectedOrg = before != null ? before.orgId() : after != null ? after.orgId() : null;
        if (affectedOrg != null) orgs.lockById(affectedOrg);
        if (before == null) { // undo "added": remove the account
            users.findById(e.getTargetId()).ifPresent(u -> {
                if (u.getRole() == com.pafpl.qc.domain.Enums.Role.ADMIN && u.isActive()) requireAdminLeft(u.getOrgId(), u.getId());
                users.delete(u);
            });
            return new Object[]{null, after, "Removed " + after.username() + " again"};
        }
        User u = users.findById(e.getTargetId()).orElseGet(User::new);
        if (u.getId() == null && users.existsByUsername(before.username())) throw new ConflictException("Username " + before.username() + " has been taken since");
        u.setOrgId(before.orgId());
        u.setUsername(before.username());
        u.setFullName(before.fullName());
        u.setRole(before.role());
        u.setActive(before.active());
        u.setPassword(before.password());
        u.setMustChangePassword(Boolean.TRUE.equals(before.mustChangePassword()));
        u.setUnitId(before.unitId());
        u.setAllLines(before.allLines() == null || before.allLines());
        u.getLineIds().clear();
        if (before.lineIds() != null) u.getLineIds().addAll(before.lineIds());
        // Sessions issued after the change stop working, as after any password change.
        u.setPasswordChangedAt(java.time.LocalDateTime.now().minusSeconds(1).withNano(0));
        u.setCreatedAt(before.createdAt());
        users.saveAndFlush(u);
        if (u.getOrgId() != null) requireAdminLeft(u.getOrgId(), null);
        return new Object[]{UserSnap.of(u), after, "Put " + before.username() + " back as it was"};
    }

    /** An organization always keeps an active admin, also through a rollback ({@code leaving}: the account about to go). */
    private void requireAdminLeft(Long orgId, Long leaving) {
        boolean any = users.findByOrgIdOrderByUsernameAsc(orgId).stream()
                .anyMatch(x -> x.getRole() == com.pafpl.qc.domain.Enums.Role.ADMIN && x.isActive() && !x.getId().equals(leaving));
        if (!any) throw new ConflictException("This rollback would leave the organization without an active admin. Make someone else an admin first.");
    }

    private Object[] restoreUnit(ActivityEntry e) {
        UnitSnap before = activity.read(e.getBeforeJson(), UnitSnap.class);
        Unit u = units.findById(e.getTargetId()).orElseThrow(() -> new ResourceNotFoundException("Unit not found"));
        UnitSnap now = UnitSnap.of(u);
        if (before == null) u.setActive(false); // reports may already use it, so "undo add" switches it off
        else {
            u.setName(before.name());
            u.setActive(before.active());
        }
        return new Object[]{UnitSnap.of(u), now, before == null ? "Switched unit " + u.getName() + " off" : "Put unit " + u.getName() + " back as it was"};
    }

    private Object[] restoreLine(ActivityEntry e) {
        LineSnap before = activity.read(e.getBeforeJson(), LineSnap.class);
        ProcessLine l = lines.findById(e.getTargetId()).orElseThrow(() -> new ResourceNotFoundException("Line not found"));
        LineSnap now = LineSnap.of(l);
        if (before == null) l.setActive(false);
        else {
            l.setUnitId(before.unitId());
            l.setCode(before.code());
            l.setProcessLabel(before.processLabel());
            l.setDefaultVariety(before.defaultVariety());
            l.setDefectLabel(before.defectLabel());
            l.setSortOrder(before.sortOrder());
            l.setActive(before.active());
        }
        return new Object[]{LineSnap.of(l), now, before == null ? "Switched line " + l.getCode() + " off" : "Put line " + l.getCode() + " back as it was"};
    }

    private Object[] restoreLookup(ActivityEntry e) {
        LookupSnap before = activity.read(e.getBeforeJson(), LookupSnap.class);
        LookupItem i = lookups.findById(e.getTargetId()).orElseThrow(() -> new ResourceNotFoundException("Item not found"));
        LookupSnap now = LookupSnap.of(i);
        if (before == null) {
            lookups.delete(i);
            return new Object[]{null, now, "Removed " + now.name() + " from the list again"};
        }
        i.setKind(before.kind());
        i.setName(before.name());
        i.setActive(before.active());
        return new Object[]{LookupSnap.of(i), now, "Put " + i.getName() + " back as it was"};
    }

    private Object[] restoreSource(ActivityEntry e) {
        com.pafpl.qc.dto.Snapshots.SourceSnap before = activity.read(e.getBeforeJson(), com.pafpl.qc.dto.Snapshots.SourceSnap.class);
        com.pafpl.qc.entity.ParamSource s = sources.findById(e.getTargetId()).orElseThrow(() -> new ResourceNotFoundException("Source not found"));
        com.pafpl.qc.dto.Snapshots.SourceSnap now = com.pafpl.qc.dto.Snapshots.SourceSnap.of(s);
        if (before == null) {
            // Past readings may name it, so an added source is switched off rather than removed.
            s.setActive(false);
            return new Object[]{com.pafpl.qc.dto.Snapshots.SourceSnap.of(s), now, "Switched off source " + s.getName() + " again"};
        }
        s.setName(before.name());
        s.setSortOrder(before.sortOrder());
        s.setActive(before.active());
        return new Object[]{com.pafpl.qc.dto.Snapshots.SourceSnap.of(s), now, "Put source " + s.getName() + " back as it was"};
    }

    private Object[] restoreLimit(ActivityEntry e) {
        LimitSnap before = activity.read(e.getBeforeJson(), LimitSnap.class);
        LimitSnap after = activity.read(e.getAfterJson(), LimitSnap.class);
        masters.saveLimit(new LimitRequest(before.reportType(), before.lineId(), before.parameter(), before.minValue(), before.maxValue()));
        return new Object[]{before, after, "Put the " + before.parameter() + " limit back as it was"};
    }

    private Object[] restoreOrg(ActivityEntry e) {
        OrgSnap before = activity.read(e.getBeforeJson(), OrgSnap.class);
        Organization o = orgs.findById(e.getTargetId()).orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        OrgSnap now = OrgSnap.of(o);
        if (before == null) o.setActive(false); // its data stays; it is switched off
        else {
            if (!before.name().equalsIgnoreCase(o.getName()) && orgs.existsByNameIgnoreCase(before.name())) throw new ConflictException("Another organization is now called " + before.name());
            o.setName(before.name());
            o.setActive(before.active());
        }
        return new Object[]{OrgSnap.of(o), now, before == null ? "Switched organization " + o.getName() + " off" : "Put organization " + o.getName() + " back as it was"};
    }

    /** Why this change cannot be rolled back, or null when it can. */
    private String whyNot(ActivityEntry e) {
        if (NOT_REVERSIBLE.contains(e.getAction())) return !e.getAction().equals("ROLLBACK") ? "A sign-in or sign-out cannot be rolled back" : "A rollback cannot itself be rolled back";
        if (e.getRolledBackAt() != null) return "Already rolled back by " + e.getRolledBackBy();
        if (!activity.isLatest(e)) return "This record has been changed since. Roll back the newer changes first.";
        return null;
    }

    private ActivityDto dto(ActivityEntry e, Map<Long, String> names) {
        String why = whyNot(e);
        return new ActivityDto(e.getId(), e.getAt(), e.getActorUsername(), e.getActorRole(), e.getOrgId(), e.getOrgId() == null ? null : names.get(e.getOrgId()),
                e.getAction(), e.getTargetType(), e.getTargetId(), e.getSummary(), e.getIp(), e.getRolledBackAt(), e.getRolledBackBy(), e.getRollbackOf(),
                why == null, why);
    }

    /** The snapshot with the password hash replaced by {@code label} (null keeps it, for comparing). */
    private JsonNode redact(String text, String label) {
        if (text == null) return null;
        try {
            JsonNode node = json.readTree(text);
            if (label != null && node instanceof ObjectNode o && o.has("password")) o.put("password", label);
            return node;
        } catch (Exception ex) {
            return null;
        }
    }

    private Map<Long, String> orgNames() {
        return orgs.findAll().stream().collect(Collectors.toMap(Organization::getId, Organization::getName));
    }

    private ActivityEntry find(Long id) {
        return log.findById(id).orElseThrow(() -> new ResourceNotFoundException("Activity not found: " + id));
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
