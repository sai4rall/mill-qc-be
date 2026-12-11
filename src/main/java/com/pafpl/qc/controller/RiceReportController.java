package com.pafpl.qc.controller;

import com.pafpl.qc.domain.Enums.Shift;
import com.pafpl.qc.dto.ReportDtos.LineChoice;
import com.pafpl.qc.dto.ReportDtos.RiceReportDto;
import com.pafpl.qc.dto.ReportDtos.RiceReportRequest;
import com.pafpl.qc.security.UserPrincipal;
import com.pafpl.qc.service.ExcelExportService;
import com.pafpl.qc.service.RiceReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/rice-reports")
@Tag(name = "Rice analysis", description = "One report per unit, date and shift; timed readings per rice-mill line. Writing needs ADMIN or QC_SUPERVISOR.")
public class RiceReportController {

    private final RiceReportService service;
    private final ExcelExportService excel;

    public RiceReportController(RiceReportService service, ExcelExportService excel) {
        this.service = service;
        this.excel = excel;
    }

    @GetMapping
    @Operation(summary = "The report of a unit, date and shift", description = "204 when nothing has been recorded yet.")
    public ResponseEntity<RiceReportDto> find(@RequestParam Long unitId,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                              @RequestParam Shift shift) {
        return service.find(unitId, date, shift).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/{id}")
    @Operation(summary = "One report with its readings and averages")
    public RiceReportDto get(@PathVariable Long id) {
        return service.get(id);
    }

    @PutMapping
    @Operation(summary = "Save a draft", description = "Creates the report of that unit, date and shift or replaces its contents. 409 once it has been submitted.")
    public RiceReportDto save(@Valid @RequestBody RiceReportRequest request, @AuthenticationPrincipal UserPrincipal who) {
        return service.save(request, who);
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "Submit (locks the report)")
    public RiceReportDto submit(@PathVariable Long id, @Valid @RequestBody(required = false) LineChoice choice, @AuthenticationPrincipal UserPrincipal who) {
        return service.submit(id, choice == null ? null : choice.lineIds(), who);
    }

    @PostMapping("/{id}/reopen")
    @Operation(summary = "Reopen a submitted report (admin)")
    public RiceReportDto reopen(@PathVariable Long id, @Valid @RequestBody(required = false) LineChoice choice, @AuthenticationPrincipal UserPrincipal who) {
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
        RiceReportDto report = service.get(id);
        return Downloads.xlsx(excel.rice(report), "Rice_Analysis_" + report.unitName() + "_" + report.reportDate() + "_" + report.shift());
    }
}
