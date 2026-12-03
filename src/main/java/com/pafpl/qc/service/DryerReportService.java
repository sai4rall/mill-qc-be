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
import com.pafpl.qc.exception.ResourceNotFoundException;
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

    public DryerReportService(DryerReportRepository reports, ReportSupport support, ActivityLog activity) {
        this.activity = activity;
        this.reports = reports;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public Optional<DryerReportDto> find(Long unitId, LocalDate date) {
        support.unit(unitId);
        return reports.findByUnitIdAndReportDate(unitId, date).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public DryerReportDto get(Long id) {
        return toDto(load(id));
    }

    /**
     * Creates the report of that unit and date, or replaces its rows while it is still a draft.
     * Rows with nothing entered are dropped; the rest are numbered 1, 2, 3 … per line in the order sent.
     */
    @Transactional
    public DryerReportDto save(DryerReportRequest request, UserPrincipal who) {
        support.unit(request.unitId());
        // Lock the row first: saves and a submit of the same report then run one after another.
        DryerReportDto before = reports.lockByKey(request.unitId(), request.reportDate()).map(this::toDto).orElse(null);
        DryerReportDto after = toDto(write(request, who.getUsername(), true));
        activity.record("SAVE", "DRYER_REPORT", after.id(), support.orgId(), "Edited the paraboil report of " + String.valueOf(request.reportDate()), before, after);
        return after;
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
        DryerReport report = write(new DryerReportRequest(snapshot.unitId(), snapshot.reportDate(), snapshot.sections(), null), who, false);
        report.setStatus(snapshot.status());
        report.setCreatedBy(snapshot.audit().createdBy());
        report.setCreatedAt(snapshot.audit().createdAt());
        report.setSubmittedBy(snapshot.audit().submittedBy());
        report.setSubmittedAt(snapshot.audit().submittedAt());
        return toDto(reports.saveAndFlush(report));
    }

    private DryerReport write(DryerReportRequest request, String who, boolean checkDraft) {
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
        if (checkDraft) {
            ReportSupport.requireDraft(report.getStatus());
            ReportSupport.requireVersion(report.getId(), report.getVersion(), request.version(), report.getUpdatedBy(), report.getUpdatedAt());
        }

        report.getReadings().clear();
        Set<Long> seen = new HashSet<>();
        for (DryerSectionDto section : Optional.ofNullable(request.sections()).orElse(List.of())) {
            ProcessLine master = support.line(allLines, section.lineId(), request.unitId(), ReportType.DRYER);
            if (!seen.add(section.lineId())) throw new IllegalArgumentException(master.getCode() + " is listed twice");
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
                row.setOperatorName(ReportSupport.clean(in.operator()));
                row.setQcSupervisor(ReportSupport.clean(in.qcSupervisor()));
                row.setRemarks(ReportSupport.clean(in.remarks()));
                String where = master.getCode() + " row " + serial + " ";
                for (DryerParam p : DryerParam.values()) p.write(row, ReportSupport.checkedValue(where + p.label(), values.get(p.key())));
                report.getReadings().add(row);
            }
        }

        report.setOutOfLimitCount(countOutOfLimit(report, support.limits(ReportType.DRYER)));
        report.setUpdatedBy(who);
        report.setUpdatedAt(now);
        return reports.saveAndFlush(report);
    }

    /** A row counts as entered when it has a time, a batch number, a remark or any reading. */
    private static boolean isBlank(DryerRowDto in, Map<String, BigDecimal> values) {
        return in.time() == null && ReportSupport.clean(in.batchNo()) == null && ReportSupport.clean(in.remarks()) == null
                && !QualityMath.hasAny(values.values());
    }

    @Transactional
    public DryerReportDto submit(Long id, UserPrincipal who) {
        DryerReport report = lock(id);
        DryerReportDto before = toDto(report);
        ReportSupport.requireDraft(report.getStatus());
        if (report.getReadings().isEmpty()) throw new IllegalArgumentException("Enter at least one batch before submitting");
        report.setStatus(ReportStatus.SUBMITTED);
        report.setSubmittedBy(who.getUsername());
        report.setSubmittedAt(LocalDateTime.now());
        DryerReportDto after = toDto(report);
        activity.record("SUBMIT", "DRYER_REPORT", id, support.orgId(), "Submitted the paraboil report of " + report.getReportDate(), before, after);
        return after;
    }

    @Transactional
    public DryerReportDto reopen(Long id, UserPrincipal who) {
        ReportSupport.requireAdmin(who, "reopen a submitted report");
        DryerReport report = lock(id);
        ReportSupport.requireSubmitted(report.getStatus());
        DryerReportDto before = toDto(report);
        report.setStatus(ReportStatus.DRAFT);
        report.setSubmittedBy(null);
        report.setSubmittedAt(null);
        report.setUpdatedBy(who.getUsername());
        report.setUpdatedAt(LocalDateTime.now());
        DryerReportDto after = toDto(report);
        activity.record("REOPEN", "DRYER_REPORT", id, support.orgId(), "Reopened the paraboil report of " + report.getReportDate(), before, after);
        return after;
    }

    /** Drafts can be deleted by whoever records reports; a submitted report only by an admin. */
    @Transactional
    public void delete(Long id, UserPrincipal who) {
        DryerReport report = lock(id);
        if (report.getStatus() == ReportStatus.SUBMITTED) ReportSupport.requireAdmin(who, "delete a submitted report");
        activity.record("DELETE", "DRYER_REPORT", id, support.orgId(), "Deleted the paraboil report of " + report.getReportDate(), toDto(report), null);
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

    DryerReportDto toDto(DryerReport r) {
        Map<Long, ProcessLine> allLines = support.linesById();
        Map<Long, List<DryerReading>> byLine = r.getReadings().stream()
                .sorted(Comparator.comparingInt(DryerReading::getSerialNo))
                .collect(Collectors.groupingBy(DryerReading::getLineId, LinkedHashMap::new, Collectors.toList()));
        List<DryerSectionDto> sections = allLines.values().stream() // sheet order
                .filter(l -> byLine.containsKey(l.getId()))
                .map(l -> new DryerSectionDto(l.getId(), l.getCode(), l.getProcessLabel(), l.getDefectLabel(),
                        byLine.get(l.getId()).stream().map(DryerReportService::rowDto).toList(), averages(byLine.get(l.getId()))))
                .toList();
        return new DryerReportDto(r.getId(), r.getUnitId(), support.unitNames().get(r.getUnitId()), r.getReportDate(), r.getStatus(),
                r.getOutOfLimitCount(),
                new Audit(r.getCreatedBy(), r.getCreatedAt(), r.getUpdatedBy(), r.getUpdatedAt(), r.getSubmittedBy(), r.getSubmittedAt()), sections,
                r.getId() == null ? null : r.getVersion());
    }

    private static DryerRowDto rowDto(DryerReading row) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (DryerParam p : DryerParam.values()) values.put(p.key(), p.read(row));
        return new DryerRowDto(row.getSerialNo(), row.getReadingTime(), row.getVariety(), row.getBatchNo(), row.getDryersNo(),
                row.getSiloNo(), row.getOperatorName(), row.getQcSupervisor(), row.getRemarks(), values);
    }

    /** Average of each averaged column over the rows (blank cells ignored; no key when the column is empty). */
    static Map<String, BigDecimal> averages(List<DryerReading> rows) {
        Map<String, BigDecimal> averages = new LinkedHashMap<>();
        for (DryerParam p : DryerParam.values()) {
            if (!p.averaged()) continue;
            BigDecimal avg = QualityMath.average(rows.stream().map(p::read).toList());
            if (avg != null) averages.put(p.key(), avg);
        }
        return averages;
    }
}
