package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.dto.Snapshots.UserSnap;
import com.pafpl.qc.dto.UserDtos;
import com.pafpl.qc.dto.UserDtos.*;
import com.pafpl.qc.entity.User;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.UserRepository;
import com.pafpl.qc.security.OrgContext;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Accounts of one organization, managed by its admins (or by a dev admin working in it). Passwords are generated,
 * shown once and stored BCrypt-hashed. Every organization keeps at least one active admin.
 */
@Service
public class UserAdminService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final PasswordGeneratorService passwords;
    private final OrgContext org;
    private final ActivityLog activity;
    private final SessionService sessions;
    private final com.pafpl.qc.repository.OrganizationRepository orgs;
    private final com.pafpl.qc.repository.UnitRepository units;
    private final com.pafpl.qc.repository.ProcessLineRepository lines;

    private final com.pafpl.qc.security.LoginAttemptService attempts;

    public UserAdminService(UserRepository users, PasswordEncoder passwordEncoder, PasswordGeneratorService passwords, OrgContext org, ActivityLog activity,
                            SessionService sessions, com.pafpl.qc.repository.OrganizationRepository orgs,
                            com.pafpl.qc.repository.UnitRepository units, com.pafpl.qc.repository.ProcessLineRepository lines,
                            com.pafpl.qc.security.LoginAttemptService attempts) {
        this.attempts = attempts;
        this.units = units;
        this.lines = lines;
        this.sessions = sessions;
        this.orgs = orgs;
        this.activity = activity;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.passwords = passwords;
        this.org = org;
    }

    @Transactional(readOnly = true)
    public List<UserDto> list() {
        return users.findByOrgIdOrderByUsernameAsc(org.orgId()).stream().map(UserDto::from).toList();
    }

    /** Adds an account with a role below the creator's own (admin: QC supervisor, viewer, sample collector; support and dev admin: also admin). */
    @Transactional
    public UserWithPassword create(CreateUserRequest request, UserPrincipal who) {
        requireAssignable(request.role(), who);
        return create(org.orgId(), request);
    }

    /** Creates an account in the given organization (also used when a dev admin sets up a new organization). */
    @Transactional
    public UserWithPassword create(Long orgId, CreateUserRequest request) {
        requireOrgRole(request.role());
        if (users.existsByUsername(request.username())) throw new ConflictException("Username " + request.username() + " is already taken");
        lockOrg(orgId);
        String password = passwords.generate();
        User user = new User();
        user.setOrgId(orgId);
        user.setUsername(request.username());
        user.setFullName(request.fullName().trim());
        user.setRole(request.role());
        user.setPassword(passwordEncoder.encode(password));
        user.setMustChangePassword(true);
        user.setCreatedAt(LocalDateTime.now());
        assign(user, orgId, request);
        users.save(user);
        attempts.forgetAccount(user.getUsername()); // wrong guesses at a name used before (e.g. a deleted account) do not carry over
        activity.record("CREATE", "USER", user.getId(), orgId, "Added " + user.getUsername() + " (" + user.getRole() + ")", null, UserSnap.of(user));
        return new UserWithPassword(UserDto.from(user), password);
    }

    @Transactional
    public UserDto update(Long id, UpdateUserRequest request, UserPrincipal who) {
        User user = find(id);
        boolean self = user.getId().equals(who.getId());
        boolean changesAccess = request.role() != user.getRole() || request.active() != user.isActive();
        if (self && changesAccess) throw new ConflictException("You cannot change your own role or switch off your own account");
        if (!self) requireManageable(user, who, "change");
        if (request.role() != user.getRole()) requireAssignable(request.role(), who);
        lockOrg(user.getOrgId());
        boolean losesAdmin = user.getRole() == Role.ADMIN && user.isActive() && (request.role() != Role.ADMIN || !request.active());
        if (losesAdmin) requireAnotherAdmin(user);
        UserSnap before = UserSnap.of(user);
        user.setFullName(request.fullName().trim());
        user.setRole(request.role());
        user.setActive(request.active());
        assign(user, user.getOrgId(), request);
        if (!user.isActive()) sessions.endAll(user.getId(), SessionService.REVOKED);
        activity.record("UPDATE", "USER", id, user.getOrgId(), describe(before, user), before, UserSnap.of(user));
        return UserDto.from(user);
    }

    /**
     * Removes an account for good. Reports keep the name of whoever recorded or submitted them, so nothing else changes.
     * Nobody can delete their own account, and an organization's last active admin cannot be deleted.
     */
    @Transactional
    public void delete(Long id, UserPrincipal who) {
        User user = find(id);
        if (user.getId().equals(who.getId())) throw new ConflictException("You cannot delete your own account");
        requireManageable(user, who, "delete");
        lockOrg(user.getOrgId());
        if (user.getRole() == Role.ADMIN && user.isActive()) requireAnotherAdmin(user);
        activity.record("DELETE", "USER", id, user.getOrgId(), "Deleted " + user.getUsername(), UserSnap.of(user), null);
        users.delete(user);
    }

    /** Sets a new generated password; the user's existing sessions stop working. */
    @Transactional
    public UserWithPassword resetPassword(Long id, UserPrincipal who) {
        User user = find(id);
        // Only for accounts below your own role; your own password goes through Change password.
        if (user.getId().equals(who.getId())) throw new AccessDeniedException("Use Change password for your own account");
        requireManageable(user, who, "reset the password of");
        return reset(user);
    }

    /** Clears the "too many failed sign-ins" counters of an account that has just been given a new password. */
    public void forgetFailedSignIns(String username) {
        attempts.forgetAccount(username);
    }

    /** Sets a new generated password on any account (also used by dev admins for platform staff). */
    @Transactional
    public UserWithPassword reset(User user) {
        UserSnap before = UserSnap.of(user);
        String password = passwords.generate();
        user.setPassword(passwordEncoder.encode(password));
        user.setPasswordChangedAt(LocalDateTime.now());
        user.setMustChangePassword(true);
        sessions.endAll(user.getId(), SessionService.REVOKED);
        attempts.forgetAccount(user.getUsername()); // a fresh password starts with a clean slate: no "too many attempts" lock
        activity.record("RESET_PASSWORD", "USER", user.getId(), user.getOrgId(), "Reset the password of " + user.getUsername(), before, UserSnap.of(user));
        return new UserWithPassword(UserDto.from(user), password);
    }

    static String describe(UserSnap before, User after) {
        StringBuilder s = new StringBuilder("Changed " + after.getUsername() + ":");
        if (!before.fullName().equals(after.getFullName())) s.append(" name ").append(after.getFullName()).append(';');
        if (before.role() != after.getRole()) s.append(" role ").append(before.role()).append(" → ").append(after.getRole()).append(';');
        if (before.active() != after.isActive()) s.append(after.isActive() ? " switched on;" : " switched off;");
        boolean sameUnit = java.util.Objects.equals(before.unitId(), after.getUnitId());
        boolean sameLines = (before.allLines() == null || before.allLines()) == after.isAllLines()
                && new java.util.HashSet<>(before.lineIds() == null ? List.<Long>of() : before.lineIds()).equals(after.getLineIds());
        if (!sameUnit || !sameLines) s.append(" assigned unit / lines changed;");
        return s.toString().endsWith(":") ? "Saved " + after.getUsername() + " (no change)" : s.substring(0, s.length() - 1);
    }

    /** Locks the organization row, so changes to its admins happen one after another (see {@link #requireAnotherAdmin}). */
    void lockOrg(Long orgId) {
        if (orgId != null) orgs.lockById(orgId);
    }

    /**
     * Place in the hierarchy: dev admin, then support, then admin, then QC supervisor / viewer / sample collector.
     * Everyone manages only the roles below their own.
     */
    static int rank(Role role) {
        return switch (role) {
            case DEV_ADMIN -> 4;
            case SUPPORT -> 3;
            case ADMIN -> 2;
            default -> 1;
        };
    }

    /** {@code who} may change, switch off, reset or delete only accounts below their own role. */
    static void requireManageable(User target, UserPrincipal who, String verb) {
        if (rank(target.getRole()) >= rank(who.getRole()))
            throw new AccessDeniedException(target.getRole() == Role.ADMIN ? "Only support or a dev admin can " + verb + " an admin"
                    : "You can only " + verb + " accounts below your own role");
    }

    /** The roles {@code who} may give: organization roles below their own (admins: QC supervisor, viewer, sample collector). */
    static void requireAssignable(Role role, UserPrincipal who) {
        requireOrgRole(role);
        if (rank(role) >= rank(who.getRole()))
            throw new AccessDeniedException(role == Role.ADMIN ? "Only support or a dev admin can make someone an admin" : "You cannot give a role equal to or above your own");
    }

    /**
     * Sets where the account works. QC supervisors, viewers and sample collectors need one unit of the organization and
     * either the whole unit or at least one of its lines; admins always work across the organization.
     */
    void assign(User user, Long orgId, UserDtos.Assignment a) {
        user.getLineIds().clear();
        if (!UserPrincipal.limitedRole(user.getRole())) {
            user.setUnitId(null);
            user.setAllLines(true);
            return;
        }
        if (a.unitId() == null) throw new IllegalArgumentException("Choose the unit this person works in");
        var unit = units.findById(a.unitId()).filter(u -> u.getOrgId().equals(orgId))
                .orElseThrow(() -> new ResourceNotFoundException("Unit not found: " + a.unitId()));
        user.setUnitId(unit.getId());
        boolean all = a.allLines() == null || a.allLines();
        user.setAllLines(all);
        if (all) return;
        List<Long> picked = a.lineIds() == null ? List.of() : a.lineIds();
        if (picked.isEmpty()) throw new IllegalArgumentException("Choose at least one rice mill or dryer line, or the whole unit");
        for (Long id : new java.util.LinkedHashSet<>(picked)) {
            var line = lines.findById(id).filter(l -> l.getUnitId().equals(unit.getId()))
                    .orElseThrow(() -> new IllegalArgumentException("Line " + id + " is not in unit " + unit.getName()));
            user.getLineIds().add(line.getId());
        }
    }

    /** Call with the organization locked ({@link #lockOrg}). */
    void requireAnotherAdmin(User user) {
        boolean another = users.findByOrgIdOrderByUsernameAsc(user.getOrgId()).stream()
                .anyMatch(u -> u.getRole() == Role.ADMIN && u.isActive() && !u.getId().equals(user.getId()));
        if (!another) throw new ConflictException("Every organization needs at least one active admin. Make someone else an admin first.");
    }

    /** An organization's accounts are admins, QC supervisors, viewers or sample collectors; support and dev admins are platform staff (dev admin's All users page). */
    static void requireOrgRole(Role role) {
        if (role != Role.ADMIN && role != Role.QC_SUPERVISOR && role != Role.VIEWER && role != Role.SAMPLE_COLLECTOR)
            throw new IllegalArgumentException("Choose Admin, QC supervisor, Viewer or Sample collector");
    }

    /** A user of the current organization; anyone else is reported as not found. */
    private User find(Long id) {
        Long orgId = org.orgId();
        return users.findById(id).filter(u -> orgId.equals(u.getOrgId()))
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
    }
}
