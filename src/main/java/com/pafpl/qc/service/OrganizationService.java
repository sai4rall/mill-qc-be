package com.pafpl.qc.service;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.dto.OrgDtos.*;
import com.pafpl.qc.dto.Snapshots.OrgSnap;
import com.pafpl.qc.dto.UserDtos.CreateUserRequest;
import com.pafpl.qc.dto.UserDtos.UserWithPassword;
import com.pafpl.qc.entity.Organization;
import com.pafpl.qc.entity.Unit;
import com.pafpl.qc.entity.User;
import com.pafpl.qc.exception.ConflictException;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.OrganizationRepository;
import com.pafpl.qc.repository.UnitRepository;
import com.pafpl.qc.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** Organizations, managed by dev admins. A switched-off organization's users cannot sign in; its data is kept. */
@Service
public class OrganizationService {

    private final OrganizationRepository orgs;
    private final UserRepository users;
    private final UnitRepository units;
    private final UserAdminService userAdmin;
    private final ActivityLog activity;

    public OrganizationService(OrganizationRepository orgs, UserRepository users, UnitRepository units, UserAdminService userAdmin, ActivityLog activity) {
        this.activity = activity;
        this.orgs = orgs;
        this.users = users;
        this.units = units;
        this.userAdmin = userAdmin;
    }

    @Transactional(readOnly = true)
    public List<OrgDto> list() {
        return orgs.findAllByOrderByNameAsc().stream().map(this::toDto).toList();
    }

    /** Creates the organization, its first unit and its first admin. */
    @Transactional
    public CreatedOrg create(CreateOrgRequest request) {
        String name = request.name().trim();
        if (orgs.existsByNameIgnoreCase(name)) throw new ConflictException("An organization named " + name + " already exists");
        Organization org = new Organization();
        org.setName(name);
        org.setCreatedAt(LocalDateTime.now());
        orgs.save(org);
        activity.record("CREATE", "ORG", org.getId(), org.getId(), "Added organization " + name, null, OrgSnap.of(org));
        Unit unit = new Unit();
        unit.setOrgId(org.getId());
        unit.setName(request.firstUnit() == null || request.firstUnit().isBlank() ? "Unit 1" : request.firstUnit().trim());
        units.save(unit);
        UserWithPassword admin = userAdmin.create(org.getId(), new CreateUserRequest(request.adminUsername(), request.adminFullName(), Role.ADMIN));
        return new CreatedOrg(toDto(org), admin);
    }

    @Transactional
    public OrgDto update(Long id, UpdateOrgRequest request) {
        Organization org = orgs.findById(id).orElseThrow(() -> new ResourceNotFoundException("Organization not found: " + id));
        String name = request.name().trim();
        if (!name.equalsIgnoreCase(org.getName()) && orgs.existsByNameIgnoreCase(name)) throw new ConflictException("An organization named " + name + " already exists");
        OrgSnap before = OrgSnap.of(org);
        org.setName(name);
        org.setActive(request.active());
        activity.record("UPDATE", "ORG", id, id, "Changed organization " + name + (before.active() != org.isActive() ? (org.isActive() ? " (switched on)" : " (switched off)") : ""), before, OrgSnap.of(org));
        return toDto(org);
    }

    private OrgDto toDto(Organization o) {
        List<User> members = users.findByOrgIdOrderByUsernameAsc(o.getId());
        long admins = members.stream().filter(u -> u.getRole() == Role.ADMIN && u.isActive()).count();
        return new OrgDto(o.getId(), o.getName(), o.isActive(), o.getCreatedAt(), members.size(), admins, units.countByOrgId(o.getId()));
    }
}
