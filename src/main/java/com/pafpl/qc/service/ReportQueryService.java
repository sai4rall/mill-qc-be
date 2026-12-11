package com.pafpl.qc.service;

import com.pafpl.qc.config.AppTime;
import com.pafpl.qc.domain.DryerParam;
import com.pafpl.qc.domain.Enums.ReportStatus;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.Enums.Shift;
import com.pafpl.qc.domain.LimitBook;
import com.pafpl.qc.domain.QualityMath;
import com.pafpl.qc.domain.RiceParam;
import com.pafpl.qc.dto.ReportDtos.*;
import com.pafpl.qc.entity.*;
import com.pafpl.qc.repository.DryerReportRepository;
import com.pafpl.qc.repository.RiceReportRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Read-only views across both kinds of report: the Reports list and the dashboard. */
@Service
@Transactional(readOnly = true)
public class ReportQueryService {

    /** The longest period one request may cover, so a wide date range cannot load years of readings at once. */
    static final int MAX_DAYS = 366;

    private final RiceReportRepository riceReports;
    private final DryerReportRepository dryerReports;
    private final ReportSupport support;

    public ReportQueryService(RiceReportRepository riceReports, DryerReportRepository dryerReports, ReportSupport support) {
        this.riceReports = riceReports;
        this.dryerReports = dryerReports;
        this.support = support;
    }

    /** Reports in the period, newest first. Every filter is optional. */
    public List<ReportSummary> list(ReportType type, Long unitId, LocalDate from, LocalDate to, ReportStatus status, boolean flaggedOnly) {
        return list(type, unitId, from, to, status, flaggedOnly, null, null);
    }

    /**
     * As above, plus a rice shift and a dryer line. With a line, a paraboil report is listed only when it has batches on
     * that line, and its batch and out-of-limit counts are for that line alone.
     */
    public List<ReportSummary> list(ReportType type, Long unitId, LocalDate from, LocalDate to, ReportStatus status, boolean flaggedOnly,
                                    Shift shift, Long lineId) {
        LocalDate end = to != null ? to : AppTime.today();
        LocalDate start = from != null ? from : end.minusDays(29);
        checkRange(start, end);
        Map<Long, String> unitNames = support.unitNames();
        Set<Long> own = unitNames.keySet();
        LimitBook dryerLimits = support.limits(ReportType.DRYER);
        Seen see = seen();
        if (lineId != null && !see.line(lineId)) return List.of();

        Stream<ReportSummary> rice = type == ReportType.DRYER ? Stream.empty()
                : riceReports.findByReportDateBetweenOrderByReportDateDescShiftAsc(start, end).stream()
                        .filter(r -> own.contains(r.getUnitId()))
                        .filter(r -> shift == null || shift == r.getShift())
                        .filter(r -> !see.partial() || r.getLines().stream().anyMatch(l -> see.line(l.getLineId())))
                        .map(r -> see.partial() ? partialSummary(r, unitNames, see) : summary(r, unitNames));
        Stream<ReportSummary> dryer = type == ReportType.RICE ? Stream.empty()
                : dryerReports.findByReportDateBetweenOrderByReportDateDesc(start, end).stream()
                        .filter(r -> own.contains(r.getUnitId()))
                        .filter(r -> lineId == null || r.getReadings().stream().anyMatch(row -> lineId.equals(row.getLineId())))
                        .filter(r -> !see.partial() || r.getReadings().stream().anyMatch(row -> see.line(row.getLineId())))
                        .map(r -> lineId != null ? lineSummary(r, Set.of(lineId), unitNames, dryerLimits)
                                : see.partial() ? lineSummary(r, see.dryerLines(r), unitNames, dryerLimits) : summary(r, unitNames));

        return Stream.concat(rice, dryer)
                .filter(s -> unitId == null || unitId.equals(s.unitId()))
                .filter(s -> status == null || status == s.status())
                .filter(s -> !flaggedOnly || s.outOfLimitCount() > 0)
                .sorted(Comparator.comparing(ReportSummary::reportDate).reversed().thenComparing(ReportSummary::type))
                .toList();
    }

    static void checkRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) throw new IllegalArgumentException("From date cannot be after To date");
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) throw new IllegalArgumentException("Choose a period of at most one year");
    }

    private static ReportSummary summary(RiceReport r, Map<Long, String> unitNames) {
        int readings = r.getLines().stream().mapToInt(l -> l.getReadings().size()).sum();
        return new ReportSummary(ReportType.RICE, r.getId(), r.getUnitId(), unitNames.get(r.getUnitId()), r.getReportDate(), r.getShift(),
                r.getStatus(), r.getLines().size(), readings, r.getOutOfLimitCount(), r.getUpdatedBy(), r.getUpdatedAt(),
                r.getSubmittedBy(), r.getSubmittedAt());
    }

    private static ReportSummary summary(DryerReport r, Map<Long, String> unitNames) {
        int lines = (int) r.getReadings().stream().map(DryerReading::getLineId).distinct().count();
        return new ReportSummary(ReportType.DRYER, r.getId(), r.getUnitId(), unitNames.get(r.getUnitId()), r.getReportDate(), null,
                r.getStatus(), lines, r.getReadings().size(), r.getOutOfLimitCount(), r.getUpdatedBy(), r.getUpdatedAt(),
                r.getSubmittedBy(), r.getSubmittedAt());
    }

    /** A paraboil report counted over some of its dryer lines only (a line filter, or a user limited to some lines). */
    private static ReportSummary lineSummary(DryerReport r, Set<Long> lineIds, Map<Long, String> unitNames, LimitBook limits) {
        List<DryerReading> rows = r.getReadings().stream().filter(row -> lineIds.contains(row.getLineId())).toList();
        int out = 0;
        for (DryerReading row : rows)
            for (DryerParam p : DryerParam.values())
                if (limits.isOut(row.getLineId(), p.key(), p.read(row))) out++;
        List<LineState> states = r.getLines().stream().filter(l -> lineIds.contains(l.getLineId())).map(DryerReportLine::getState).toList();
        ReportStatus status = RiceReportService.statusOf(states);
        int lines = (int) rows.stream().map(DryerReading::getLineId).distinct().count();
        return new ReportSummary(ReportType.DRYER, r.getId(), r.getUnitId(), unitNames.get(r.getUnitId()), r.getReportDate(), null,
                status, lines, rows.size(), out, r.getUpdatedBy(), r.getUpdatedAt(), lastSubmit(states, status), lastSubmitAt(states, status));
    }

    /** A rice report counted over the rice mills the user may see. */
    private ReportSummary partialSummary(RiceReport r, Map<Long, String> unitNames, Seen see) {
        List<RiceReportLine> shown = r.getLines().stream().filter(l -> see.line(l.getLineId())).toList();
        LimitBook limits = support.limits(ReportType.RICE);
        int readings = 0, out = 0;
        for (RiceReportLine l : shown) {
            readings += l.getReadings().size();
            for (RiceReading x : l.getReadings()) for (RiceParam p : RiceParam.values()) if (limits.isOut(l.getLineId(), p.key(), p.read(x))) out++;
        }
        List<LineState> states = shown.stream().map(RiceReportLine::getState).toList();
        ReportStatus status = RiceReportService.statusOf(states);
        return new ReportSummary(ReportType.RICE, r.getId(), r.getUnitId(), unitNames.get(r.getUnitId()), r.getReportDate(), r.getShift(),
                status, shown.size(), readings, out, r.getUpdatedBy(), r.getUpdatedAt(), lastSubmit(states, status), lastSubmitAt(states, status));
    }

    private static String lastSubmit(List<LineState> states, ReportStatus status) {
        return last(states, status) == null ? null : last(states, status).getSubmittedBy();
    }

    private static LocalDateTime lastSubmitAt(List<LineState> states, ReportStatus status) {
        return last(states, status) == null ? null : last(states, status).getSubmittedAt();
    }

    private static LineState last(List<LineState> states, ReportStatus status) {
        if (status != ReportStatus.SUBMITTED) return null;
        return states.stream().max(Comparator.comparing(LineState::getSubmittedAt, Comparator.nullsFirst(Comparator.naturalOrder()))).orElse(null);
    }

    /** Which lines the user may see: everything, or (partial) the assigned lines of their unit. */
    record Seen(boolean partial, java.util.function.Predicate<Long> test) {
        boolean line(Long lineId) { return !partial || test.test(lineId); }

        Set<Long> dryerLines(DryerReport r) {
            return r.getReadings().stream().map(DryerReading::getLineId).filter(this::line).collect(Collectors.toSet());
        }
    }

    private Seen seen() {
        Map<Long, ProcessLine> all = support.linesById();
        return new Seen(!support.scope().wholeUnit(), id -> support.canSee(id, all));
    }

    // ------------------------------------------------------------------ Dashboard

    /**
     * Figures for the period (default: the last 14 days) with the same-length period before it for comparison,
     * per-line daily trends, today's entry status per line and which readings went out of limit most often.
     */
    public Dashboard dashboard(Long unitId, LocalDate from, LocalDate to) {
        LocalDate today = AppTime.today();
        LocalDate end = to != null ? to : today;
        LocalDate start = from != null ? from : end.minusDays(13);
        checkRange(start, end);
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        LocalDate prevEnd = start.minusDays(1), prevStart = prevEnd.minusDays(days - 1);

        Map<Long, ProcessLine> lines = support.linesById();
        LimitBook riceLimits = support.limits(ReportType.RICE), dryerLimits = support.limits(ReportType.DRYER);

        Seen see = seen();
        List<RiceReport> rice = riceIn(unitId, start, end);
        List<DryerReport> dryer = dryerIn(unitId, start, end);

        List<TrendPoint> riceTrend = new ArrayList<>();
        for (RiceReport r : rice) for (RiceReportLine l : r.getLines()) {
            if (!see.line(l.getLineId())) continue;
            Map<String, BigDecimal> v = new LinkedHashMap<>(RiceReportService.averages(l));
            if (l.getYielding() != null) v.put("yielding", l.getYielding());
            riceTrend.add(new TrendPoint(r.getReportDate(), code(lines, l.getLineId()), v));
        }
        List<TrendPoint> dryerTrend = new ArrayList<>();
        for (DryerReport r : dryer) {
            Map<Long, List<DryerReading>> byLine = r.getReadings().stream().filter(x -> see.line(x.getLineId())).collect(Collectors.groupingBy(DryerReading::getLineId));
            byLine.forEach((lineId, rows) -> dryerTrend.add(new TrendPoint(r.getReportDate(), code(lines, lineId), DryerReportService.averages(rows))));
        }
        Comparator<TrendPoint> byDateThenLine = Comparator.comparing(TrendPoint::date).thenComparing(TrendPoint::lineCode);
        riceTrend.sort(byDateThenLine);
        dryerTrend.sort(byDateThenLine);

        // Which parameters were out of limit, most frequent first.
        Map<String, int[]> flagCounts = new LinkedHashMap<>();
        Map<String, FlagCount> flagInfo = new HashMap<>();
        for (RiceReport r : rice) for (RiceReportLine l : r.getLines()) for (RiceReading x : l.getReadings()) for (RiceParam p : RiceParam.values()) {
            if (see.line(l.getLineId()) && riceLimits.isOut(l.getLineId(), p.key(), p.read(x))) {
                String label = p.group() == null ? p.label() : p.group() + " " + p.label().toLowerCase();
                flagInfo.putIfAbsent("RICE|" + p.key(), new FlagCount(ReportType.RICE, p.key(), label, 0));
                flagCounts.computeIfAbsent("RICE|" + p.key(), k -> new int[1])[0]++;
            }
        }
        for (DryerReport r : dryer) for (DryerReading x : r.getReadings()) for (DryerParam p : DryerParam.values()) {
            if (see.line(x.getLineId()) && dryerLimits.isOut(x.getLineId(), p.key(), p.read(x))) {
                flagInfo.putIfAbsent("DRYER|" + p.key(), new FlagCount(ReportType.DRYER, p.key(), p.label(), 0));
                flagCounts.computeIfAbsent("DRYER|" + p.key(), k -> new int[1])[0]++;
            }
        }
        List<FlagCount> flags = flagCounts.entrySet().stream()
                .map(e -> { FlagCount f = flagInfo.get(e.getKey()); return new FlagCount(f.type(), f.parameter(), f.label(), e.getValue()[0]); })
                .sorted(Comparator.comparingInt(FlagCount::count).reversed())
                .toList();

        // Today's entry status for every active line of the chosen unit(s).
        List<RiceReport> riceToday = riceIn(unitId, today, today);
        List<DryerReport> dryerToday = dryerIn(unitId, today, today);
        List<LineStatus> status = lines.values().stream()
                .filter(l -> l.isActive() && (unitId == null || unitId.equals(l.getUnitId())) && support.scope().line(l))
                .map(l -> l.getLineType() == ReportType.RICE ? riceStatus(l, riceToday, riceLimits) : dryerStatus(l, dryerToday, dryerLimits))
                .toList();

        Map<Long, String> unitNames = support.unitNames();
        List<ReportSummary> recent = see.partial()
                ? list(null, unitId, start, end, null, false).stream().sorted(Comparator.comparing(ReportSummary::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))).limit(6).toList()
                : Stream.concat(rice.stream().map(r -> summary(r, unitNames)), dryer.stream().map(r -> summary(r, unitNames)))
                .sorted(Comparator.comparing(ReportSummary::updatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(6).toList();

        return new Dashboard(start, end, today, kpis(rice, dryer, see), kpis(riceIn(unitId, prevStart, prevEnd), dryerIn(unitId, prevStart, prevEnd), see),
                status, riceTrend, dryerTrend, flags, recent);
    }

    private List<RiceReport> riceIn(Long unitId, LocalDate from, LocalDate to) {
        Set<Long> own = support.unitIds();
        return riceReports.findByReportDateBetweenOrderByReportDateDescShiftAsc(from, to).stream()
                .filter(r -> own.contains(r.getUnitId()) && (unitId == null || unitId.equals(r.getUnitId()))).toList();
    }

    private List<DryerReport> dryerIn(Long unitId, LocalDate from, LocalDate to) {
        Set<Long> own = support.unitIds();
        return dryerReports.findByReportDateBetweenOrderByReportDateDesc(from, to).stream()
                .filter(r -> own.contains(r.getUnitId()) && (unitId == null || unitId.equals(r.getUnitId()))).toList();
    }

    private static String code(Map<Long, ProcessLine> lines, Long lineId) {
        ProcessLine l = lines.get(lineId);
        return l == null ? "?" : l.getCode();
    }

    private static LineStatus riceStatus(ProcessLine line, List<RiceReport> today, LimitBook limits) {
        int readings = 0, out = 0;
        for (RiceReport r : today) for (RiceReportLine l : r.getLines()) {
            if (!l.getLineId().equals(line.getId())) continue;
            readings += l.getReadings().size();
            for (RiceReading x : l.getReadings()) for (RiceParam p : RiceParam.values()) if (limits.isOut(line.getId(), p.key(), p.read(x))) out++;
        }
        return new LineStatus(line.getId(), line.getCode(), ReportType.RICE, readings, out);
    }

    private static LineStatus dryerStatus(ProcessLine line, List<DryerReport> today, LimitBook limits) {
        int readings = 0, out = 0;
        for (DryerReport r : today) for (DryerReading x : r.getReadings()) {
            if (!x.getLineId().equals(line.getId())) continue;
            readings++;
            for (DryerParam p : DryerParam.values()) if (limits.isOut(line.getId(), p.key(), p.read(x))) out++;
        }
        return new LineStatus(line.getId(), line.getCode(), ReportType.DRYER, readings, out);
    }

    /** Headline figures: plain averages over every reading in the period (yield: over the lines that have one). */
    private Kpis kpis(List<RiceReport> rice, List<DryerReport> dryer, Seen see) {
        if (see.partial()) { // only the user's lines count, and only reports that have some of them
            rice = rice.stream().filter(r -> r.getLines().stream().anyMatch(l -> see.line(l.getLineId()))).toList();
            dryer = dryer.stream().filter(r -> r.getReadings().stream().anyMatch(x -> see.line(x.getLineId()))).toList();
        }
        List<RiceReportLine> riceLines = rice.stream().flatMap(r -> r.getLines().stream()).filter(l -> see.line(l.getLineId())).toList();
        List<RiceReading> riceReadings = riceLines.stream().flatMap(l -> l.getReadings().stream()).toList();
        List<DryerReading> dryerRows = dryer.stream().flatMap(r -> r.getReadings().stream()).filter(x -> see.line(x.getLineId())).toList();
        int submitted = (int) Stream.concat(
                        rice.stream().map(r -> RiceReportService.statusOf(r.getLines().stream().filter(l -> see.line(l.getLineId())).map(RiceReportLine::getState).toList())),
                        dryer.stream().map(r -> RiceReportService.statusOf(r.getLines().stream().filter(l -> see.line(l.getLineId())).map(DryerReportLine::getState).toList())))
                .filter(s -> s == ReportStatus.SUBMITTED).count();
        int out;
        if (see.partial()) {
            LimitBook rl = support.limits(ReportType.RICE), dl = support.limits(ReportType.DRYER);
            out = 0;
            for (RiceReportLine l : riceLines) for (RiceReading x : l.getReadings()) for (RiceParam p : RiceParam.values()) if (rl.isOut(l.getLineId(), p.key(), p.read(x))) out++;
            for (DryerReading x : dryerRows) for (DryerParam p : DryerParam.values()) if (dl.isOut(x.getLineId(), p.key(), p.read(x))) out++;
        } else {
            out = rice.stream().mapToInt(RiceReport::getOutOfLimitCount).sum() + dryer.stream().mapToInt(DryerReport::getOutOfLimitCount).sum();
        }
        return new Kpis(rice.size() + dryer.size(), submitted, riceReadings.size() + dryerRows.size(), out,
                QualityMath.average(riceReadings.stream().map(RiceReading::getFinalBroken).toList()),
                QualityMath.average(riceReadings.stream().map(RiceReading::getMc).toList()),
                QualityMath.average(riceLines.stream().map(RiceReportLine::getYielding).toList()),
                QualityMath.average(dryerRows.stream().map(DryerReading::getBroken).toList()),
                QualityMath.average(dryerRows.stream().map(DryerReading::getMc).toList()),
                dryerRows.size());
    }
}
