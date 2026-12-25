package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.ReportStatus;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.Enums.Shift;
import com.pafpl.qc.domain.LimitBook;
import com.pafpl.qc.domain.QualityMath;
import com.pafpl.qc.domain.RiceParam;
import com.pafpl.qc.dto.ReportDtos.*;
import com.pafpl.qc.entity.ProcessLine;
import com.pafpl.qc.entity.RiceReading;
import com.pafpl.qc.entity.RiceReport;
import com.pafpl.qc.entity.RiceReportLine;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.entity.LineState;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pafpl.qc.entity.ParamSource;
import com.pafpl.qc.repository.ParamSourceRepository;
import com.pafpl.qc.repository.RiceReportRepository;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** Rice analysis reports: one per unit, date and shift, with a block of timed readings per rice-mill line. */
@Service
public class RiceReportService {

    private final RiceReportRepository reports;
    private final ReportSupport support;

    private final ActivityLog activity;
    private final ParamSourceRepository sources;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<LinkedHashMap<String, List<String>>> SOURCES_TYPE = new TypeReference<>() {};

    public RiceReportService(RiceReportRepository reports, ReportSupport support, ActivityLog activity, ParamSourceRepository sources) {
        this.sources = sources;
        this.activity = activity;
        this.reports = reports;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public Optional<RiceReportDto> find(Long unitId, LocalDate date, Shift shift) {
        support.unit(unitId);
        return reports.findByUnitIdAndReportDateAndShift(unitId, date, shift).map(r -> toDto(r, true));
    }

    @Transactional(readOnly = true)
    public RiceReportDto get(Long id) {
        return toDto(load(id), true);
    }

    /**
     * Saves the lines in the request (lines left out stay as they are), creating the report of that unit, date and
     * shift if needed. A line is refused when it is submitted or when someone else changed it since the screen loaded
     * it; two people working on different rice mills of one report never block each other.
     * Readings with no values and lines with nothing entered are not stored.
     */
    @Transactional
    public RiceReportDto save(RiceReportRequest request, UserPrincipal who) {
        support.unit(request.unitId());
        // Lock the row first: saves and a submit of the same report then run one after another.
        RiceReportDto before = reports.lockByKey(request.unitId(), request.reportDate(), request.shift()).map(r -> toDto(r, false)).orElse(null);
        RiceReport saved = write(request, who.getUsername(), false);
        RiceReportDto after = toDto(saved, false);
        activity.record("SAVE", "RICE_REPORT", after.id(), support.orgId(), "Edited the rice report of " + request.reportDate() + " "
                + request.shift().name().toLowerCase() + " shift (" + codes(request.lines()) + ")", before, after);
        return toDto(saved, true);
    }

    private String codes(List<RiceLineDto> lines) {
        Map<Long, ProcessLine> all = support.linesById();
        return lines == null ? "" : lines.stream().map(l -> Optional.ofNullable(all.get(l.lineId())).map(ProcessLine::getCode).orElse("?")).collect(Collectors.joining(", "));
    }

    /**
     * Rollback: puts the report back as it was in {@code snapshot} (null: the report did not exist, so it is deleted).
     * {@code currentId} is the report as it is now (null when it was deleted). Returns the restored report.
     */
    @Transactional
    public RiceReportDto restore(Long currentId, RiceReportDto snapshot, String who) {
        if (snapshot == null) {
            if (currentId != null) reports.findById(currentId).ifPresent(r -> {
                support.requireOwnUnit(r.getUnitId(), "Report");
                reports.delete(r);
            });
            return null;
        }
        RiceReport report = write(new RiceReportRequest(snapshot.unitId(), snapshot.reportDate(), snapshot.shift(), snapshot.lines(), null,
                Optional.ofNullable(snapshot.skippedTimes()).orElse(List.of())), who, true);
        Map<Long, RiceLineDto> byLine = snapshot.lines().stream().collect(Collectors.toMap(RiceLineDto::lineId, l -> l));
        for (RiceReportLine line : report.getLines()) {
            RiceLineDto was = byLine.get(line.getLineId());
            LineStateDto st = was == null ? null : was.state();
            // Snapshots from before lines had their own state carry the report's.
            LineState state = line.getState();
            state.setStatus(st != null ? st.status() : snapshot.status());
            state.setSubmittedBy(st != null ? st.submittedBy() : snapshot.audit().submittedBy());
            state.setSubmittedAt(st != null ? st.submittedAt() : snapshot.audit().submittedAt());
            state.changed(who, LocalDateTime.now());
        }
        report.setCreatedBy(snapshot.audit().createdBy());
        report.setCreatedAt(snapshot.audit().createdAt());
        settle(report);
        return toDto(reports.saveAndFlush(report), false);
    }

    /**
     * Writes the lines of the request. {@code restore}: a rollback putting back a whole snapshot, so no checks, and lines
     * not in it are removed.
     */
    private RiceReport write(RiceReportRequest request, String who, boolean restore) {
        support.unit(request.unitId());
        Map<Long, ProcessLine> allLines = support.linesById();
        LocalDateTime now = LocalDateTime.now();

        RiceReport report = reports.lockByKey(request.unitId(), request.reportDate(), request.shift())
                .orElseGet(() -> {
                    RiceReport r = new RiceReport();
                    r.setUnitId(request.unitId());
                    r.setReportDate(request.reportDate());
                    r.setShift(request.shift());
                    r.setCreatedBy(who);
                    r.setCreatedAt(now);
                    return r;
                });
        if (!restore && report.getId() == null && request.version() != null)
            throw new ConflictException("This report has been deleted by someone else. Reload the page.");

        Map<String, List<ParamSource>> catalog = sources.findByOrgIdOrderByParameterAscSortOrderAscNameAsc(support.orgId()).stream()
                .collect(Collectors.groupingBy(ParamSource::getParameter, LinkedHashMap::new, Collectors.toList()));
        Map<Long, RiceReportLine> existing = report.getLines().stream().collect(Collectors.toMap(RiceReportLine::getLineId, l -> l));
        Set<Long> listed = new HashSet<>();
        for (RiceLineDto in : Optional.ofNullable(request.lines()).orElse(List.of())) {
            ProcessLine master = support.line(allLines, in.lineId(), request.unitId(), ReportType.RICE);
            if (!listed.add(in.lineId())) throw new IllegalArgumentException(master.getCode() + " is listed twice");

            RiceReportLine line = existing.get(in.lineId());
            if (!restore) checkLine(master.getCode(), line == null ? null : line.getState(), in.version());
            boolean isNew = line == null;
            Object beforeContent = isNew ? null : content(line);
            if (isNew) {
                line = new RiceReportLine();
                line.setReport(report);
                line.setLineId(in.lineId());
            }
            line.setVarietyLabel(Optional.ofNullable(ReportSupport.clean(in.varietyLabel())).orElse(master.getDefaultVariety()));
            line.setYielding(ReportSupport.checkedValue(master.getCode() + " yielding", in.yielding()));
            applyReadings(line, in.readings(), master.getCode(), catalog);

            if (line.getReadings().isEmpty() && line.getYielding() == null) { // nothing entered for this line
                if (!isNew) report.getLines().remove(line);
                continue;
            }
            if (isNew) report.getLines().add(line);
            if (isNew || !content(line).equals(beforeContent)) line.getState().changed(who, now);
        }
        if (restore) report.getLines().removeIf(l -> !listed.contains(l.getLineId()));
        if (request.skippedTimes() != null) {
            String skipped = RiceTimes.join(RiceTimes.checked(request.skippedTimes(), request.shift(), 0, RiceTimes.MAX, "Times left out"));
            if (!restore && !Objects.equals(skipped, report.getSkippedTimes()) && report.getStatus() == ReportStatus.SUBMITTED)
                throw new ConflictException("This report has been submitted and is locked. Ask an admin to reopen it.");
            report.setSkippedTimes(skipped);
        }

        settle(report);
        report.setOutOfLimitCount(countOutOfLimit(report, support.limits(ReportType.RICE)));
        report.setUpdatedBy(who);
        report.setUpdatedAt(now);
        return reports.saveAndFlush(report);
    }

    /** What a save may change of one line: refused when it is submitted, or changed by someone else since {@code sent}. */
    static void checkLine(String code, LineState stored, Long sent) {
        if (stored == null) {
            if (sent != null) throw new ConflictException(code + " was cleared by someone else while you were working on it. Reload to see the latest version, then enter your change again.");
            return;
        }
        if (stored.isSubmitted()) throw new ConflictException(code + " has been submitted and is locked. Ask an admin to reopen it.");
        if (sent == null || sent != stored.getVersion()) {
            String when = stored.getUpdatedAt() == null ? "" : " at " + com.pafpl.qc.config.AppTime.time12(stored.getUpdatedAt().toLocalTime());
            String by = stored.getUpdatedBy() == null ? "someone else" : stored.getUpdatedBy();
            throw new ConflictException(code + " was changed by " + by + when + " while you were working on it. "
                    + "Reload to see the latest version, then enter your change again.");
        }
    }

    /** The report is submitted once every line in it is; its submitted by/at are those of the last line submitted. */
    static void settle(RiceReport report) {
        List<LineState> states = report.getLines().stream().map(RiceReportLine::getState).toList();
        report.setStatus(statusOf(states));
        LineState last = states.stream().filter(LineState::isSubmitted)
                .max(Comparator.comparing(LineState::getSubmittedAt, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
        boolean submitted = report.getStatus() == ReportStatus.SUBMITTED;
        report.setSubmittedBy(submitted && last != null ? last.getSubmittedBy() : null);
        report.setSubmittedAt(submitted && last != null ? last.getSubmittedAt() : null);
    }

    /** Submitted when there is at least one line and every one is submitted. */
    public static ReportStatus statusOf(Collection<LineState> states) {
        return !states.isEmpty() && states.stream().allMatch(LineState::isSubmitted) ? ReportStatus.SUBMITTED : ReportStatus.DRAFT;
    }

    /** A line's contents, to tell whether a save changed it. */
    private static Object content(RiceReportLine line) {
        return List.of(Objects.toString(line.getVarietyLabel()), Objects.toString(line.getYielding()),
                line.getReadings().stream().map(RiceReportService::readingDto).toList());
    }

    private static void applyReadings(RiceReportLine line, List<RiceReadingDto> incoming, String lineCode, Map<String, List<ParamSource>> catalog) {
        Map<String, RiceReading> byTime = line.getReadings().stream().collect(Collectors.toMap(RiceReading::getReadingTime, r -> r));
        Set<String> kept = new HashSet<>();
        for (RiceReadingDto in : Optional.ofNullable(incoming).orElse(List.of())) {
            Map<String, BigDecimal> values = Optional.ofNullable(in.values()).orElse(Map.of());
            for (String key : values.keySet()) {
                if (RiceParam.byKey(key).isEmpty()) throw new IllegalArgumentException("Unknown reading: " + key);
            }
            if (!QualityMath.hasAny(values.values())) continue; // an empty row on the grid
            if (!kept.add(in.time())) throw new IllegalArgumentException(lineCode + " has " + in.time() + " twice");

            RiceReading reading = byTime.get(in.time());
            if (reading == null) {
                reading = new RiceReading();
                reading.setReportLine(line);
                reading.setReadingTime(in.time());
                line.getReadings().add(reading);
            }
            for (RiceParam p : RiceParam.values()) {
                p.write(reading, ReportSupport.checkedValue(lineCode + " " + in.time() + " " + p.label(), values.get(p.key())));
            }
            reading.setSources(writeSources(checkedSources(in.sources(), catalog, lineCode + " " + in.time())));
        }
        line.getReadings().removeIf(r -> !kept.contains(r.getReadingTime()));
        line.getReadings().sort(Comparator.comparing(RiceReading::getReadingTime));
    }

    /**
     * The sources chosen for a reading, checked against the organization's list and tidied: names as in the list and
     * in its order, and a parameter whose choice covers every source that is switched on dropped (that is "mixed").
     */
    static Map<String, List<String>> checkedSources(Map<String, List<String>> chosen, Map<String, List<ParamSource>> catalog, String where) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (chosen == null) return out;
        for (RiceParam p : RiceParam.values()) {
            List<String> names = chosen.get(p.key());
            if (names == null) continue;
            if (!p.sourced()) throw new IllegalArgumentException(p.label() + " has no sample sources");
            if (names.isEmpty()) throw new IllegalArgumentException(where + " " + p.label() + ": pick at least one source, or leave it as mixed");
            List<ParamSource> known = catalog.getOrDefault(p.key(), List.of());
            Set<String> wanted = new HashSet<>();
            for (String n : names) {
                String key = n == null ? "" : n.trim().toUpperCase();
                if (known.stream().noneMatch(s -> s.getName().equalsIgnoreCase(key))) throw new IllegalArgumentException(where + " " + p.label() + ": unknown source " + n);
                wanted.add(key);
            }
            List<String> picked = known.stream().filter(s -> wanted.contains(s.getName().toUpperCase())).map(ParamSource::getName).toList();
            boolean allActive = known.stream().filter(ParamSource::isActive).allMatch(s -> wanted.contains(s.getName().toUpperCase()))
                    && picked.size() == known.stream().filter(ParamSource::isActive).count();
            if (!allActive) out.put(p.key(), picked);
        }
        for (String key : chosen.keySet()) if (RiceParam.byKey(key).isEmpty()) throw new IllegalArgumentException("Unknown reading: " + key);
        return out;
    }

    private static String writeSources(Map<String, List<String>> sources) {
        if (sources.isEmpty()) return null;
        try {
            return JSON.writeValueAsString(sources);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static Map<String, List<String>> readSources(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return JSON.readValue(json, SOURCES_TYPE);
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    /**
     * Submits (locks) lines of the report: the chosen ones, or every line the user can see. The report counts as
     * submitted once all its lines are.
     */
    @Transactional
    public RiceReportDto submit(Long id, List<Long> lineIds, UserPrincipal who) {
        RiceReport report = lock(id);
        RiceReportDto before = toDto(report, false);
        List<RiceReportLine> targets = chosen(report, lineIds);
        if (targets.isEmpty()) throw new IllegalArgumentException("Enter at least one reading before submitting");
        List<RiceReportLine> drafts = targets.stream().filter(l -> !l.getState().isSubmitted()).toList();
        if (drafts.isEmpty()) throw new ConflictException("This report has been submitted and is locked. Ask an admin to reopen it.");
        LocalDateTime now = LocalDateTime.now();
        drafts.forEach(l -> l.getState().submit(who.getUsername(), now));
        settle(report);
        activity.record("SUBMIT", "RICE_REPORT", id, support.orgId(), "Submitted " + lineCodes(drafts) + " of the rice report of " + report.getReportDate(), before, toDto(report, false));
        return toDto(report, true);
    }

    /** Reopens submitted lines (the chosen ones, or every one the user can see). Admins, support and dev admins only. */
    @Transactional
    public RiceReportDto reopen(Long id, List<Long> lineIds, UserPrincipal who) {
        ReportSupport.requireAdmin(who, "reopen a submitted report");
        RiceReport report = lock(id);
        List<RiceReportLine> submitted = chosen(report, lineIds).stream().filter(l -> l.getState().isSubmitted()).toList();
        if (submitted.isEmpty()) ReportSupport.requireSubmitted(ReportStatus.DRAFT);
        RiceReportDto before = toDto(report, false);
        LocalDateTime now = LocalDateTime.now();
        submitted.forEach(l -> {
            l.getState().reopen();
            l.getState().changed(who.getUsername(), now);
        });
        settle(report);
        report.setUpdatedBy(who.getUsername());
        report.setUpdatedAt(now);
        activity.record("REOPEN", "RICE_REPORT", id, support.orgId(), "Reopened " + lineCodes(submitted) + " of the rice report of " + report.getReportDate(), before, toDto(report, false));
        return toDto(report, true);
    }

    /**
     * Deletes the report. Someone limited to some rice mills clears only their own lines (the report goes when nothing
     * is left). Submitted lines only by an admin.
     */
    @Transactional
    public void delete(Long id, UserPrincipal who) {
        RiceReport report = lock(id);
        RiceReportDto before = toDto(report, false);
        if (support.scope().wholeUnit()) {
            if (report.getLines().stream().anyMatch(l -> l.getState().isSubmitted())) ReportSupport.requireAdmin(who, "delete a submitted report");
            activity.record("DELETE", "RICE_REPORT", id, support.orgId(), "Deleted the rice report of " + report.getReportDate(), before, null);
            reports.delete(report);
            return;
        }
        List<RiceReportLine> mine = chosen(report, null);
        if (mine.isEmpty()) throw new ResourceNotFoundException("Nothing of yours to delete in this report");
        if (mine.stream().anyMatch(l -> l.getState().isSubmitted())) ReportSupport.requireAdmin(who, "delete a submitted rice mill");
        report.getLines().removeAll(mine);
        if (report.getLines().isEmpty()) {
            activity.record("DELETE", "RICE_REPORT", id, support.orgId(), "Deleted the rice report of " + report.getReportDate(), before, null);
            reports.delete(report);
            return;
        }
        settle(report);
        report.setOutOfLimitCount(countOutOfLimit(report, support.limits(ReportType.RICE)));
        report.setUpdatedBy(who.getUsername());
        report.setUpdatedAt(LocalDateTime.now());
        reports.saveAndFlush(report);
        activity.record("SAVE", "RICE_REPORT", id, support.orgId(), "Cleared " + lineCodes(mine) + " of the rice report of " + report.getReportDate(), before, toDto(report, false));
    }

    /** The report's lines the user can see; with {@code lineIds}, only those (each must be one of them). */
    private List<RiceReportLine> chosen(RiceReport report, List<Long> lineIds) {
        Map<Long, ProcessLine> all = support.linesById();
        List<RiceReportLine> visible = report.getLines().stream().filter(l -> support.canSee(l.getLineId(), all)).toList();
        if (lineIds == null || lineIds.isEmpty()) return visible;
        Set<Long> ids = visible.stream().map(RiceReportLine::getLineId).collect(Collectors.toSet());
        for (Long lineId : lineIds) if (!ids.contains(lineId)) throw new ResourceNotFoundException("Line " + lineId + " has no readings in this report");
        return visible.stream().filter(l -> lineIds.contains(l.getLineId())).toList();
    }

    private String lineCodes(List<RiceReportLine> lines) {
        Map<Long, ProcessLine> all = support.linesById();
        return lines.stream().map(l -> Optional.ofNullable(all.get(l.getLineId())).map(ProcessLine::getCode).orElse("?")).collect(Collectors.joining(", "));
    }

    /** Recounts the current organization's reports against its limits (after an admin changes them). */
    @Transactional
    public void recountAll() {
        recountOrg(support.orgId());
    }

    /** Recounts one organization's reports against its limits. */
    @Transactional
    public void recountOrg(Long orgId) {
        LimitBook limits = support.limits(orgId, ReportType.RICE);
        java.util.Set<Long> own = support.unitIds(orgId);
        reports.findAll().stream().filter(r -> own.contains(r.getUnitId())).forEach(r -> r.setOutOfLimitCount(countOutOfLimit(r, limits)));
    }

    static int countOutOfLimit(RiceReport report, LimitBook limits) {
        int count = 0;
        for (RiceReportLine line : report.getLines())
            for (RiceReading reading : line.getReadings())
                for (RiceParam p : RiceParam.values())
                    if (limits.isOut(line.getLineId(), p.key(), p.read(reading))) count++;
        return count;
    }

    /** {@link #load} with the row locked until the transaction ends. */
    RiceReport lock(Long id) {
        RiceReport report = reports.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Rice report not found: " + id));
        support.requireOwnUnit(report.getUnitId(), "Rice report " + id);
        return report;
    }

    RiceReport load(Long id) {
        RiceReport report = reports.findById(id).orElseThrow(() -> new ResourceNotFoundException("Rice report not found: " + id));
        support.requireOwnUnit(report.getUnitId(), "Rice report " + id);
        return report;
    }

    /**
     * {@code scoped}: as the current user may see it (only their lines, with status and counts of those lines);
     * otherwise the whole report (activity snapshots and rollback).
     */
    RiceReportDto toDto(RiceReport r, boolean scoped) {
        Map<Long, ProcessLine> allLines = support.linesById();
        List<Long> order = new ArrayList<>(allLines.keySet());
        boolean partial = scoped && !support.scope().wholeUnit();
        List<RiceReportLine> shown = r.getLines().stream()
                .filter(l -> !partial || support.canSee(l.getLineId(), allLines))
                .sorted(Comparator.comparingInt(l -> order.indexOf(l.getLineId())))
                .toList();
        List<RiceLineDto> lines = shown.stream()
                .map(l -> new RiceLineDto(l.getLineId(), Optional.ofNullable(allLines.get(l.getLineId())).map(ProcessLine::getCode).orElse("?"),
                        l.getVarietyLabel(), l.getYielding(),
                        l.getReadings().stream().map(RiceReportService::readingDto).toList(), averages(l),
                        l.getState().getVersion(), stateDto(l.getState())))
                .toList();
        ReportStatus status = r.getStatus();
        int out = r.getOutOfLimitCount();
        String submittedBy = r.getSubmittedBy();
        LocalDateTime submittedAt = r.getSubmittedAt();
        if (partial) { // only this user's lines count
            status = statusOf(shown.stream().map(RiceReportLine::getState).toList());
            LimitBook limits = support.limits(ReportType.RICE);
            out = 0;
            for (RiceReportLine l : shown) for (RiceReading x : l.getReadings()) for (RiceParam p : RiceParam.values()) if (limits.isOut(l.getLineId(), p.key(), p.read(x))) out++;
            LineState last = shown.stream().map(RiceReportLine::getState).filter(LineState::isSubmitted)
                    .max(Comparator.comparing(LineState::getSubmittedAt, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
            submittedBy = status == ReportStatus.SUBMITTED && last != null ? last.getSubmittedBy() : null;
            submittedAt = status == ReportStatus.SUBMITTED && last != null ? last.getSubmittedAt() : null;
        }
        return new RiceReportDto(r.getId(), r.getUnitId(), support.unitNames().get(r.getUnitId()), r.getReportDate(), r.getShift(),
                status, out,
                new Audit(r.getCreatedBy(), r.getCreatedAt(), r.getUpdatedBy(), r.getUpdatedAt(), submittedBy, submittedAt), lines,
                r.getId() == null ? null : r.getVersion(),
                RiceTimes.parse(r.getSkippedTimes(), List.of()),
                millAverages(shown),
                com.pafpl.qc.domain.QualityMath.average(shown.stream().map(RiceReportLine::getYielding).filter(Objects::nonNull).toList()));
    }

    static LineStateDto stateDto(LineState s) {
        return new LineStateDto(s.getStatus(), s.getSubmittedBy(), s.getSubmittedAt(), s.getUpdatedBy(), s.getUpdatedAt());
    }

    private static RiceReadingDto readingDto(RiceReading reading) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (RiceParam p : RiceParam.values()) values.put(p.key(), p.read(reading));
        return new RiceReadingDto(reading.getReadingTime(), values, readSources(reading.getSources()));
    }

    /** Average of each column over all readings of all the given rice mills, each reading counting once. */
    static Map<String, BigDecimal> millAverages(List<RiceReportLine> lines) {
        Map<String, BigDecimal> averages = new LinkedHashMap<>();
        for (RiceParam p : RiceParam.values()) {
            BigDecimal avg = QualityMath.average(lines.stream().flatMap(l -> l.getReadings().stream()).map(p::read).toList());
            if (avg != null) averages.put(p.key(), avg);
        }
        return averages;
    }

    /** Average of each column over the line's readings (blank cells ignored; no key when the column is empty). */
    static Map<String, BigDecimal> averages(RiceReportLine line) {
        Map<String, BigDecimal> averages = new LinkedHashMap<>();
        for (RiceParam p : RiceParam.values()) {
            BigDecimal avg = QualityMath.average(line.getReadings().stream().map(p::read).toList());
            if (avg != null) averages.put(p.key(), avg);
        }
        return averages;
    }
}
