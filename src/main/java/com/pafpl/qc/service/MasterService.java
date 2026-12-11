package com.pafpl.qc.service;

import com.pafpl.qc.domain.DryerParam;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.RiceParam;
import com.pafpl.qc.dto.MasterDtos.*;
import com.pafpl.qc.dto.Snapshots.*;
import com.pafpl.qc.domain.Enums.LookupKind;
import com.pafpl.qc.entity.LookupItem;
import com.pafpl.qc.entity.ParamSource;
import com.pafpl.qc.entity.ProcessLine;
import com.pafpl.qc.entity.QualityLimit;
import com.pafpl.qc.entity.Unit;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Units, lines, pick-lists and quality limits: read by every screen, changed by admins in Settings. */
@Service
public class MasterService {

    /** The reading times of the rice sheet. Other times can still be recorded. */
    static final List<String> RICE_TIMES = List.of("09:00", "12:00", "15:00", "18:00");

    private final UnitRepository units;
    private final ProcessLineRepository lines;
    private final LookupItemRepository lookups;
    private final QualityLimitRepository limits;
    private final ParamSourceRepository sources;
    private final RiceReportService riceReports;
    private final DryerReportService dryerReports;
    private final ReportSupport support;
    private final ActivityLog activity;

    public MasterService(UnitRepository units, ProcessLineRepository lines, LookupItemRepository lookups, QualityLimitRepository limits,
                         ParamSourceRepository sources, RiceReportService riceReports, DryerReportService dryerReports, ReportSupport support, ActivityLog activity) {
        this.sources = sources;
        this.support = support;
        this.activity = activity;
        this.units = units;
        this.lines = lines;
        this.lookups = lookups;
        this.limits = limits;
        this.riceReports = riceReports;
        this.dryerReports = dryerReports;
    }

    @Transactional(readOnly = true)
    public Bootstrap bootstrap() {
        Long orgId = support.orgId();
        com.pafpl.qc.security.AccessScope scope = support.scope(); // a user limited to a unit / lines sees only those
        return new Bootstrap(
                units.findByOrgIdOrderByNameAsc(orgId).stream().filter(u -> scope.unit(u.getId())).map(UnitDto::from).toList(),
                support.linesById().values().stream().filter(scope::line).map(LineDto::from).toList(),
                lookups.findByOrgIdOrderByKindAscNameAsc(orgId).stream().map(LookupDto::from).toList(),
                limits.findByOrgId(orgId).stream().map(LimitDto::from).toList(),
                Arrays.stream(RiceParam.values()).map(p -> new ParamDto(p.key(), p.label(), p.group(), true, p.sourced())).toList(),
                Arrays.stream(DryerParam.values()).map(p -> new ParamDto(p.key(), p.label(), null, p.averaged(), false)).toList(),
                RICE_TIMES,
                sources.findByOrgIdOrderByParameterAscSortOrderAscNameAsc(orgId).stream().map(SourceDto::from).toList());
    }

    // ---- Units (support / dev admin, from Varieties and sources → Units and lines)

    @Transactional
    public UnitDto saveUnit(Long id, UnitRequest request) {
        String name = request.name().trim();
        Long orgId = support.orgId();
        Unit unit = id == null ? new Unit() : support.unit(id);
        UnitSnap before = id == null ? null : UnitSnap.of(unit);
        if (!name.equalsIgnoreCase(unit.getName()) && units.existsByOrgIdAndNameIgnoreCase(orgId, name)) throw new ConflictException("A unit named " + name + " already exists");
        unit.setOrgId(orgId);
        unit.setName(name);
        if (request.active() != null) unit.setActive(request.active());
        units.save(unit);
        activity.record(id == null ? "CREATE" : "UPDATE", "UNIT", unit.getId(), orgId, (id == null ? "Added unit " : "Changed unit ") + unit.getName(), before, UnitSnap.of(unit));
        return UnitDto.from(unit);
    }

    // ---- Lines

    @Transactional
    public LineDto saveLine(Long id, LineRequest request) {
        support.unit(request.unitId());
        String code = request.code().trim().toUpperCase();
        ProcessLine line = id == null ? new ProcessLine() : lines.findById(id).filter(l -> support.unitIds().contains(l.getUnitId()))
                .orElseThrow(() -> new ResourceNotFoundException("Line not found: " + id));
        LineSnap before = id == null ? null : LineSnap.of(line);
        boolean sameKey = code.equalsIgnoreCase(line.getCode()) && request.unitId().equals(line.getUnitId());
        if (!sameKey && lines.existsByUnitIdAndCodeIgnoreCase(request.unitId(), code)) throw new ConflictException("Line " + code + " already exists in this unit");
        if (id != null && line.getLineType() != request.lineType()) {
            throw new ConflictException("A line's type cannot be changed, because its past readings depend on it. Add a new line instead.");
        }
        line.setUnitId(request.unitId());
        line.setCode(code);
        line.setLineType(request.lineType());
        line.setProcessLabel(ReportSupport.clean(request.processLabel()));
        line.setDefaultVariety(ReportSupport.clean(request.defaultVariety()));
        line.setDefectLabel(request.lineType() == ReportType.DRYER ? ReportSupport.clean(request.defectLabel()) : null);
        if (request.sortOrder() != null) line.setSortOrder(request.sortOrder());
        if (request.active() != null) line.setActive(request.active());
        lines.save(line);
        activity.record(id == null ? "CREATE" : "UPDATE", "LINE", line.getId(), support.orgId(), (id == null ? "Added line " : "Changed line ") + line.getCode(), before, LineSnap.of(line));
        return LineDto.from(line);
    }

    // ---- Pick-lists

    /** Operators and QC supervisors, from the admin's Settings. Varieties are kept by support ({@link #saveVariety}). */
    @Transactional
    public LookupDto saveLookup(Long id, LookupRequest request) {
        if (request.kind() == LookupKind.VARIETY) throw new IllegalArgumentException("Varieties are managed by support. Ask your support contact to add or switch one off.");
        if (id != null && lookups.findById(id).filter(i -> i.getKind() == LookupKind.VARIETY).isPresent()) {
            throw new IllegalArgumentException("Varieties are managed by support. Ask your support contact to add or switch one off.");
        }
        return writeLookup(id, request);
    }

    /** Adds a variety, renames it or switches it on/off for the current organization (support / dev admin). */
    @Transactional
    public LookupDto saveVariety(Long id, VarietyRequest request) {
        if (id != null && lookups.findById(id).filter(i -> i.getKind() != LookupKind.VARIETY).isPresent()) throw new ResourceNotFoundException("Variety not found: " + id);
        return writeLookup(id, new LookupRequest(LookupKind.VARIETY, request.name(), request.active()));
    }

    private LookupDto writeLookup(Long id, LookupRequest request) {
        String name = ReportSupport.clean(request.name()).toUpperCase();
        Long orgId = support.orgId();
        LookupItem item = id == null ? new LookupItem() : lookups.findById(id).filter(i -> i.getOrgId().equals(orgId))
                .orElseThrow(() -> new ResourceNotFoundException("Item not found: " + id));
        LookupSnap before = id == null ? null : LookupSnap.of(item);
        boolean sameKey = name.equalsIgnoreCase(item.getName()) && request.kind() == item.getKind();
        if (!sameKey && lookups.existsByOrgIdAndKindAndNameIgnoreCase(orgId, request.kind(), name)) throw new ConflictException(name + " is already in the list");
        item.setOrgId(orgId);
        item.setKind(request.kind());
        item.setName(name);
        if (request.active() != null) item.setActive(request.active());
        lookups.save(item);
        activity.record(id == null ? "CREATE" : "UPDATE", "LOOKUP", item.getId(), orgId, (id == null ? "Added " : "Changed ") + item.getKind().name().toLowerCase() + " " + item.getName(), before, LookupSnap.of(item));
        return LookupDto.from(item);
    }

    // ---- Sample sources of rice parameters

    /** Adds, renames, reorders or switches on/off a sample source of a rice parameter (support / dev admin). */
    @Transactional
    public SourceDto saveSource(Long id, SourceRequest request) {
        RiceParam param = RiceParam.byKey(request.parameter()).filter(RiceParam::sourced)
                .orElseThrow(() -> new IllegalArgumentException("Sources can only be kept for the broken rice, silky, final and rejection readings"));
        String name = ReportSupport.clean(request.name()).toUpperCase();
        Long orgId = support.orgId();
        ParamSource source = id == null ? new ParamSource() : sources.findById(id).filter(x -> x.getOrgId().equals(orgId))
                .orElseThrow(() -> new ResourceNotFoundException("Source not found: " + id));
        if (id != null && !source.getParameter().equals(param.key())) throw new IllegalArgumentException("A source cannot be moved to another reading. Add a new one instead.");
        SourceSnap before = id == null ? null : SourceSnap.of(source);
        if (!name.equalsIgnoreCase(source.getName()) && sources.existsByOrgIdAndParameterAndNameIgnoreCase(orgId, param.key(), name)) {
            throw new ConflictException(name + " is already a source of " + param.label());
        }
        if (id != null && !name.equalsIgnoreCase(source.getName())) {
            throw new IllegalArgumentException("A source cannot be renamed, because past readings name it. Switch it off and add a new one instead.");
        }
        source.setOrgId(orgId);
        source.setParameter(param.key());
        source.setName(name);
        if (request.sortOrder() != null) source.setSortOrder(request.sortOrder());
        if (request.active() != null) source.setActive(request.active());
        sources.save(source);
        String what = id == null ? "Added source " : before.active() != source.isActive() ? (source.isActive() ? "Switched on source " : "Switched off source ") : "Changed source ";
        activity.record(id == null ? "CREATE" : "UPDATE", "SOURCE", source.getId(), orgId, what + source.getName() + " of " + param.label(), before, SourceSnap.of(source));
        return SourceDto.from(source);
    }

    // ---- Limits

    /**
     * Sets, changes or (with both ends blank) removes the range of one parameter, then recounts the out-of-limit
     * figure of every report of that type so lists and the dashboard match the new limits.
     */
    /** A stable id for "this parameter's limit on this line (or all lines) in this organization", for the activity log. */
    public static long limitKey(Long orgId, ReportType type, Long lineId, String parameter) {
        int index = type == ReportType.RICE ? RiceParam.byKey(parameter).map(Enum::ordinal).orElse(99) : 50 + DryerParam.byKey(parameter).map(Enum::ordinal).orElse(49);
        return orgId * 1_000_000_000L + (lineId == null ? 0 : lineId) * 1_000 + index;
    }

    @Transactional
    public List<LimitDto> saveLimit(LimitRequest request) {
        boolean known = request.reportType() == ReportType.RICE ? RiceParam.byKey(request.parameter()).isPresent()
                : DryerParam.byKey(request.parameter()).isPresent();
        if (!known) throw new IllegalArgumentException("Unknown parameter: " + request.parameter());
        if (request.lineId() != null) {
            ProcessLine line = support.linesById().get(request.lineId());
            if (line == null) throw new ResourceNotFoundException("Line not found: " + request.lineId());
            if (line.getLineType() != request.reportType()) throw new IllegalArgumentException(line.getCode() + " is not a " + request.reportType().name().toLowerCase() + " line");
        }
        if (request.minValue() != null && request.maxValue() != null && request.minValue().compareTo(request.maxValue()) > 0) {
            throw new IllegalArgumentException("Minimum cannot be more than maximum");
        }
        Long orgId = support.orgId();
        QualityLimit limit = limits.findByOrgIdAndReportType(orgId, request.reportType()).stream()
                .filter(l -> Objects.equals(l.getLineId(), request.lineId()) && l.getParameter().equals(request.parameter()))
                .findFirst().orElse(null);
        LimitSnap before = new LimitSnap(orgId, request.reportType(), request.lineId(), request.parameter(),
                limit == null ? null : limit.getMinValue(), limit == null ? null : limit.getMaxValue());
        LimitSnap after = new LimitSnap(orgId, request.reportType(), request.lineId(), request.parameter(), request.minValue(), request.maxValue());
        String where = request.lineId() == null ? "all lines" : Optional.ofNullable(support.linesById().get(request.lineId())).map(ProcessLine::getCode).orElse("a line");
        activity.record("UPDATE", "LIMIT", limitKey(orgId, request.reportType(), request.lineId(), request.parameter()), orgId,
                "Changed the " + request.reportType().name().toLowerCase() + " limit " + request.parameter() + " for " + where, before, after);
        if (request.minValue() == null && request.maxValue() == null) {
            if (limit != null) limits.delete(limit);
        } else {
            if (limit == null) {
                limit = new QualityLimit();
                limit.setOrgId(orgId);
                limit.setReportType(request.reportType());
                limit.setLineId(request.lineId());
                limit.setParameter(request.parameter());
            }
            limit.setMinValue(request.minValue());
            limit.setMaxValue(request.maxValue());
            limits.save(limit);
        }
        limits.flush();
        if (request.reportType() == ReportType.RICE) riceReports.recountAll(); else dryerReports.recountAll();
        return limits.findByOrgId(orgId).stream().map(LimitDto::from).toList();
    }
}
