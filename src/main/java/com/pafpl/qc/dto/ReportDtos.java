package com.pafpl.qc.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.pafpl.qc.domain.Enums.ReportStatus;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.Enums.Shift;
import com.pafpl.qc.validation.NotFutureDate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Request and response shapes of the two quality reports. Readings travel as {parameterKey: value} maps. */
public final class ReportDtos {
    private ReportDtos() {}

    private static final String TIME = "^([01]\\d|2[0-3]):[0-5]\\d$";

    public record Audit(String createdBy, LocalDateTime createdAt, String updatedBy, LocalDateTime updatedAt,
                        String submittedBy, LocalDateTime submittedAt) {}

    /** The state of one line in a report: each line is submitted and reopened on its own. */
    public record LineStateDto(ReportStatus status, String submittedBy, LocalDateTime submittedAt, String updatedBy, LocalDateTime updatedAt) {}

    /** Which lines to submit or reopen; no body or no ids: every line of the report you can see. */
    public record LineChoice(@Size(max = 50, message = "Too many lines") List<@NotNull Long> lineIds) {}

    // ------------------------------------------------------------------ Rice analysis

    /**
     * {@code sources}: for each parameter whose sample was NOT mixed, the sources it was collected from.
     * A parameter left out was mixed (all sources).
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record RiceReadingDto(@NotNull(message = "Time is required") @Pattern(regexp = TIME, message = "Time must be HH:mm") String time,
                                 Map<String, BigDecimal> values,
                                 @Size(max = 20, message = "Too many source choices") Map<String, @Size(max = 30, message = "Too many sources") List<@NotNull @Size(min = 1, max = 50, message = "Source name must be 1 to 50 characters") @Pattern(regexp = Rules.LABEL, message = "Source: " + Rules.LABEL_MSG) String>> sources) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RiceLineDto(@NotNull(message = "Line is required") Long lineId, String lineCode,
                              @Size(max = 30, message = "Variety must be at most 30 characters") @Pattern(regexp = Rules.LABEL, message = "Variety: " + Rules.LABEL_MSG) String varietyLabel,
                              BigDecimal yielding,
                              @Valid List<RiceReadingDto> readings,
                              Map<String, BigDecimal> averages,
                              /** The line's version as the screen loaded it (null: the line had nothing yet); a stale save is refused with 409. */
                              Long version,
                              /** Answers only. */
                              LineStateDto state) {
        public RiceLineDto(Long lineId, String lineCode, String varietyLabel, BigDecimal yielding, List<RiceReadingDto> readings, Map<String, BigDecimal> averages) {
            this(lineId, lineCode, varietyLabel, yielding, readings, averages, null, null);
        }
    }

    public record RiceReportRequest(@NotNull(message = "Unit is required") Long unitId,
                                    @NotNull(message = "Date is required") @NotFutureDate(message = "Date cannot be in the future") LocalDate reportDate,
                                    @NotNull(message = "Shift is required") Shift shift,
                                    /** Only the lines being saved; lines left out stay as they are. A line with nothing in it is cleared. */
                                    @Valid List<RiceLineDto> lines,
                                    /** The report's version the screen loaded (null: no report yet); used to notice a report deleted meanwhile. */
                                    Long version,
                                    /** Standard reading times left out of this report (null: unchanged; empty: none left out). */
                                    @Size(max = 12, message = "At most 12 times can be left out") List<@NotNull @Pattern(regexp = TIME, message = "Time must be HH:mm") String> skippedTimes) {}

    public record RiceReportDto(Long id, Long unitId, String unitName, LocalDate reportDate, Shift shift, ReportStatus status,
                                int outOfLimitCount, Audit audit, List<RiceLineDto> lines, Long version,
                                /** Standard reading times left out of this report. */
                                List<String> skippedTimes,
                                /** Average of each column over every reading of every rice mill shown (blank cells ignored). */
                                Map<String, BigDecimal> millAverages,
                                /** Average yielding of the rice mills shown that have one. */
                                BigDecimal millYielding) {}

    // ------------------------------------------------------------------ Paddy dryer (paraboil) analysis

    public record DryerRowDto(Integer serialNo,
                              @Pattern(regexp = TIME, message = "Time must be HH:mm") String time,
                              @Size(max = 30, message = "Variety must be at most 30 characters") @Pattern(regexp = Rules.LABEL, message = "Variety: " + Rules.LABEL_MSG) String variety,
                              @Size(max = 20, message = "Batch no. must be at most 20 characters") @Pattern(regexp = Rules.NUMBERING, message = "Batch no.: " + Rules.NUMBERING_MSG) String batchNo,
                              @Size(max = 20, message = "Dryers no. must be at most 20 characters") @Pattern(regexp = Rules.NUMBERING, message = "Dryers no.: " + Rules.NUMBERING_MSG) String dryersNo,
                              @Size(max = 20, message = "Silo no. must be at most 20 characters") @Pattern(regexp = Rules.NUMBERING, message = "Silo no.: " + Rules.NUMBERING_MSG) String siloNo,
                              @Size(max = 100, message = "Operator must be at most 100 characters") @Pattern(regexp = Rules.LABEL, message = "Operator: " + Rules.LABEL_MSG) String operator,
                              @Size(max = 100, message = "QC supervisor must be at most 100 characters") @Pattern(regexp = Rules.LABEL, message = "QC supervisor: " + Rules.LABEL_MSG) String qcSupervisor,
                              @Size(max = 200, message = "Remarks must be at most 200 characters") @Pattern(regexp = Rules.FREE_TEXT, message = Rules.FREE_TEXT_MSG) String remarks,
                              Map<String, BigDecimal> values) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DryerSectionDto(@NotNull(message = "Line is required") Long lineId, String lineCode, String processLabel,
                                  String defectLabel, @Valid List<DryerRowDto> rows, Map<String, BigDecimal> averages,
                                  /** As on a rice line: the version the screen loaded, and (answers only) the line's state. */
                                  Long version, LineStateDto state) {
        public DryerSectionDto(Long lineId, String lineCode, String processLabel, String defectLabel, List<DryerRowDto> rows, Map<String, BigDecimal> averages) {
            this(lineId, lineCode, processLabel, defectLabel, rows, averages, null, null);
        }
    }

    public record DryerReportRequest(@NotNull(message = "Unit is required") Long unitId,
                                     @NotNull(message = "Date is required") @NotFutureDate(message = "Date cannot be in the future") LocalDate reportDate,
                                     /** Only the lines being saved; lines left out stay as they are. A line with no rows is cleared. */
                                     @Valid List<DryerSectionDto> sections,
                                     /** The report's version the screen loaded (null: no report yet); used to notice a report deleted meanwhile. */
                                     Long version) {}

    public record DryerReportDto(Long id, Long unitId, String unitName, LocalDate reportDate, ReportStatus status,
                                 int outOfLimitCount, Audit audit, List<DryerSectionDto> sections, Long version,
                                 /** Average of each averaged column over every batch of every dryer line shown (blank cells ignored). */
                                 Map<String, BigDecimal> lineAverages) {}

    // ------------------------------------------------------------------ Lists and dashboard

    /** One row of the Reports page (either kind of report). */
    public record ReportSummary(ReportType type, Long id, Long unitId, String unitName, LocalDate reportDate, Shift shift,
                                ReportStatus status, int lineCount, int readingCount, int outOfLimitCount,
                                String updatedBy, LocalDateTime updatedAt, String submittedBy, LocalDateTime submittedAt) {}

    public record TrendPoint(LocalDate date, String lineCode, Map<String, BigDecimal> values) {}

    public record LineStatus(Long lineId, String lineCode, ReportType type, int readingsToday, int outOfLimitToday) {}

    public record FlagCount(ReportType type, String parameter, String label, int count) {}

    public record Kpis(int reports, int submitted, int readings, int outOfLimit, BigDecimal riceFinalBroken, BigDecimal riceMc,
                       BigDecimal riceYield, BigDecimal dryerBroken, BigDecimal dryerMc, int dryerBatches) {}

    public record Dashboard(LocalDate from, LocalDate to, LocalDate today, Kpis kpis, Kpis previous, List<LineStatus> lines,
                            List<TrendPoint> riceTrend, List<TrendPoint> dryerTrend, List<FlagCount> flags,
                            List<ReportSummary> recent) {}
}
