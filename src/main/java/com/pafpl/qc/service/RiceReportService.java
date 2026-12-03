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
import com.pafpl.qc.exception.ResourceNotFoundException;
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

    public RiceReportService(RiceReportRepository reports, ReportSupport support, ActivityLog activity) {
        this.activity = activity;
        this.reports = reports;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public Optional<RiceReportDto> find(Long unitId, LocalDate date, Shift shift) {
        support.unit(unitId);
        return reports.findByUnitIdAndReportDateAndShift(unitId, date, shift).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public RiceReportDto get(Long id) {
        return toDto(load(id));
    }

    /**
     * Creates the report of that unit, date and shift, or replaces its contents while it is still a draft.
     * Readings with no values and lines with nothing entered are not stored.
     */
    @Transactional
    public RiceReportDto save(RiceReportRequest request, UserPrincipal who) {
        support.unit(request.unitId());
        // Lock the row first: saves and a submit of the same report then run one after another.
        RiceReportDto before = reports.lockByKey(request.unitId(), request.reportDate(), request.shift()).map(this::toDto).orElse(null);
        RiceReportDto after = toDto(write(request, who.getUsername(), true));
        activity.record("SAVE", "RICE_REPORT", after.id(), support.orgId(), "Edited the rice report of " + request.reportDate() + " " + request.shift().name().toLowerCase() + " shift", before, after);
        return after;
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
        RiceReport report = write(new RiceReportRequest(snapshot.unitId(), snapshot.reportDate(), snapshot.shift(), snapshot.lines(), null), who, false);
        report.setStatus(snapshot.status());
        report.setCreatedBy(snapshot.audit().createdBy());
        report.setCreatedAt(snapshot.audit().createdAt());
        report.setSubmittedBy(snapshot.audit().submittedBy());
        report.setSubmittedAt(snapshot.audit().submittedAt());
        return toDto(reports.saveAndFlush(report));
    }

    private RiceReport write(RiceReportRequest request, String who, boolean checkDraft) {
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
        if (checkDraft) {
            ReportSupport.requireDraft(report.getStatus());
            ReportSupport.requireVersion(report.getId(), report.getVersion(), request.version(), report.getUpdatedBy(), report.getUpdatedAt());
        }

        Map<Long, RiceReportLine> existing = report.getLines().stream().collect(Collectors.toMap(RiceReportLine::getLineId, l -> l));
        Set<Long> kept = new HashSet<>();
        for (RiceLineDto in : Optional.ofNullable(request.lines()).orElse(List.of())) {
            ProcessLine master = support.line(allLines, in.lineId(), request.unitId(), ReportType.RICE);
            if (!kept.add(in.lineId())) throw new IllegalArgumentException(master.getCode() + " is listed twice");

            RiceReportLine line = existing.get(in.lineId());
            boolean isNew = line == null;
            if (isNew) {
                line = new RiceReportLine();
                line.setReport(report);
                line.setLineId(in.lineId());
            }
            line.setVarietyLabel(Optional.ofNullable(ReportSupport.clean(in.varietyLabel())).orElse(master.getDefaultVariety()));
            line.setYielding(ReportSupport.checkedValue(master.getCode() + " yielding", in.yielding()));
            applyReadings(line, in.readings(), master.getCode());

            if (line.getReadings().isEmpty() && line.getYielding() == null) {
                kept.remove(in.lineId()); // nothing entered for this line
            } else if (isNew) {
                report.getLines().add(line);
            }
        }
        report.getLines().removeIf(l -> !kept.contains(l.getLineId()));

        report.setOutOfLimitCount(countOutOfLimit(report, support.limits(ReportType.RICE)));
        report.setUpdatedBy(who);
        report.setUpdatedAt(now);
        return reports.saveAndFlush(report);
    }

    private static void applyReadings(RiceReportLine line, List<RiceReadingDto> incoming, String lineCode) {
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
        }
        line.getReadings().removeIf(r -> !kept.contains(r.getReadingTime()));
        line.getReadings().sort(Comparator.comparing(RiceReading::getReadingTime));
    }

    @Transactional
    public RiceReportDto submit(Long id, UserPrincipal who) {
        RiceReport report = lock(id);
        RiceReportDto before = toDto(report);
        ReportSupport.requireDraft(report.getStatus());
        if (report.getLines().isEmpty()) throw new IllegalArgumentException("Enter at least one reading before submitting");
        report.setStatus(ReportStatus.SUBMITTED);
        report.setSubmittedBy(who.getUsername());
        report.setSubmittedAt(LocalDateTime.now());
        RiceReportDto after = toDto(report);
        activity.record("SUBMIT", "RICE_REPORT", id, support.orgId(), "Submitted the rice report of " + report.getReportDate(), before, after);
        return after;
    }

    @Transactional
    public RiceReportDto reopen(Long id, UserPrincipal who) {
        ReportSupport.requireAdmin(who, "reopen a submitted report");
        RiceReport report = lock(id);
        ReportSupport.requireSubmitted(report.getStatus());
        RiceReportDto before = toDto(report);
        report.setStatus(ReportStatus.DRAFT);
        report.setSubmittedBy(null);
        report.setSubmittedAt(null);
        report.setUpdatedBy(who.getUsername());
        report.setUpdatedAt(LocalDateTime.now());
        RiceReportDto after = toDto(report);
        activity.record("REOPEN", "RICE_REPORT", id, support.orgId(), "Reopened the rice report of " + report.getReportDate(), before, after);
        return after;
    }

    /** Drafts can be deleted by whoever records reports; a submitted report only by an admin. */
    @Transactional
    public void delete(Long id, UserPrincipal who) {
        RiceReport report = lock(id);
        if (report.getStatus() == ReportStatus.SUBMITTED) ReportSupport.requireAdmin(who, "delete a submitted report");
        activity.record("DELETE", "RICE_REPORT", id, support.orgId(), "Deleted the rice report of " + report.getReportDate(), toDto(report), null);
        reports.delete(report);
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

    RiceReportDto toDto(RiceReport r) {
        Map<Long, ProcessLine> allLines = support.linesById();
        List<Long> order = new ArrayList<>(allLines.keySet());
        List<RiceLineDto> lines = r.getLines().stream()
                .sorted(Comparator.comparingInt(l -> order.indexOf(l.getLineId())))
                .map(l -> new RiceLineDto(l.getLineId(), Optional.ofNullable(allLines.get(l.getLineId())).map(ProcessLine::getCode).orElse("?"),
                        l.getVarietyLabel(), l.getYielding(),
                        l.getReadings().stream().map(RiceReportService::readingDto).toList(), averages(l)))
                .toList();
        return new RiceReportDto(r.getId(), r.getUnitId(), support.unitNames().get(r.getUnitId()), r.getReportDate(), r.getShift(),
                r.getStatus(), r.getOutOfLimitCount(),
                new Audit(r.getCreatedBy(), r.getCreatedAt(), r.getUpdatedBy(), r.getUpdatedAt(), r.getSubmittedBy(), r.getSubmittedAt()), lines,
                r.getId() == null ? null : r.getVersion());
    }

    private static RiceReadingDto readingDto(RiceReading reading) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (RiceParam p : RiceParam.values()) values.put(p.key(), p.read(reading));
        return new RiceReadingDto(reading.getReadingTime(), values);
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
