package com.pafpl.qc.controller;

import com.pafpl.qc.dto.AccessDtos.*;
import com.pafpl.qc.dto.ActivityDtos.*;
import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.service.ScreenAccessService;
import com.pafpl.qc.dto.OrgDtos.*;
import com.pafpl.qc.dto.UserDtos.UserDto;
import com.pafpl.qc.dto.UserDtos.UserWithPassword;
import com.pafpl.qc.security.UserPrincipal;
import com.pafpl.qc.service.OrganizationService;
import com.pafpl.qc.service.PlatformUserService;
import com.pafpl.qc.service.RollbackService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

import java.time.LocalDate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Organizations, for dev admins only. To manage an organization's admins, users, settings or reports, a dev admin calls
 * the ordinary endpoints with the organization's id in the X-Org-Id header.
 */
@RestController
@RequestMapping("/api/dev")
@Tag(name = "Dev admin", description = "Organizations (dev admins only)")
public class DevAdminController {

    private final OrganizationService orgs;
    private final PlatformUserService people;
    private final RollbackService activity;
    private final ScreenAccessService access;

    public DevAdminController(OrganizationService orgs, PlatformUserService people, RollbackService activity, ScreenAccessService access) {
        this.access = access;
        this.orgs = orgs;
        this.people = people;
        this.activity = activity;
    }

    @GetMapping("/orgs")
    public List<OrgDto> list() { return orgs.list(); }

    @PostMapping("/orgs")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an organization", description = "With its first unit and first admin; the admin's generated password is returned once.")
    public CreatedOrg create(@Valid @RequestBody CreateOrgRequest request) { return orgs.create(request); }

    @PutMapping("/orgs/{id}")
    @Operation(summary = "Rename or switch an organization on/off", description = "A switched-off organization's users cannot sign in.")
    public OrgDto update(@PathVariable Long id, @Valid @RequestBody UpdateOrgRequest request) { return orgs.update(id, request); }

    // ---- Everyone's accounts

    @GetMapping("/users")
    @Operation(summary = "Every account", description = "All organizations' users plus dev admins and support users.")
    public List<PlatformUserDto> users() { return people.list(); }

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a support user or dev admin", description = "The generated password is returned once.")
    public UserWithPassword createStaff(@Valid @RequestBody CreateStaffRequest request) { return people.createStaff(request); }

    @PutMapping("/users/{id}/active")
    @Operation(summary = "Switch any account on or off")
    public UserDto setActive(@PathVariable Long id, @Valid @RequestBody ActiveRequest request, @AuthenticationPrincipal UserPrincipal who) {
        return people.setActive(id, request.active(), who);
    }

    @PostMapping("/users/{id}/reset-password")
    public UserWithPassword resetPassword(@PathVariable Long id) { return people.resetPassword(id); }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUser(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal who) { people.delete(id, who); }

    // ---- Activity

    @GetMapping("/activity")
    @Operation(summary = "Activity of everyone", description = "Newest first; default the last 7 days. Filters are optional.")
    public List<ActivityDto> activity(@RequestParam(required = false) Long orgId, @RequestParam(required = false) String actor,
                                      @RequestParam(required = false) String role, @RequestParam(required = false) String targetType,
                                      @RequestParam(required = false) String action,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam(required = false) Integer limit) {
        return activity.search(orgId, actor, role, targetType, action, from, to, limit);
    }

    @GetMapping("/activity/{id}")
    public ActivityDetail activityDetail(@PathVariable Long id) { return activity.detail(id); }

    @PostMapping("/activity/{id}/rollback")
    @Operation(summary = "Roll a change back", description = "Only the newest change still in effect on a record; the rollback is logged too.")
    public ActivityDto rollBack(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal who) { return activity.rollBack(id, who); }

    // ---- Screen access

    @GetMapping("/access")
    @Operation(summary = "Screen switches", description = "The screens, each role's switches and each user's own switches.")
    public AccessOverview access() { return access.overview(); }

    @PutMapping("/access/roles/{role}")
    @Operation(summary = "Switch a screen on/off for a role", description = "enabled null: back to normal (on).")
    public AccessOverview setForRole(@PathVariable Role role, @Valid @RequestBody RuleRequest request) { return access.setForRole(role, request); }

    @GetMapping("/access/users/{id}")
    @Operation(summary = "What one user can open, and why")
    public EffectiveAccess forUser(@PathVariable Long id) { return people.effectiveAccess(id); }

    @PutMapping("/access/users/{id}")
    @Operation(summary = "Switch a screen on/off for one user", description = "Wins over the role's switch; enabled null: follow the role.")
    public EffectiveAccess setForUser(@PathVariable Long id, @Valid @RequestBody RuleRequest request) { return access.setForUser(id, request); }
}
