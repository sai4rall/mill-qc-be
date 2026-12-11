package com.pafpl.qc.controller;

import com.pafpl.qc.dto.ReportDtos.DryerReportDto;
import com.pafpl.qc.dto.ReportDtos.LineChoice;
import com.pafpl.qc.dto.ReportDtos.DryerReportRequest;
import com.pafpl.qc.security.UserPrincipal;
import com.pafpl.qc.service.DryerReportService;
import com.pafpl.qc.service.ExcelExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/dryer-reports")
@Tag(name = "Paddy dryer (paraboil) analysis", description = "One report per unit and date; batch rows per dryer line. Writing needs ADMIN or QC_SUPERVISOR.")
public class DryerReportController {

    private final DryerReportService service;
    private final ExcelExportService excel;

    public DryerReportController(DryerReportService service, ExcelExportService excel) {
        this.service = service;
        this.excel = excel;
    }

    @GetMapping
    @Operation(summary = "The report of a unit and date", description = "204 when nothing has been recorded yet.")
    public ResponseEntity<DryerReportDto> find(@RequestParam Long unitId,
                                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.find(unitId, date).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/{id}")
    @Operation(summary = "One report with its rows and averages")
    public DryerReportDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PutMapping
    @Operation(summary = "Save a draft", description = "Creates the report of that unit and date or replaces its rows. 409 once it has been submitted.")
    public DryerReportDto save(@Valid @RequestBody DryerReportRequest request, @AuthenticationPrincipal UserPrincipal who) {
        return service.save(request, who);
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "Submit (locks the report)")
    public DryerReportDto submit(@PathVariable Long id, @Valid @RequestBody(required = false) LineChoice choice, @AuthenticationPrincipal UserPrincipal who) {
        return service.submit(id, choice == null ? null : choice.lineIds(), who);
    }

    @PostMapping("/{id}/reopen")
    @Operation(summary = "Reopen a submitted report (admin)")
    public DryerReportDto reopen(@PathVariable Long id, @Valid @RequestBody(required = false) LineChoice choice, @AuthenticationPrincipal UserPrincipal who) {
        return service.reopen(id, choice == null ? null : choice.lineIds(), who);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a report", description = "Drafts: ADMIN or QC_SUPERVISOR. Submitted: ADMIN only.")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal who) {
        service.delete(id, who);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/export.xlsx")
    @Operation(summary = "Download as Excel, laid out like the plant's sheet")
    public ResponseEntity<byte[]> export(@PathVariable Long id) {
        DryerReportDto report = service.get(id);
        return Downloads.xlsx(excel.dryer(report), "Paddy_Dryer_Analysis_" + report.unitName() + "_" + report.reportDate());
    }
}
