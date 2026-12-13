package com.pafpl.qc.dto;

import com.pafpl.qc.entity.TruckSample;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Truck samples: recording a collection and handing it in at the lab. */
public final class SampleDtos {
    private SampleDtos() {}

    /**
     * Record that a sample was taken from a truck. {@code confirmRepeat}: the person has seen that this truck was already
     * sampled today and wants to record this one as well (without it, a repeat is answered with 409 and the earlier ones).
     */
    public record CollectRequest(
            @NotNull(message = "Unit is required") Long unitId,
            @NotBlank(message = "Truck number is required")
            @Size(max = 20, message = "Truck number must be at most 20 characters")
            @Pattern(regexp = Rules.TRUCK, message = Rules.TRUCK_MSG) String truckNumber,
            Boolean confirmRepeat) {}

    /** Several samples handed in at the lab together (at most 100 at a time). */
    public record LabSubmitRequest(
            @NotNull(message = "Choose the samples")
            @Size(min = 1, max = 100, message = "Choose between 1 and 100 samples")
            List<@NotNull(message = "Sample id is required") Long> ids) {}

    /** What a lab hand-in did: the samples marked now, and those someone had already marked (left as they were). */
    public record LabSubmitResult(List<SampleDto> submitted, List<SampleDto> alreadyAtLab) {}

    /** A sample as shown in the list; also the activity-log snapshot. */
    public record SampleDto(Long id, Long orgId, Long unitId, String unitName, LocalDate sampleDate, String truckNumber, String truckKey,
                            int repeatNo, String collectedBy, String collectedByName, LocalDateTime collectedAt,
                            String labSubmittedBy, String labSubmittedByName, LocalDateTime labSubmittedAt, long version) {
        public static SampleDto of(TruckSample s, String unitName) {
            return new SampleDto(s.getId(), s.getOrgId(), s.getUnitId(), unitName, s.getSampleDate(), s.getTruckNumber(), s.getTruckKey(),
                    s.getRepeatNo(), s.getCollectedBy(), s.getCollectedByName(), s.getCollectedAt(),
                    s.getLabSubmittedBy(), s.getLabSubmittedByName(), s.getLabSubmittedAt(), s.getVersion());
        }
    }

    /**
     * One row of the turnaround report: the sample, the minutes from collection to the lab (null while waiting), and for a
     * sample still waiting, how long it has waited so far.
     */
    public record TurnaroundRow(SampleDto sample, Long minutesToLab, Long waitingMinutes) {}

    /** Totals over every sample matching the filters (not just this page). Minutes are null when no sample is at the lab yet. */
    public record TurnaroundSummary(long samples, long atLab, long waiting, Long averageMinutes, Long medianMinutes, Long longestMinutes,
                                    Long shortestMinutes, Long longestWaitingMinutes) {}

    public record TurnaroundReport(List<TurnaroundRow> rows, int page, int size, long totalRows, int totalPages,
                                   java.time.LocalDate from, java.time.LocalDate to, TurnaroundSummary summary) {}

    /** An earlier sample of the same truck the same day (shown in the "already collected" warning). */
    public record EarlierSample(Long id, String truckNumber, String unitName, String collectedBy, String collectedByName, LocalDateTime collectedAt,
                                boolean submittedAtLab) {}
}
