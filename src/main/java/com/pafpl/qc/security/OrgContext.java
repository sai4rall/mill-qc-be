package com.pafpl.qc.security;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.OrganizationRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The organization a request works in: the signed-in user's own, or — for a dev admin or support user, who belong to none — the one
 * chosen in the app and sent in the {@value #HEADER} header.
 */
@Component
public class OrgContext {

    public static final String HEADER = "X-Org-Id";

    private final OrganizationRepository orgs;

    public OrgContext(OrganizationRepository orgs) {
        this.orgs = orgs;
    }

    /** Set while a dev admin's rollback works inside the organization the change was made in. */
    private static final ThreadLocal<Long> OVERRIDE = new ThreadLocal<>();

    /** Runs {@code work} as if the request had chosen {@code orgId}. */
    public static <T> T runAs(Long orgId, java.util.function.Supplier<T> work) {
        Long previous = OVERRIDE.get();
        OVERRIDE.set(orgId);
        try {
            return work.get();
        } finally {
            if (previous == null) OVERRIDE.remove(); else OVERRIDE.set(previous);
        }
    }

    /** Dev admins and support users belong to no organization and choose one per request. */
    public static boolean isPlatform(Role role) {
        return role == Role.DEV_ADMIN || role == Role.SUPPORT;
    }

    /** The unit and lines the current request may see; everything for rollback and for unlimited roles. */
    public AccessScope scope() {
        if (OVERRIDE.get() != null) return AccessScope.ALL;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal p)) return AccessScope.ALL;
        return p.getScope();
    }

    public Long orgId() {
        if (OVERRIDE.get() != null) return OVERRIDE.get();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserPrincipal p)) throw new AccessDeniedException("Sign in first");
        if (!isPlatform(p.getRole())) return p.getOrgId();
        String header = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest().getHeader(HEADER) : null;
        return chosen(header);
    }

    private Long chosen(String header) {
        if (header == null || header.isBlank()) throw new IllegalArgumentException("Choose an organization first");
        long id;
        try {
            id = Long.parseLong(header.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Choose an organization first");
        }
        if (!orgs.existsById(id)) throw new ResourceNotFoundException("Organization not found: " + id);
        return id;
    }
}
