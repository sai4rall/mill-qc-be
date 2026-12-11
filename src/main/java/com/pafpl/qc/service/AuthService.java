package com.pafpl.qc.service;

import com.pafpl.qc.dto.AuthDtos.*;
import com.pafpl.qc.entity.User;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.UserRepository;
import com.pafpl.qc.security.JwtUtil;
import com.pafpl.qc.security.LoginAttemptService;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final LoginAttemptService attempts;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final com.pafpl.qc.repository.OrganizationRepository orgs;
    private final ActivityLog activity;
    private final ScreenAccessService screens;
    private final SessionService sessions;

    public AuthService(AuthenticationManager authenticationManager, JwtUtil jwtUtil, LoginAttemptService attempts,
                       UserRepository users, PasswordEncoder passwordEncoder, com.pafpl.qc.repository.OrganizationRepository orgs,
                       ActivityLog activity, ScreenAccessService screens, SessionService sessions) {
        this.sessions = sessions;
        this.screens = screens;
        this.orgs = orgs;
        this.activity = activity;
        this.authenticationManager = authenticationManager;
        this.jwtUtil = jwtUtil;
        this.attempts = attempts;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    public LoginResponse login(LoginRequest request, String ip) {
        String username = request.username().trim();
        attempts.checkAllowed(username, ip);
        Authentication auth;
        try {
            auth = authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(username, request.password()));
        } catch (BadCredentialsException e) {
            attempts.recordFailure(username, ip);
            throw e;
        }
        attempts.recordSuccess(username, ip);
        UserPrincipal principal = (UserPrincipal) auth.getPrincipal();
        String jti = JwtUtil.newSessionId();
        try {
            sessions.open(principal.getId(), jti, ip); // 409 while the account is signed in elsewhere
        } catch (com.pafpl.qc.exception.ConflictException e) {
            activity.session(find(principal.getId()), "LOGIN_BLOCKED", "Sign-in refused: the account is already signed in elsewhere", ip);
            throw e;
        }
        activity.login(principal, ip);
        return new LoginResponse(jwtUtil.generateToken(principal, jti), info(find(principal.getId())));
    }

    /** Signs out: the token stops working at once (not only in this browser). */
    public void logout(String sessionId) {
        if (sessionId != null) sessions.logout(sessionId);
    }

    @Transactional(readOnly = true)
    public UserInfo me(Long userId) {
        return info(find(userId));
    }

    @Transactional
    public UserInfo savePreferences(Long userId, PreferencesRequest request) {
        User user = find(userId);
        if (request.theme() != null) user.setTheme(request.theme());
        if (request.language() != null) user.setLanguage(request.language());
        return info(user);
    }

    /** Changes the password and returns a fresh token (tokens issued before the change stop working). */
    @Transactional
    public LoginResponse changePassword(Long userId, ChangePasswordRequest request) {
        User user = find(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPassword())) {
            throw new IllegalArgumentException("New password must be different from the current one");
        }
        com.pafpl.qc.dto.Snapshots.UserSnap before = com.pafpl.qc.dto.Snapshots.UserSnap.of(user);
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        // One second back, so the token issued just below (second precision) is not treated as older than the change.
        user.setPasswordChangedAt(LocalDateTime.now().minusSeconds(1).withNano(0));
        users.saveAndFlush(user);
        attempts.forgetAccount(user.getUsername());
        activity.record("CHANGE_PASSWORD", "USER", user.getId(), user.getOrgId(), user.getUsername() + " changed their password", before, com.pafpl.qc.dto.Snapshots.UserSnap.of(user));
        // Every session of the account ends (another device signed in with the old password included); this one continues with a new token.
        sessions.endAll(user.getId(), SessionService.PASSWORD);
        String jti = JwtUtil.newSessionId();
        sessions.open(user.getId(), jti, null);
        return new LoginResponse(jwtUtil.generateToken(new UserPrincipal(user), jti), info(user));
    }

    private UserInfo info(User u) {
        return UserInfo.from(u, u.getOrgId() == null ? null : orgs.findById(u.getOrgId()).map(o -> o.getName()).orElse(null), screens.allowed(u.getId(), u.getRole()), sessions.idleMinutes());
    }

    private User find(Long id) {
        return users.findById(id).orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
