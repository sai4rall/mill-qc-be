package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.dto.ActivityDtos.*;
import com.pafpl.qc.dto.Snapshots.UserSnap;
import com.pafpl.qc.dto.UserDtos.UserDto;
import com.pafpl.qc.dto.UserDtos.UserWithPassword;
import com.pafpl.qc.entity.Organization;
import com.pafpl.qc.entity.User;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.OrganizationRepository;
import com.pafpl.qc.repository.UserRepository;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Every account across organizations, for dev admins: switch any account off, reset or delete it, and add platform staff. */
@Service
public class PlatformUserService {

    private final UserRepository users;
    private final OrganizationRepository orgs;
    private final UserAdminService userAdmin;
    private final PasswordEncoder passwordEncoder;
    private final PasswordGeneratorService passwords;
    private final ActivityLog activity;
    private final ScreenAccessService screens;
    private final SessionService sessions;

    public PlatformUserService(UserRepository users, OrganizationRepository orgs, UserAdminService userAdmin, PasswordEncoder passwordEncoder,
                               PasswordGeneratorService passwords, ActivityLog activity, ScreenAccessService screens, SessionService sessions) {
        this.sessions = sessions;
        this.screens = screens;
        this.users = users;
        this.orgs = orgs;
        this.userAdmin = userAdmin;
        this.passwordEncoder = passwordEncoder;
        this.passwords = passwords;
        this.activity = activity;
    }

    @Transactional(readOnly = true)
    public List<PlatformUserDto> list() {
        Map<Long, String> names = orgs.findAll().stream().collect(Collectors.toMap(Organization::getId, Organization::getName));
        return users.findAll().stream()
                .sorted(Comparator.comparing((User u) -> u.getOrgId() == null ? "" : names.getOrDefault(u.getOrgId(), "")).thenComparing(User::getUsername))
                .map(u -> new PlatformUserDto(u.getId(), u.getUsername(), u.getFullName(), u.getRole(), u.isActive(), u.getOrgId(),
                        u.getOrgId() == null ? null : names.get(u.getOrgId()), u.getCreatedAt()))
                .toList();
    }

    /** Adds a support user or another dev admin (no organization). */
    @Transactional
    public UserWithPassword createStaff(CreateStaffRequest request) {
        if (request.role() != Role.SUPPORT && request.role() != Role.DEV_ADMIN) throw new IllegalArgumentException("Choose Support or Dev admin");
        if (users.existsByUsername(request.username())) throw new ConflictException("Username " + request.username() + " is already taken");
        String password = passwords.generate();
        User user = new User();
        user.setUsername(request.username());
        user.setFullName(request.fullName().trim());
        user.setRole(request.role());
        user.setPassword(passwordEncoder.encode(password));
        user.setMustChangePassword(true);
        user.setCreatedAt(LocalDateTime.now());
        users.save(user);
        userAdmin.forgetFailedSignIns(user.getUsername());
        activity.record("CREATE", "USER", user.getId(), null, "Added " + request.role().name().toLowerCase().replace('_', ' ') + " " + user.getUsername(), null, UserSnap.of(user));
        return new UserWithPassword(UserDto.from(user), password);
    }

    /** Switches any account on or off (not your own; an organization keeps one active admin). */
    @Transactional
    public UserDto setActive(Long id, boolean active, UserPrincipal who) {
        User user = find(id);
        if (user.getId().equals(who.getId())) throw new ConflictException("You cannot switch off your own account");
        userAdmin.lockOrg(user.getOrgId());
        if (!active && user.getRole() == Role.ADMIN && user.isActive()) userAdmin.requireAnotherAdmin(user);
        if (!active && user.getRole() == Role.DEV_ADMIN && users.findAll().stream().noneMatch(u -> u.getRole() == Role.DEV_ADMIN && u.isActive() && !u.getId().equals(id)))
            throw new ConflictException("At least one active dev admin is needed");
        UserSnap before = UserSnap.of(user);
        user.setActive(active);
        if (!active) sessions.endAll(user.getId(), SessionService.REVOKED);
        activity.record("UPDATE", "USER", id, user.getOrgId(), (active ? "Switched on " : "Switched off ") + user.getUsername(), before, UserSnap.of(user));
        return UserDto.from(user);
    }

    @Transactional
    public UserWithPassword resetPassword(Long id) {
        return userAdmin.reset(find(id));
    }

    @Transactional
    public void delete(Long id, UserPrincipal who) {
        User user = find(id);
        if (user.getId().equals(who.getId())) throw new ConflictException("You cannot delete your own account");
        userAdmin.lockOrg(user.getOrgId());
        if (user.getRole() == Role.ADMIN && user.isActive()) userAdmin.requireAnotherAdmin(user);
        if (user.getRole() == Role.DEV_ADMIN && user.isActive() && users.findAll().stream().noneMatch(u -> u.getRole() == Role.DEV_ADMIN && u.isActive() && !u.getId().equals(id)))
            throw new ConflictException("At least one active dev admin is needed");
        activity.record("DELETE", "USER", id, user.getOrgId(), "Deleted " + user.getUsername(), UserSnap.of(user), null);
        users.delete(user);
    }

    @Transactional(readOnly = true)
    public com.pafpl.qc.dto.AccessDtos.EffectiveAccess effectiveAccess(Long id) {
        User u = find(id);
        return screens.effective(u.getId(), u.getRole());
    }

    private User find(Long id) {
        return users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
    }
}
