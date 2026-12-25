package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.entity.User;
import com.pafpl.qc.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The people named on a paraboil batch (25 Dec 2026): the operator is a QC account (role QC_SUPERVISOR, shown as
 * "QC supervisor") and the QC supervisor a viewer account (role VIEWER, shown as "QC manager"), each one working in the
 * report's unit (or the whole organization). They replaced the admin's Operators and QC supervisors pick-lists.
 */
@Service
public class PeopleService {

    /** Full names of the operators and supervisors of a unit, sorted. */
    public record People(List<String> operators, List<String> supervisors) {}

    private final UserRepository users;
    private final ReportSupport support;

    public PeopleService(UserRepository users, ReportSupport support) {
        this.users = users;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public People of(Long unitId) {
        support.unit(unitId); // a unit of this organization the caller may see
        List<User> here = users.findByOrgIdOrderByUsernameAsc(support.orgId()).stream()
                .filter(u -> u.isActive() && (u.getUnitId() == null || u.getUnitId().equals(unitId))).toList();
        return new People(names(here, Role.QC_SUPERVISOR), names(here, Role.VIEWER));
    }

    private static List<String> names(List<User> users, Role role) {
        return users.stream().filter(u -> u.getRole() == role).map(User::getFullName).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    /**
     * A name sent for a batch, spelled as the account has it; blank gives null. A name already on the line's batches
     * ({@code kept}, e.g. from before, or of someone since switched off) is accepted as it is.
     */
    public static String pick(String sent, List<String> people, Collection<String> kept, String what) {
        String name = ReportSupport.clean(sent);
        if (name == null) return null;
        if (kept.contains(name)) return name;
        Optional<String> match = people.stream().filter(p -> p.equalsIgnoreCase(name)).findFirst();
        return match.orElseThrow(() -> new IllegalArgumentException(what + " \"" + name + "\" does not work in this unit. Pick a name from the list."));
    }
}
