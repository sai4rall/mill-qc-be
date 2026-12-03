package com.pafpl.qc.controller;

import com.pafpl.qc.dto.MasterDtos.*;
import com.pafpl.qc.dto.UserDtos.*;
import com.pafpl.qc.security.UserPrincipal;
import com.pafpl.qc.service.MasterService;
import com.pafpl.qc.service.UserAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Settings (admin)", description = "Users, units, lines, pick-lists and quality limits. ADMIN only.")
public class AdminController {

    private final MasterService masters;
    private final UserAdminService users;

    public AdminController(MasterService masters, UserAdminService users) {
        this.masters = masters;
        this.users = users;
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

    @PostMapping("/lookups")
    @ResponseStatus(HttpStatus.CREATED)
    public LookupDto createLookup(@Valid @RequestBody LookupRequest request) { return masters.saveLookup(null, request); }

    @PutMapping("/lookups/{id}")
    public LookupDto updateLookup(@PathVariable Long id, @Valid @RequestBody LookupRequest request) { return masters.saveLookup(id, request); }

    @PutMapping("/limits")
    @Operation(summary = "Set, change or remove a limit", description = "Both ends blank removes it. Every report of that type is then recounted against the new limits.")
    public List<LimitDto> saveLimit(@Valid @RequestBody LimitRequest request) { return masters.saveLimit(request); }

    @GetMapping("/users")
    public List<UserDto> users() { return users.list(); }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an account", description = "The generated password is returned once.")
    public UserWithPassword createUser(@Valid @RequestBody CreateUserRequest request, @AuthenticationPrincipal UserPrincipal who) { return users.create(request, who); }

    @PutMapping("/users/{id}")
    public UserDto updateUser(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest request, @AuthenticationPrincipal UserPrincipal who) {
        return users.update(id, request, who);
    }

    @DeleteMapping("/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an account", description = "Not your own, and not the organization's last active admin. Reports keep the user's name.")
    public void deleteUser(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal who) { users.delete(id, who); }

    @PostMapping("/users/{id}/reset-password")
    @Operation(summary = "Reset a password", description = "The new generated password is returned once; the user's sessions end.")
    public UserWithPassword resetPassword(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal who) { return users.resetPassword(id, who); }
}
