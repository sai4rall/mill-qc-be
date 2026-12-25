package com.pafpl.qc.controller;

import com.pafpl.qc.domain.Enums.ReportStatus;
import com.pafpl.qc.domain.Enums.ReportType;
import com.pafpl.qc.domain.Enums.Shift;
import com.pafpl.qc.dto.MasterDtos.Bootstrap;
import com.pafpl.qc.dto.ReportDtos.Dashboard;
import com.pafpl.qc.dto.ReportDtos.ReportSummary;
import com.pafpl.qc.service.MasterService;
import com.pafpl.qc.service.PeopleService;
import com.pafpl.qc.service.ReportQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
@Tag(name = "Reports and dashboard", description = "Read-only views for every signed-in user.")
public class QueryController {

    private final ReportQueryService queries;
    private final MasterService masters;
    private final PeopleService people;

    public QueryController(ReportQueryService queries, MasterService masters, PeopleService people) {
        this.queries = queries;
        this.masters = masters;
        this.people = people;
    }

    @GetMapping("/masters/people")
    @Operation(summary = "Operators and supervisors of a unit", description = "Full names of the active operator (QC) and supervisor (viewer) accounts working in the unit or the whole organization, for the paraboil batches.")
    public PeopleService.People people(@RequestParam Long unitId) {
        return people.of(unitId);
    }

    @GetMapping("/masters")
    @Operation(summary = "Units, lines, pick-lists, limits and the reading columns of both sheets")
    public Bootstrap masters() {
        return masters.bootstrap();
    }

    @GetMapping("/reports")
    @Operation(summary = "All quality reports", description = "Newest first. Default period: the last 30 days (at most one year per request).")
    public List<ReportSummary> reports(@RequestParam(required = false) ReportType type,
                                       @RequestParam(required = false) Long unitId,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                       @RequestParam(required = false) ReportStatus status,
                                       @RequestParam(defaultValue = "false") boolean flagged,
                                       @RequestParam(required = false) Shift shift,
                                       @RequestParam(required = false) Long lineId) {
        return queries.list(type, unitId, from, to, status, flagged, shift, lineId);
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Dashboard figures and trends", description = "Default period: the last 14 days, compared with the 14 days before.")
    public Dashboard dashboard(@RequestParam(required = false) Long unitId,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return queries.dashboard(unitId, from, to);
    }
}
