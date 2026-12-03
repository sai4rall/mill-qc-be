package com.pafpl.qc.security;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.entity.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public class UserPrincipal implements UserDetails {

    private final Long id;
    private final String username;
    private final String password;
    private final Role role;
    private final boolean active;
    private final LocalDateTime passwordChangedAt;
    private final Long orgId;
    private final boolean mustChangePassword;

    public UserPrincipal(User user) {
        this(user, true);
    }

    /** {@code orgActive} false: the user's organization has been switched off, so the account cannot be used. */
    public UserPrincipal(User user, boolean orgActive) {
        this.id = user.getId();
        this.username = user.getUsername();
        this.password = user.getPassword();
        this.role = user.getRole();
        this.active = user.isActive() && orgActive;
        this.orgId = user.getOrgId();
        this.passwordChangedAt = user.getPasswordChangedAt();
        this.mustChangePassword = user.isMustChangePassword();
    }

    public Long getId() { return id; }
    public Role getRole() { return role; }
    public Long getOrgId() { return orgId; }
    public LocalDateTime getPasswordChangedAt() { return passwordChangedAt; }
    public boolean isMustChangePassword() { return mustChangePassword; }

    @Override public String getUsername() { return username; }
    @Override public String getPassword() { return password; }
    @Override public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }
    @Override public boolean isAccountNonExpired() { return true; }
    @Override public boolean isAccountNonLocked() { return true; }
    @Override public boolean isCredentialsNonExpired() { return true; }
    @Override public boolean isEnabled() { return active; }
}
