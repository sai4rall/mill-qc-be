package com.pafpl.qc.controller;

import com.pafpl.qc.dto.MasterDtos.*;
import com.pafpl.qc.service.MasterService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * Lists kept by support for each client organization (the organization comes from X-Org-Id): units and their lines (rice mills, dryer lines), varieties and the
 * sample sources of the rice readings. SUPPORT and DEV_ADMIN; units, lines, varieties and sample sources also the organization's ADMIN (SecurityConfig). Read through GET /api/masters.
 */
@RestController
@RequestMapping("/api/catalog")
@Tag(name = "Catalog (support)", description = "Units, lines, varieties and rice sample sources of an organization. SUPPORT and DEV_ADMIN; all but processes also ADMIN.")
public class CatalogController {

    private final MasterService masters;

    public CatalogController(MasterService masters) {
        this.masters = masters;
    }

    @PostMapping("/units")
    @ResponseStatus(HttpStatus.CREATED)
    public UnitDto createUnit(@Valid @RequestBody UnitRequest request) { return masters.saveUnit(null, request); }

    @PutMapping("/units/{id}")
    public UnitDto updateUnit(@PathVariable Long id, @Valid @RequestBody UnitRequest request) { return masters.saveUnit(id, request); }

    @PostMapping("/lines")
    @ResponseStatus(HttpStatus.CREATED)
    public LineDto createLine(@Valid @RequestBody LineRequest request) { return masters.saveLine(null, request); }

    @PutMapping("/lines/{id}")
    public LineDto updateLine(@PathVariable Long id, @Valid @RequestBody LineRequest request) { return masters.saveLine(id, request); }

    @PostMapping("/varieties")
    @ResponseStatus(HttpStatus.CREATED)
    public LookupDto createVariety(@Valid @RequestBody VarietyRequest request) { return masters.saveVariety(null, request); }

    @PutMapping("/varieties/{id}")
    public LookupDto updateVariety(@PathVariable Long id, @Valid @RequestBody VarietyRequest request) { return masters.saveVariety(id, request); }

    @PostMapping("/processes")
    @ResponseStatus(HttpStatus.CREATED)
    public LookupDto createProcess(@Valid @RequestBody ProcessRequest request) { return masters.saveProcess(null, request); }

    @PutMapping("/processes/{id}")
    public LookupDto updateProcess(@PathVariable Long id, @Valid @RequestBody ProcessRequest request) { return masters.saveProcess(id, request); }

    @PostMapping("/sources")
    @ResponseStatus(HttpStatus.CREATED)
    public SourceDto createSource(@Valid @RequestBody SourceRequest request) { return masters.saveSource(null, request); }

    @PutMapping("/sources/{id}")
    public SourceDto updateSource(@PathVariable Long id, @Valid @RequestBody SourceRequest request) { return masters.saveSource(id, request); }
}
