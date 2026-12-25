package com.pafpl.qc.service;

import com.pafpl.qc.config.AppTime;
import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.dto.SampleDtos.*;
import com.pafpl.qc.entity.TruckSample;
import com.pafpl.qc.entity.Unit;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.RepeatSampleException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.OrganizationRepository;
import com.pafpl.qc.repository.TruckSampleRepository;
import com.pafpl.qc.repository.UserRepository;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Truck samples. A sample collector records each truck whose sample was taken; the sample is then marked as handed in at
 * the lab. A truck can be sampled more than once a day: the second recording first warns who collected it and when, and
 * is kept (numbered 2, 3 …) when the person confirms.
 */
@Service
public class SampleService {

    private final TruckSampleRepository samples;
    private final ReportSupport support;
    private final OrganizationRepository orgs;
    private final UserRepository users;
    private final ActivityLog activity;

    public SampleService(TruckSampleRepository samples, ReportSupport support, OrganizationRepository orgs, UserRepository users, ActivityLog activity) {
        this.samples = samples;
        this.support = support;
        this.orgs = orgs;
        this.users = users;
        this.activity = activity;
    }

    /** The day's samples of the current organization (today when no date), optionally of one unit; newest first. */
    @Transactional(readOnly = true)
    public List<SampleDto> list(LocalDate date, Long unitId) {
        if (unitId != null) support.unit(unitId);
        Map<Long, String> names = support.unitNames();
        return samples.findByOrgIdAndSampleDateOrderByCollectedAtDescIdDesc(support.orgId(), date == null ? AppTime.today() : date).stream()
                .filter(s -> (unitId == null || s.getUnitId().equals(unitId)) && names.containsKey(s.getUnitId()))
                .map(s -> SampleDto.of(s, names.get(s.getUnitId())))
                .toList();
    }

    /**
     * Records a truck's sample. If the truck was already sampled today and {@code confirmRepeat} is not set, nothing is
     * saved and the answer is 409 with the earlier samples. The organization row is locked, so two people recording the
     * same truck at the same moment cannot both miss each other's sample.
     */
    @Transactional
    public SampleDto collect(CollectRequest request, UserPrincipal who) {
        Unit unit = support.unit(request.unitId());
        if (!unit.isActive()) throw new IllegalArgumentException("Unit " + unit.getName() + " is switched off");
        String display = display(request.truckNumber());
        String key = key(display);
        if (!com.pafpl.qc.dto.Rules.TRUCK_PLATE.matcher(key).matches()) throw new IllegalArgumentException(com.pafpl.qc.dto.Rules.TRUCK_PLATE_MSG);
        if (key.length() < 4 || key.length() > 12 || !key.matches(".*\\d.*"))
            throw new IllegalArgumentException("Enter the full truck number, e.g. AP 39 TA 1234");
        Long orgId = support.orgId();
        orgs.lockById(orgId);
        LocalDate today = AppTime.today();
        List<TruckSample> earlier = samples.findByOrgIdAndSampleDateAndTruckKeyOrderByCollectedAtAscIdAsc(orgId, today, key);
        // The same truck typed differently ("AP39TA1234" after "AP 39 TA 1234") keeps the first spelling of the day.
        if (!earlier.isEmpty()) display = earlier.get(0).getTruckNumber();
        if (!earlier.isEmpty() && !Boolean.TRUE.equals(request.confirmRepeat())) {
            Map<Long, String> names = support.unitNames();
            throw new RepeatSampleException(repeatMessage(display, earlier),
                    earlier.stream().map(s -> new EarlierSample(s.getId(), s.getTruckNumber(), names.get(s.getUnitId()), s.getCollectedBy(),
                            s.getCollectedByName(), s.getCollectedAt(), s.getLabSubmittedAt() != null)).toList());
        }
        TruckSample s = new TruckSample();
        s.setOrgId(orgId);
        s.setUnitId(unit.getId());
        s.setSampleDate(today);
        s.setTruckNumber(display);
        s.setTruckKey(key);
        s.setRepeatNo(earlier.size() + 1);
        s.setCollectedBy(who.getUsername());
        s.setCollectedByName(fullName(who));
        s.setCollectedAt(LocalDateTime.now().withNano(0));
        samples.saveAndFlush(s);
        SampleDto after = SampleDto.of(s, unit.getName());
        activity.record("COLLECT", "SAMPLE", s.getId(), orgId, "Collected a sample from truck " + display
                + (s.getRepeatNo() > 1 ? " (sample " + s.getRepeatNo() + " today)" : ""), null, after);
        return after;
    }

    /** Marks the sample as handed in at the lab (once; a second time is answered 409 with who did it). */
    @Transactional
    public SampleDto submitAtLab(Long id, UserPrincipal who) {
        TruckSample s = lock(id);
        if (s.getLabSubmittedAt() != null)
            throw new ConflictException("This sample was already marked as submitted at the lab by " + s.getLabSubmittedByName()
                    + " at " + time(s.getLabSubmittedAt()) + ".");
        return markAtLab(s, who, fullName(who), LocalDateTime.now().withNano(0));
    }

    /**
     * Marks several samples as handed in at the lab together, all with the same time. Samples someone else marked
     * meanwhile are left as they were and returned separately; an unknown sample (or one of another organization or
     * unit) fails the whole hand-in with 404, so nothing is half done. Rows are locked in id order (no deadlocks).
     */
    @Transactional
    public LabSubmitResult submitAtLab(List<Long> ids, UserPrincipal who) {
        String name = fullName(who);
        LocalDateTime now = LocalDateTime.now().withNano(0);
        List<SampleDto> submitted = new java.util.ArrayList<>();
        List<SampleDto> already = new java.util.ArrayList<>();
        for (Long id : ids.stream().distinct().sorted().toList()) {
            TruckSample s = lock(id);
            if (s.getLabSubmittedAt() != null) already.add(dto(s));
            else submitted.add(markAtLab(s, who, name, now));
        }
        return new LabSubmitResult(submitted, already);
    }

    private SampleDto markAtLab(TruckSample s, UserPrincipal who, String name, LocalDateTime at) {
        SampleDto before = dto(s);
        s.setLabSubmittedBy(who.getUsername());
        s.setLabSubmittedByName(name);
        s.setLabSubmittedAt(at);
        samples.saveAndFlush(s);
        SampleDto after = dto(s);
        activity.record("LAB_SUBMIT", "SAMPLE", s.getId(), s.getOrgId(), "Submitted the sample of truck " + s.getTruckNumber() + " at the lab", before, after);
        return after;
    }

    /**
     * Removes a sample recorded by mistake. A sample collector may remove only their own, and only before it reaches the
     * lab; once it is at the lab only an admin (or support / dev admin) may remove it.
     */
    @Transactional
    public void delete(Long id, UserPrincipal who) {
        TruckSample s = lock(id);
        boolean submitted = s.getLabSubmittedAt() != null;
        if (submitted) ReportSupport.requireAdmin(who, "remove a sample that is already at the lab");
        if (who.getRole() == Role.SAMPLE_COLLECTOR && !who.getUsername().equals(s.getCollectedBy()))
            throw new AccessDeniedException("You can only remove samples you recorded");
        activity.record("DELETE", "SAMPLE", id, s.getOrgId(), "Removed the sample of truck " + s.getTruckNumber(), dto(s), null);
        samples.delete(s);
    }

    /** The longest period one report covers (a year), so a report never loads the whole history at once. */
    static final int MAX_REPORT_DAYS = 366;

    /**
     * The turnaround report: samples collected between {@code from} and {@code to} (plant days, both included), newest first,
     * one page at a time, with totals and times over all matching samples. {@code status}: AT_LAB, WAITING or null (all).
     */
    @Transactional(readOnly = true)
    public TurnaroundReport report(LocalDate from, LocalDate to, Long unitId, String status, String truck, int page, int size) {
        LocalDate today = AppTime.today();
        LocalDate end = to == null ? today : to;
        LocalDate start = from == null ? end : from;
        if (start.isAfter(end)) throw new IllegalArgumentException("The start date is after the end date");
        if (java.time.temporal.ChronoUnit.DAYS.between(start, end) >= MAX_REPORT_DAYS) throw new IllegalArgumentException("Choose at most " + MAX_REPORT_DAYS + " days");
        if (status != null && !status.equals("AT_LAB") && !status.equals("WAITING")) throw new IllegalArgumentException("Status must be AT_LAB or WAITING");
        if (page < 0) throw new IllegalArgumentException("Page cannot be negative");
        if (size < 1 || size > 100) throw new IllegalArgumentException("Page size must be 1 to 100");
        if (unitId != null) support.unit(unitId);
        else if (!support.scope().all()) unitId = support.scope().unitId(); // limited to one unit: only its samples
        String like = null;
        if (truck != null && !truck.isBlank()) {
            if (!truck.matches("[A-Za-z0-9 -]{1,20}")) throw new IllegalArgumentException("Truck number: use only letters, digits, spaces or dashes");
            like = "%" + key(truck) + "%";
        }
        Long orgId = support.orgId();
        var found = samples.report(orgId, start, end, unitId, like, status, org.springframework.data.domain.PageRequest.of(page, size));
        Map<Long, String> names = support.unitNames();
        LocalDateTime now = LocalDateTime.now();
        List<TurnaroundRow> rows = found.getContent().stream().map(s -> new TurnaroundRow(SampleDto.of(s, names.get(s.getUnitId())),
                s.getLabSubmittedAt() == null ? null : minutes(s.getCollectedAt(), s.getLabSubmittedAt()),
                s.getLabSubmittedAt() == null ? minutes(s.getCollectedAt(), now) : null)).toList();

        List<Long> toLab = new java.util.ArrayList<>();
        long waiting = 0, total = 0;
        Long longestWait = null;
        for (Object[] t : samples.reportTimes(orgId, start, end, unitId, like, status)) {
            total++;
            LocalDateTime collected = (LocalDateTime) t[0], atLab = (LocalDateTime) t[1];
            if (atLab != null) toLab.add(minutes(collected, atLab));
            else {
                waiting++;
                long w = minutes(collected, now);
                if (longestWait == null || w > longestWait) longestWait = w;
            }
        }
        java.util.Collections.sort(toLab);
        TurnaroundSummary summary = new TurnaroundSummary(total, toLab.size(), waiting,
                toLab.isEmpty() ? null : Math.round(toLab.stream().mapToLong(Long::longValue).average().orElse(0)),
                toLab.isEmpty() ? null : median(toLab),
                toLab.isEmpty() ? null : toLab.get(toLab.size() - 1),
                toLab.isEmpty() ? null : toLab.get(0),
                longestWait);
        return new TurnaroundReport(rows, page, size, found.getTotalElements(), found.getTotalPages(), start, end, summary);
    }

    /** Whole minutes between two times (never negative). */
    static long minutes(LocalDateTime from, LocalDateTime to) {
        return Math.max(0, java.time.Duration.between(from, to).toMinutes());
    }

    static long median(List<Long> sorted) {
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : Math.round((sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0);
    }

    /** Rollback: puts the sample back as it was in {@code snapshot} (null: it did not exist, so it is removed). */
    @Transactional
    public SampleDto restore(Long currentId, SampleDto snapshot) {
        TruckSample s = currentId == null ? null : samples.findById(currentId).orElse(null);
        if (s != null && !s.getOrgId().equals(support.orgId())) throw new ResourceNotFoundException("Sample not found");
        if (snapshot == null) {
            if (s != null) samples.delete(s);
            return null;
        }
        if (s == null) s = new TruckSample();
        s.setOrgId(snapshot.orgId());
        s.setUnitId(snapshot.unitId());
        s.setSampleDate(snapshot.sampleDate());
        s.setTruckNumber(snapshot.truckNumber());
        s.setTruckKey(snapshot.truckKey());
        s.setRepeatNo(snapshot.repeatNo());
        s.setCollectedBy(snapshot.collectedBy());
        s.setCollectedByName(snapshot.collectedByName());
        s.setCollectedAt(snapshot.collectedAt());
        s.setLabSubmittedBy(snapshot.labSubmittedBy());
        s.setLabSubmittedByName(snapshot.labSubmittedByName());
        s.setLabSubmittedAt(snapshot.labSubmittedAt());
        samples.saveAndFlush(s);
        return dto(s);
    }

    /** Upper case, single spaces, no spaces around dashes: "ap 39  ta-1234 " -> "AP 39 TA-1234". */
    static String display(String raw) {
        return raw.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").replaceAll("\\s*-\\s*", "-");
    }

    /** Letters and digits only, so "AP 39 TA 1234", "AP39TA1234" and "ap-39-ta-1234" are the same truck. */
    static String key(String truck) {
        return truck.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    static String repeatMessage(String truck, List<TruckSample> earlier) {
        TruckSample last = earlier.get(earlier.size() - 1);
        String by = last.getCollectedByName() + " (" + last.getCollectedBy() + ")";
        if (earlier.size() == 1) return "The sample of truck " + truck + " was already collected today by " + by + " at " + time(last.getCollectedAt()) + ".";
        return "The sample of truck " + truck + " was already collected " + earlier.size() + " times today, last by " + by + " at " + time(last.getCollectedAt()) + ".";
    }

    private static String time(LocalDateTime at) {
        return AppTime.time12(at.toLocalTime());
    }

    private String fullName(UserPrincipal who) {
        return users.findById(who.getId()).map(u -> u.getFullName()).orElse(who.getUsername());
    }

    private TruckSample lock(Long id) {
        TruckSample s = samples.lockById(id).orElseThrow(() -> new ResourceNotFoundException("Sample not found: " + id));
        if (!s.getOrgId().equals(support.orgId()) || !support.scope().unit(s.getUnitId())) throw new ResourceNotFoundException("Sample not found: " + id);
        return s;
    }

    private SampleDto dto(TruckSample s) {
        return SampleDto.of(s, support.unitNames().get(s.getUnitId()));
    }
}
