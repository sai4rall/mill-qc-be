package com.pafpl.qc.service;

import com.pafpl.qc.domain.DryerParam;
import com.pafpl.qc.domain.Enums.ReportStatus;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.LimitBook;
import com.pafpl.qc.domain.QualityMath;
import com.pafpl.qc.dto.ReportDtos.*;
import com.pafpl.qc.entity.DryerReading;
import com.pafpl.qc.entity.DryerReport;
import com.pafpl.qc.entity.ProcessLine;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.entity.DryerReportLine;
import com.pafpl.qc.entity.LineState;
import com.pafpl.qc.repository.DryerReportRepository;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** Paddy dryer (paraboil) reports: one per unit and date, with a list of batch rows per dryer line. */
@Service
public class DryerReportService {

    private final DryerReportRepository reports;
    private final ReportSupport support;

    private final ActivityLog activity;

    private final PeopleService peopleService;

    public DryerReportService(DryerReportRepository reports, ReportSupport support, ActivityLog activity, PeopleService peopleService) {
        this.peopleService = peopleService;
        this.activity = activity;
        this.reports = reports;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public Optional<DryerReportDto> find(Long unitId, LocalDate date) {
        support.unit(unitId);
        return reports.findByUnitIdAndReportDate(unitId, date).map(r -> toDto(r, true));
    }

    @Transactional(readOnly = true)
    public DryerReportDto get(Long id) {
        return toDto(load(id), true);
    }

    /**
     * Saves the dryer lines in the request (lines left out stay as they are), creating the report of that unit and date
     * if needed. A line is refused when it is submitted or someone else changed it since the screen loaded it.
     * Rows with nothing entered are dropped; the rest are numbered 1, 2, 3 … per line in the order sent.
     */
    @Transactional
    public DryerReportDto save(DryerReportRequest request, UserPrincipal who) {
        support.unit(request.unitId());
        // Lock the row first: saves and a submit of the same report then run one after another.
        DryerReportDto before = reports.lockByKey(request.unitId(), request.reportDate()).map(r -> toDto(r, false)).orElse(null);
        DryerReport saved = write(request, who.getUsername(), false);
        DryerReportDto after = toDto(saved, false);
        activity.record("SAVE", "DRYER_REPORT", after.id(), support.orgId(), "Edited the paraboil report of " + request.reportDate(), before, after);
        return toDto(saved, true);
    }

    /**
     * Rollback: puts the report back as it was in {@code snapshot} (null: the report did not exist, so it is deleted).
     * {@code currentId} is the report as it is now (null when it was deleted). Returns the restored report.
     */
    @Transactional
    public DryerReportDto restore(Long currentId, DryerReportDto snapshot, String who) {
        if (snapshot == null) {
            if (currentId != null) reports.findById(currentId).ifPresent(r -> {
                support.requireOwnUnit(r.getUnitId(), "Report");
                reports.delete(r);
            });
            return null;
        }
        DryerReport report = write(new DryerReportRequest(snapshot.unitId(), snapshot.reportDate(), snapshot.sections(), null), who, true);
        Map<Long, DryerSectionDto> byLine = snapshot.sections().stream().collect(Collectors.toMap(DryerSectionDto::lineId, l -> l));
        for (DryerReportLine line : report.getLines()) {
            DryerSectionDto was = byLine.get(line.getLineId());
            LineStateDto st = was == null ? null : was.state();
            LineState state = line.getState(); // snapshots from before lines had their own state carry the report's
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

    /** {@code restore}: a rollback putting back a whole snapshot, so no checks, and lines not in it are removed. */
    private DryerReport write(DryerReportRequest request, String who, boolean restore) {
        support.unit(request.unitId());
        Map<Long, ProcessLine> allLines = support.linesById();
        LocalDateTime now = LocalDateTime.now();

        DryerReport report = reports.lockByKey(request.unitId(), request.reportDate()).orElseGet(() -> {
            DryerReport r = new DryerReport();
            r.setUnitId(request.unitId());
            r.setReportDate(request.reportDate());
            r.setCreatedBy(who);
            r.setCreatedAt(now);
            return r;
        });
        if (!restore && report.getId() == null && request.version() != null)
            throw new ConflictException("This report has been deleted by someone else. Reload the page.");

        Map<Long, DryerReportLine> states = report.getLines().stream().collect(Collectors.toMap(DryerReportLine::getLineId, l -> l));
        PeopleService.People crew = restore ? null : peopleService.of(request.unitId());
        Set<Long> seen = new HashSet<>();
        for (DryerSectionDto section : Optional.ofNullable(request.sections()).orElse(List.of())) {
            ProcessLine master = support.line(allLines, section.lineId(), request.unitId(), ReportType.DRYER);
            if (!seen.add(section.lineId())) throw new IllegalArgumentException(master.getCode() + " is listed twice");
            DryerReportLine state = states.get(section.lineId());
            if (!restore) RiceReportService.checkLine(master.getCode(), state == null ? null : state.getState(), section.version());
            List<DryerRowDto> beforeRows = rowsOf(report, section.lineId());

            report.getReadings().removeIf(r -> r.getLineId().equals(section.lineId()));
            int serial = 0;
            for (DryerRowDto in : Optional.ofNullable(section.rows()).orElse(List.of())) {
                Map<String, BigDecimal> values = Optional.ofNullable(in.values()).orElse(Map.of());
                for (String key : values.keySet()) {
                    if (DryerParam.byKey(key).isEmpty()) throw new IllegalArgumentException("Unknown reading: " + key);
                }
                if (isBlank(in, values)) continue;
                DryerReading row = new DryerReading();
                row.setReport(report);
                row.setLineId(section.lineId());
                row.setSerialNo(++serial);
                row.setReadingTime(in.time());
                row.setVariety(Optional.ofNullable(ReportSupport.clean(in.variety())).orElse(master.getDefaultVariety()));
                row.setBatchNo(ReportSupport.clean(in.batchNo()));
                row.setDryersNo(ReportSupport.clean(in.dryersNo()));
                row.setSiloNo(ReportSupport.clean(in.siloNo()));
                // Operator and QC supervisor: people of this unit (names already on the line's batches may stay).
                row.setOperatorName(restore ? ReportSupport.clean(in.operator())
                        : PeopleService.pick(in.operator(), crew.operators(), keptNames(beforeRows, true), master.getCode() + " row " + serial + " operator"));
                row.setQcSupervisor(restore ? ReportSupport.clean(in.qcSupervisor())
                        : PeopleService.pick(in.qcSupervisor(), crew.supervisors(), keptNames(beforeRows, false), master.getCode() + " row " + serial + " QC supervisor"));
                row.setRemarks(ReportSupport.clean(in.remarks()));
                String where = master.getCode() + " row " + serial + " ";
                for (DryerParam p : DryerParam.values()) p.write(row, ReportSupport.checkedValue(where + p.label(), values.get(p.key())));
                report.getReadings().add(row);
            }

            if (serial == 0) { // no rows left on this line
                if (state != null) report.getLines().remove(state);
                continue;
            }
            if (state == null) {
                state = new DryerReportLine();
                state.setReport(report);
                state.setLineId(section.lineId());
                report.getLines().add(state);
                state.getState().changed(who, now);
            } else if (!rowsOf(report, section.lineId()).equals(beforeRows)) {
                state.getState().changed(who, now);
            }
        }
        if (restore) {
            report.getReadings().removeIf(r -> !seen.contains(r.getLineId()));
            report.getLines().removeIf(l -> !seen.contains(l.getLineId()));
        }

        settle(report);
        report.setOutOfLimitCount(countOutOfLimit(report, support.limits(ReportType.DRYER)));
        report.setUpdatedBy(who);
        report.setUpdatedAt(now);
        return reports.saveAndFlush(report);
    }

    private static List<DryerRowDto> rowsOf(DryerReport report, Long lineId) {
        return report.getReadings().stream().filter(r -> r.getLineId().equals(lineId))
                .sorted(Comparator.comparingInt(DryerReading::getSerialNo)).map(DryerReportService::rowDto).toList();
    }

    /** The report is submitted once every dryer line in it is. */
    static void settle(DryerReport report) {
        List<LineState> states = report.getLines().stream().map(DryerReportLine::getState).toList();
        report.setStatus(RiceReportService.statusOf(states));
        LineState last = states.stream().filter(LineState::isSubmitted)
                .max(Comparator.comparing(LineState::getSubmittedAt, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
        boolean submitted = report.getStatus() == ReportStatus.SUBMITTED;
        report.setSubmittedBy(submitted && last != null ? last.getSubmittedBy() : null);
        report.setSubmittedAt(submitted && last != null ? last.getSubmittedAt() : null);
    }

    /** A row counts as entered when it has a time, a batch number, a remark or any reading. */
    private static boolean isBlank(DryerRowDto in, Map<String, BigDecimal> values) {
        return in.time() == null && ReportSupport.clean(in.batchNo()) == null && ReportSupport.clean(in.remarks()) == null
                && !QualityMath.hasAny(values.values());
    }

    /** Submits (locks) dryer lines: the chosen ones, or every one the user can see. */
    @Transactional
    public DryerReportDto submit(Long id, List<Long> lineIds, UserPrincipal who) {
        DryerReport report = lock(id);
        DryerReportDto before = toDto(report, false);
        List<DryerReportLine> targets = chosen(report, lineIds);
        if (targets.isEmpty()) throw new IllegalArgumentException("Enter at least one batch before submitting");
        List<DryerReportLine> drafts = targets.stream().filter(l -> !l.getState().isSubmitted()).toList();
        if (drafts.isEmpty()) throw new ConflictException("This report has been submitted and is locked. Ask an admin to reopen it.");
        LocalDateTime now = LocalDateTime.now();
        drafts.forEach(l -> l.getState().submit(who.getUsername(), now));
        settle(report);
        activity.record("SUBMIT", "DRYER_REPORT", id, support.orgId(), "Submitted " + lineCodes(drafts) + " of the paraboil report of " + report.getReportDate(), before, toDto(report, false));
        return toDto(report, true);
    }

    /** Reopens submitted dryer lines (the chosen ones, or every one the user can see). Admins, support and dev admins only. */
    @Transactional
    public DryerReportDto reopen(Long id, List<Long> lineIds, UserPrincipal who) {
        ReportSupport.requireAdmin(who, "reopen a submitted report");
        DryerReport report = lock(id);
        List<DryerReportLine> submitted = chosen(report, lineIds).stream().filter(l -> l.getState().isSubmitted()).toList();
        if (submitted.isEmpty()) ReportSupport.requireSubmitted(ReportStatus.DRAFT);
        DryerReportDto before = toDto(report, false);
        LocalDateTime now = LocalDateTime.now();
        submitted.forEach(l -> {
            l.getState().reopen();
            l.getState().changed(who.getUsername(), now);
        });
        settle(report);
        report.setUpdatedBy(who.getUsername());
        report.setUpdatedAt(now);
        activity.record("REOPEN", "DRYER_REPORT", id, support.orgId(), "Reopened " + lineCodes(submitted) + " of the paraboil report of " + report.getReportDate(), before, toDto(report, false));
        return toDto(report, true);
    }

    /** Deletes the report; someone limited to some dryer lines clears only their own. Submitted lines only by an admin. */
    @Transactional
    public void delete(Long id, UserPrincipal who) {
        DryerReport report = lock(id);
        DryerReportDto before = toDto(report, false);
        if (support.scope().wholeUnit()) {
            if (report.getLines().stream().anyMatch(l -> l.getState().isSubmitted())) ReportSupport.requireAdmin(who, "delete a submitted report");
            activity.record("DELETE", "DRYER_REPORT", id, support.orgId(), "Deleted the paraboil report of " + report.getReportDate(), before, null);
            reports.delete(report);
            return;
        }
        List<DryerReportLine> mine = chosen(report, null);
        if (mine.isEmpty()) throw new ResourceNotFoundException("Nothing of yours to delete in this report");
        if (mine.stream().anyMatch(l -> l.getState().isSubmitted())) ReportSupport.requireAdmin(who, "delete a submitted dryer line");
        Set<Long> ids = mine.stream().map(DryerReportLine::getLineId).collect(Collectors.toSet());
        report.getReadings().removeIf(r -> ids.contains(r.getLineId()));
        report.getLines().removeAll(mine);
        if (report.getLines().isEmpty()) {
            activity.record("DELETE", "DRYER_REPORT", id, support.orgId(), "Deleted the paraboil report of " + report.getReportDate(), before, null);
            reports.delete(report);
            return;
        }
        settle(report);
        report.setOutOfLimitCount(countOutOfLimit(report, support.limits(ReportType.DRYER)));
        report.setUpdatedBy(who.getUsername());
        report.setUpdatedAt(LocalDateTime.now());
        reports.saveAndFlush(report);
        activity.record("SAVE", "DRYER_REPORT", id, support.orgId(), "Cleared " + lineCodes(mine) + " of the paraboil report of " + report.getReportDate(), before, toDto(report, false));
    }

    private List<DryerReportLine> chosen(DryerReport report, List<Long> lineIds) {
        Map<Long, ProcessLine> all = support.linesById();
        List<DryerReportLine> visible = report.getLines().stream().filter(l -> support.canSee(l.getLineId(), all)).toList();
        if (lineIds == null || lineIds.isEmpty()) return visible;
        Set<Long> ids = visible.stream().map(DryerReportLine::getLineId).collect(Collectors.toSet());
        for (Long lineId : lineIds) if (!ids.contains(lineId)) throw new ResourceNotFoundException("Line " + lineId + " has no batches in this report");
        return visible.stream().filter(l -> lineIds.contains(l.getLineId())).toList();
    }

    private String lineCodes(List<DryerReportLine> lines) {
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
        LimitBook limits = support.limits(orgId, ReportType.DRYER);
        java.util.Set<Long> own = support.unitIds(orgId);
        reports.findAll().stream().filter(r -> own.contains(r.getUnitId())).forEach(r -> r.setOutOfLimitCount(countOutOfLimit(r, limits)));
    }

    static int countOutOfLimit(DryerReport report, LimitBook limits) {
        int count = 0;
        for (DryerReading row : report.getReadings())
            for (DryerParam p : DryerParam.values())
                if (limits.isOut(row.getLineId(), p.key(), p.read(row))) count++;
        return count;
    }

    /** {@link #load} with the row locked until the transaction ends. */
    DryerReport lock(Long id) {
        DryerReport report = reports.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Dryer report not found: " + id));
        support.requireOwnUnit(report.getUnitId(), "Dryer report " + id);
        return report;
    }

    DryerReport load(Long id) {
        DryerReport report = reports.findById(id).orElseThrow(() -> new ResourceNotFoundException("Dryer report not found: " + id));
        support.requireOwnUnit(report.getUnitId(), "Dryer report " + id);
        return report;
    }

    /** {@code scoped}: only the dryer lines the user may see (status and counts of those); otherwise the whole report. */
    DryerReportDto toDto(DryerReport r, boolean scoped) {
        Map<Long, ProcessLine> allLines = support.linesById();
        boolean partial = scoped && !support.scope().wholeUnit();
        Map<Long, LineState> states = r.getLines().stream().collect(Collectors.toMap(DryerReportLine::getLineId, DryerReportLine::getState));
        Map<Long, List<DryerReading>> byLine = r.getReadings().stream()
                .filter(x -> !partial || support.canSee(x.getLineId(), allLines))
                .sorted(Comparator.comparingInt(DryerReading::getSerialNo))
                .collect(Collectors.groupingBy(DryerReading::getLineId, LinkedHashMap::new, Collectors.toList()));
        List<DryerSectionDto> sections = allLines.values().stream() // sheet order
                .filter(l -> byLine.containsKey(l.getId()))
                .map(l -> {
                    LineState st = states.get(l.getId());
                    return new DryerSectionDto(l.getId(), l.getCode(), l.getProcessLabel(), l.getDefectLabel(),
                            byLine.get(l.getId()).stream().map(DryerReportService::rowDto).toList(), averages(byLine.get(l.getId())),
                            st == null ? null : st.getVersion(), st == null ? null : RiceReportService.stateDto(st));
                })
                .toList();
        ReportStatus status = r.getStatus();
        int out = r.getOutOfLimitCount();
        String submittedBy = r.getSubmittedBy();
        LocalDateTime submittedAt = r.getSubmittedAt();
        if (partial) {
            List<LineState> shown = byLine.keySet().stream().map(states::get).filter(Objects::nonNull).toList();
            status = RiceReportService.statusOf(shown);
            LimitBook limits = support.limits(ReportType.DRYER);
            out = 0;
            for (List<DryerReading> rows : byLine.values()) for (DryerReading x : rows) for (DryerParam p : DryerParam.values()) if (limits.isOut(x.getLineId(), p.key(), p.read(x))) out++;
            LineState last = shown.stream().filter(LineState::isSubmitted)
                    .max(Comparator.comparing(LineState::getSubmittedAt, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
            submittedBy = status == ReportStatus.SUBMITTED && last != null ? last.getSubmittedBy() : null;
            submittedAt = status == ReportStatus.SUBMITTED && last != null ? last.getSubmittedAt() : null;
        }
        return new DryerReportDto(r.getId(), r.getUnitId(), support.unitNames().get(r.getUnitId()), r.getReportDate(), status, out,
                new Audit(r.getCreatedBy(), r.getCreatedAt(), r.getUpdatedBy(), r.getUpdatedAt(), submittedBy, submittedAt), sections,
                r.getId() == null ? null : r.getVersion(),
                averages(byLine.values().stream().flatMap(List::stream).toList()));
    }

    private static DryerRowDto rowDto(DryerReading row) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (DryerParam p : DryerParam.values()) values.put(p.key(), p.read(row));
        return new DryerRowDto(row.getSerialNo(), row.getReadingTime(), row.getVariety(), row.getBatchNo(), row.getDryersNo(),
                row.getSiloNo(), row.getOperatorName(), row.getQcSupervisor(), row.getRemarks(), values);
    }

    /** Average of each averaged column over the rows (blank cells ignored; no key when the column is empty). Also used
     *  over all lines' rows together, each batch counting once. */
    static Map<String, BigDecimal> averages(List<DryerReading> rows) {
        Map<String, BigDecimal> averages = new LinkedHashMap<>();
        for (DryerParam p : DryerParam.values()) {
            if (!p.averaged()) continue;
            BigDecimal avg = QualityMath.average(rows.stream().map(p::read).toList());
            if (avg != null) averages.put(p.key(), avg);
        }
        return averages;
    }

    /** The operators ({@code operators}) or QC supervisors already named on a line's batches. */
    private static Set<String> keptNames(List<DryerRowDto> rows, boolean operators) {
        Set<String> out = new HashSet<>();
        for (DryerRowDto r : rows) {
            String n = operators ? r.operator() : r.qcSupervisor();
            if (n != null) out.add(n);
        }
        return out;
    }
}
