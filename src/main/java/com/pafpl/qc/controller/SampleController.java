package com.pafpl.qc.controller;

import com.pafpl.qc.dto.SampleDtos.*;
import com.pafpl.qc.security.UserPrincipal;
import com.pafpl.qc.service.SampleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/samples")
@Tag(name = "Truck samples", description = "Record a truck's sample and mark it submitted at the lab. Writing needs SAMPLE_COLLECTOR, QC_SUPERVISOR or ADMIN.")
public class SampleController {

    private final SampleService service;

    public SampleController(SampleService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "The day's samples (today by default), newest first")
    public List<SampleDto> list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                @RequestParam(required = false) Long unitId) {
        return service.list(date, unitId);
    }

    @GetMapping("/report")
    @Operation(summary = "Turnaround report: collection to lab, with totals; paged (admins)",
            description = "from/to: plant days (default today); status AT_LAB or WAITING; truck: part of the number; page from 0; size 1-100.")
    public TurnaroundReport report(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                   @RequestParam(required = false) Long unitId,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(required = false) String truck,
                                   @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "25") int size) {
        return service.report(from, to, unitId, status, truck, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Record a truck's sample",
            description = "409 with code SAMPLE_ALREADY_COLLECTED and the earlier samples when the truck was already sampled today; send confirmRepeat=true to record it anyway.")
    public SampleDto collect(@Valid @RequestBody CollectRequest request, @AuthenticationPrincipal UserPrincipal who) {
        return service.collect(request, who);
    }

    @PostMapping("/lab")
    @Operation(summary = "Mark several samples as submitted at the lab together",
            description = "Samples already at the lab are left as they were and listed in alreadyAtLab; an unknown sample fails the whole request (404).")
    public LabSubmitResult submitManyAtLab(@Valid @RequestBody LabSubmitRequest request, @AuthenticationPrincipal UserPrincipal who) {
        return service.submitAtLab(request.ids(), who);
    }

    @PostMapping("/{id}/lab")
    @Operation(summary = "Mark the sample as submitted at the lab")
    public SampleDto submitAtLab(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal who) {
        return service.submitAtLab(id, who);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Remove a sample recorded by mistake", description = "A sample collector: only their own, before the lab. At the lab: admins only.")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal who) {
        service.delete(id, who);
        return ResponseEntity.noContent().build();
    }
}
