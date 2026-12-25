package com.pafpl.qc.dto;

import com.pafpl.qc.domain.Enums.LookupKind;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.entity.LookupItem;
import com.pafpl.qc.entity.ParamSource;
import com.pafpl.qc.entity.ProcessLine;
import com.pafpl.qc.entity.QualityLimit;
import com.pafpl.qc.entity.Unit;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;

public final class MasterDtos {
    private MasterDtos() {}

    public record UnitDto(Long id, String name, boolean active) {
        public static UnitDto from(Unit u) { return new UnitDto(u.getId(), u.getName(), u.isActive()); }
    }

    public record LineDto(Long id, Long unitId, String code, ReportType lineType, String processLabel, String defaultVariety,
                          String defectLabel, int sortOrder, boolean active) {
        public static LineDto from(ProcessLine l) {
            return new LineDto(l.getId(), l.getUnitId(), l.getCode(), l.getLineType(), l.getProcessLabel(), l.getDefaultVariety(),
                    l.getDefectLabel(), l.getSortOrder(), l.isActive());
        }
    }

    public record LookupDto(Long id, LookupKind kind, String name, boolean active) {
        public static LookupDto from(LookupItem i) { return new LookupDto(i.getId(), i.getKind(), i.getName(), i.isActive()); }
    }

    public record LimitDto(Long id, ReportType reportType, Long lineId, String parameter, BigDecimal minValue, BigDecimal maxValue) {
        public static LimitDto from(QualityLimit l) {
            return new LimitDto(l.getId(), l.getReportType(), l.getLineId(), l.getParameter(), l.getMinValue(), l.getMaxValue());
        }
    }

    /** Where a rice parameter's sample can be collected from. */
    public record SourceDto(Long id, String parameter, String name, int sortOrder, boolean active) {
        public static SourceDto from(ParamSource s) { return new SourceDto(s.getId(), s.getParameter(), s.getName(), s.getSortOrder(), s.isActive()); }
    }

    /**
     * A reading column: its key in the API, its heading, the merged heading above it (rice), whether it is averaged
     * and whether its sample sources are recorded (rice sections 3 and 4).
     */
    public record ParamDto(String key, String label, String group, boolean averaged, boolean sourced) {}

    /** Everything the screens need to draw the entry grids, in one call. */
    public record Bootstrap(List<UnitDto> units, List<LineDto> lines, List<LookupDto> lookups, List<LimitDto> limits,
                            List<ParamDto> riceParams, List<ParamDto> dryerParams, List<String> riceTimes, List<SourceDto> sources,
                            /** The night shift's standard reading times (riceTimes: the day shift's), in shift order. */
                            List<String> riceNightTimes) {}

    /** An organization's standard rice reading times per shift (Settings); also the activity-log snapshot. */
    public record RiceTimesRequest(
            @NotNull(message = "Day shift times are required") @Size(min = 1, max = 12, message = "Day shift: 1 to 12 times") List<@NotNull @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Times must be HH:mm, 00:00 to 23:59") String> dayTimes,
            @NotNull(message = "Night shift times are required") @Size(min = 1, max = 12, message = "Night shift: 1 to 12 times") List<@NotNull @Pattern(regexp = "^([01]\\d|2[0-3]):[0-5]\\d$", message = "Times must be HH:mm, 00:00 to 23:59") String> nightTimes) {}

    public record UnitRequest(@NotBlank(message = "Name is required") @Size(max = 50, message = "Name must be at most 50 characters") @Pattern(regexp = Rules.LABEL, message = "Name: " + Rules.LABEL_MSG) String name,
                              Boolean active) {}

    public record LineRequest(
            @NotNull(message = "Unit is required") Long unitId,
            @NotBlank(message = "Code is required") @Size(max = 8, message = "Code must be at most 8 characters, e.g. RM-1") @Pattern(regexp = Rules.CODE, message = "Code: " + Rules.CODE_MSG) String code,
            @NotNull(message = "Type is required") ReportType lineType,
            @Size(max = 50, message = "Process must be at most 50 characters") @Pattern(regexp = Rules.LABEL, message = "Process: " + Rules.LABEL_MSG) String processLabel,
            @Size(max = 30, message = "Variety must be at most 30 characters") @Pattern(regexp = Rules.LABEL, message = "Variety: " + Rules.LABEL_MSG) String defaultVariety,
            @Size(max = 20, message = "Defect label must be at most 20 characters") @Pattern(regexp = Rules.LABEL, message = "Defect label: " + Rules.LABEL_MSG) String defectLabel,
            @Min(value = 0, message = "Order cannot be negative") @Max(value = 999, message = "Order must be at most 999") Integer sortOrder, Boolean active) {}

    public record LookupRequest(@NotNull(message = "Kind is required") LookupKind kind,
                                @NotBlank(message = "Name is required") @Size(max = 100, message = "Name must be at most 100 characters") @Pattern(regexp = Rules.LABEL, message = "Name: " + Rules.LABEL_MSG) String name,
                                Boolean active) {}

    /** A variety of the organization (support / dev admin only). */
    /** At most 30 characters: the most a report keeps for a line's variety (ReportDtos), and it fits the entry screens. */
    public record VarietyRequest(@NotBlank(message = "Name is required") @Size(max = 30, message = "Variety must be at most 30 characters") @Pattern(regexp = Rules.LABEL, message = "Name: " + Rules.LABEL_MSG) String name,
                                 Boolean active) {}

    /** A process a line can be set to (support / dev admin only); its type says which list. */
    public record ProcessRequest(@NotNull(message = "Type is required") ReportType lineType,
                                 @NotBlank(message = "Name is required") @Size(max = 50, message = "Process must be at most 50 characters") @Pattern(regexp = Rules.LABEL, message = "Process: " + Rules.LABEL_MSG) String name,
                                 Boolean active) {}

    /** A sample source of a rice parameter (support / dev admin only). */
    public record SourceRequest(@NotBlank(message = "Parameter is required") @Pattern(regexp = Rules.PARAM, message = "Unknown parameter") String parameter,
                                @NotBlank(message = "Name is required") @Size(max = 50, message = "Name must be at most 50 characters") @Pattern(regexp = Rules.LABEL, message = "Name: " + Rules.LABEL_MSG) String name,
                                @Min(value = 0, message = "Order cannot be negative") @Max(value = 999, message = "Order must be at most 999") Integer sortOrder,
                                Boolean active) {}

    /** Sets the range for a parameter (for one line, or for all lines when lineId is null). Both ends blank removes it. */
    public record LimitRequest(
            @NotNull(message = "Report type is required") ReportType reportType,
            Long lineId,
            @NotBlank(message = "Parameter is required") @Pattern(regexp = Rules.PARAM, message = "Unknown parameter") String parameter,
            @DecimalMin(value = "0", message = "Minimum cannot be negative") @DecimalMax(value = "999.99", message = "Minimum must be at most 999.99") @Digits(integer = 5, fraction = 2, message = "Minimum can have at most 2 decimals") BigDecimal minValue,
            @DecimalMin(value = "0", message = "Maximum cannot be negative") @DecimalMax(value = "999.99", message = "Maximum must be at most 999.99") @Digits(integer = 5, fraction = 2, message = "Maximum can have at most 2 decimals") BigDecimal maxValue) {}
}
