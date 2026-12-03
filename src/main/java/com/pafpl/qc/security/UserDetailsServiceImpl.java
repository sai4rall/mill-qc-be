package com.pafpl.qc.security;

import com.pafpl.qc.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserDetailsServiceImpl implements UserDetailsService {

    private final UserRepository users;

    private final com.pafpl.qc.repository.OrganizationRepository orgs;

    public UserDetailsServiceImpl(UserRepository users, com.pafpl.qc.repository.OrganizationRepository orgs) {
        this.users = users;
        this.orgs = orgs;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        return users.findByUsername(username).map(u -> new UserPrincipal(u, u.getOrgId() == null || orgs.findById(u.getOrgId()).map(o -> o.isActive()).orElse(false)))
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
    }
}
