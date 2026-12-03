package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.domain.Screen;
import com.pafpl.qc.dto.AccessDtos.*;
import com.pafpl.qc.entity.ScreenRule;
import com.pafpl.qc.entity.User;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.ScreenRuleRepository;
import com.pafpl.qc.repository.UserRepository;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Which screens each user may open. Normally every screen a role can use is on; a dev admin can switch a screen off
 * (or back on) for a whole role or for one user, and a user's own switch wins over the role's. Dev admins are never
 * restricted, so nobody can lock the dev admins out.
 */
@Service
public class ScreenAccessService {

    private final ScreenRuleRepository rules;
    private final UserRepository users;
    private final ActivityLog activity;

    public ScreenAccessService(ScreenRuleRepository rules, UserRepository users, ActivityLog activity) {
        this.rules = rules;
        this.users = users;
        this.activity = activity;
    }

    public static String roleSubject(Role role) { return "ROLE:" + role.name(); }
    public static String userSubject(Long id) { return "USER:" + id; }

    /** The screens this user may open (dev admins: all of them). */
    @Transactional(readOnly = true)
    public Set<Screen> allowed(Long userId, Role role) {
        return effective(userId, role).screens().entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey)
                .collect(() -> EnumSet.noneOf(Screen.class), Set::add, Set::addAll);
    }

    @Transactional(readOnly = true)
    public EffectiveAccess effective(Long userId, Role role) {
        Map<Screen, Boolean> on = new EnumMap<>(Screen.class);
        Map<Screen, String> source = new EnumMap<>(Screen.class);
        Map<String, Boolean> found = new HashMap<>();
        if (role != Role.DEV_ADMIN) {
            for (ScreenRule r : rules.findBySubjectIn(List.of(roleSubject(role), userSubject(userId)))) found.put(r.getSubject() + "|" + r.getScreen(), r.isEnabled());
        }
        for (Screen s : Screen.values()) {
            if (role == Role.DEV_ADMIN) { on.put(s, true); source.put(s, "DEV_ADMIN"); continue; }
            if (!s.roles().contains(role)) { on.put(s, false); source.put(s, "NOT_FOR_ROLE"); continue; }
            Boolean user = found.get(userSubject(userId) + "|" + s), byRole = found.get(roleSubject(role) + "|" + s);
            if (user != null) { on.put(s, user); source.put(s, "USER_RULE"); }
            else if (byRole != null) { on.put(s, byRole); source.put(s, "ROLE_RULE"); }
            else { on.put(s, true); source.put(s, "ROLE_DEFAULT"); }
        }
        return new EffectiveAccess(userId, role, on, source);
    }

    @Transactional(readOnly = true)
    public AccessOverview overview() {
        Map<Role, Map<Screen, Boolean>> byRole = new EnumMap<>(Role.class);
        Map<Long, Map<Screen, Boolean>> byUser = new TreeMap<>();
        for (ScreenRule r : rules.findAll()) {
            String[] parts = r.getSubject().split(":", 2);
            if (parts[0].equals("ROLE")) byRole.computeIfAbsent(Role.valueOf(parts[1]), k -> new EnumMap<>(Screen.class)).put(r.getScreen(), r.isEnabled());
            else byUser.computeIfAbsent(Long.valueOf(parts[1]), k -> new EnumMap<>(Screen.class)).put(r.getScreen(), r.isEnabled());
        }
        List<ScreenInfo> screens = Arrays.stream(Screen.values()).map(s -> new ScreenInfo(s, s.label(), s.roles())).toList();
        return new AccessOverview(screens, byRole, byUser);
    }

    @Transactional
    public AccessOverview setForRole(Role role, RuleRequest request) {
        if (role == Role.DEV_ADMIN) throw new IllegalArgumentException("Dev admins always have every screen");
        if (!request.screen().roles().contains(role)) throw new IllegalArgumentException(request.screen().label() + " is not a " + role.name() + " screen");
        set(roleSubject(role), request.screen(), request.enabled(), "role " + role.name());
        return overview();
    }

    @Transactional
    public EffectiveAccess setForUser(Long userId, RuleRequest request) {
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
        if (user.getRole() == Role.DEV_ADMIN) throw new IllegalArgumentException("Dev admins always have every screen");
        if (!request.screen().roles().contains(user.getRole())) throw new IllegalArgumentException(request.screen().label() + " is not a " + user.getRole().name() + " screen");
        set(userSubject(userId), request.screen(), request.enabled(), user.getUsername());
        return effective(userId, user.getRole());
    }

    /** Rollback: puts a switch back as it was (null: no switch). */
    @Transactional
    public RuleSnap restore(RuleSnap snap) {
        RuleSnap now = snapshot(snap.subject(), snap.screen());
        write(snap.subject(), snap.screen(), snap.enabled());
        return now;
    }

    private void set(String subject, Screen screen, Boolean enabled, String who) {
        RuleSnap before = snapshot(subject, screen);
        write(subject, screen, enabled);
        String what = enabled == null ? "follows the role again" : enabled ? "switched on" : "switched off";
        activity.record("UPDATE", "SCREEN_RULE", ruleKey(subject, screen), null, screen.label() + " " + what + " for " + who, before,
                new RuleSnap(subject, screen, enabled));
    }

    private void write(String subject, Screen screen, Boolean enabled) {
        Optional<ScreenRule> existing = rules.findBySubjectAndScreen(subject, screen);
        if (enabled == null) {
            existing.ifPresent(rules::delete);
            return;
        }
        ScreenRule r = existing.orElseGet(ScreenRule::new);
        r.setSubject(subject);
        r.setScreen(screen);
        r.setEnabled(enabled);
        UserPrincipal who = ActivityLog.current();
        r.setUpdatedBy(who == null ? null : who.getUsername());
        r.setUpdatedAt(LocalDateTime.now());
        rules.save(r);
    }

    private RuleSnap snapshot(String subject, Screen screen) {
        return new RuleSnap(subject, screen, rules.findBySubjectAndScreen(subject, screen).map(ScreenRule::isEnabled).orElse(null));
    }

    /** A stable id for "this screen's switch for this role / user", for the activity log. */
    public static long ruleKey(String subject, Screen screen) {
        String[] parts = subject.split(":", 2);
        long base = parts[0].equals("ROLE") ? Role.valueOf(parts[1]).ordinal() : 100 + Long.parseLong(parts[1]);
        return base * 100 + screen.ordinal();
    }
}
