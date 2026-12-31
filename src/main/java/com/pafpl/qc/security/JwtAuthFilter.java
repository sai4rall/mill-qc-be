package com.pafpl.qc.security;

import com.pafpl.qc.monitoring.ErrorMetrics;
import org.slf4j.MDC;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import com.pafpl.qc.service.SessionService;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.ZoneId;

/** Turns a valid "Authorization: Bearer <token>" header into the signed-in user for this request. */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    /** Request attribute holding the token's session id (used by sign-out). */
    public static final String SESSION_ATTR = "pf.sessionId";
    /** Header the app sends on its own automatic refreshes: they do not count as the user being active. */
    public static final String BACKGROUND_HEADER = "X-Background";
    /** What a user who must choose a new password may still call. */
    private static final java.util.Set<String> PASSWORD_CHANGE_PATHS = java.util.Set.of(
            "/api/auth/me", "/api/auth/change-password", "/api/auth/logout", "/api/auth/preferences");

    private final JwtUtil jwtUtil;
    private final UserDetailsServiceImpl userDetailsService;
    private final SessionService sessions;
    private final ErrorMetrics errors;

    public JwtAuthFilter(JwtUtil jwtUtil, UserDetailsServiceImpl userDetailsService, SessionService sessions, ErrorMetrics errors) {
        this.errors = errors;
        this.jwtUtil = jwtUtil;
        this.userDetailsService = userDetailsService;
        this.sessions = sessions;
    }

    /** A stale token left in a browser must never block signing in. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals("/api/auth/login");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            Claims claims;
            try {
                claims = jwtUtil.extractAllClaims(authHeader.substring(7));
            } catch (io.jsonwebtoken.ExpiredJwtException e) {
                unauthorized(request, response, "SessionExpired", "Your session has expired. Please sign in again.");
                return;
            } catch (io.jsonwebtoken.JwtException | IllegalArgumentException e) {
                unauthorized(request, response, "InvalidToken", "Invalid session. Please sign in again.");
                return;
            }
            String username = claims.getSubject();
            if (username != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                UserDetails userDetails;
                try {
                    userDetails = userDetailsService.loadUserByUsername(username);
                } catch (UsernameNotFoundException e) {
                    unauthorized(request, response, "UnknownUser", "Invalid session. Please sign in again.");
                    return;
                }
                if (!userDetails.isEnabled()) {
                    sessions.endQuietly(claims.getId(), SessionService.REVOKED);
                    unauthorized(request, response, "AccountInactive", "Your account is inactive. Contact your administrator.");
                    return;
                }
                if (issuedBeforePasswordChange(claims, userDetails)) {
                    sessions.endQuietly(claims.getId(), SessionService.PASSWORD);
                    unauthorized(request, response, "PasswordChanged", "Your password was changed. Please sign in again.");
                    return;
                }
                String refused = sessions.check(claims.getId(), "1".equals(request.getHeader(BACKGROUND_HEADER)));
                if (refused != null) {
                    unauthorized(request, response, "SessionEnded", refused);
                    return;
                }
                request.setAttribute(SESSION_ATTR, claims.getId());
                if (userDetails instanceof UserPrincipal p && p.isMustChangePassword()
                        && !PASSWORD_CHANGE_PATHS.contains(request.getRequestURI().substring(request.getContextPath().length()))) {
                    errors.record(request, 403, "PasswordChangeRequired", "Choose a new password before you continue.");
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Choose a new password before you continue.\",\"code\":\"PASSWORD_CHANGE_REQUIRED\"}");
                    return;
                }
                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities());
                auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(auth);
                // On every log line of this request (cleared by TraceIdFilter).
                MDC.put("user.name", username);
                if (userDetails instanceof UserPrincipal up && up.getOrgId() != null) MDC.put("organization.id", String.valueOf(up.getOrgId()));
            }
        }
        filterChain.doFilter(request, response);
    }

    private void unauthorized(HttpServletRequest request, HttpServletResponse response, String reason, String message) throws IOException {
        errors.record(request, 401, reason, message);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }

    /** Tokens issued before the last password change or reset stop working, so other sessions must sign in again. */
    static boolean issuedBeforePasswordChange(Claims claims, UserDetails userDetails) {
        if (!(userDetails instanceof UserPrincipal p) || p.getPasswordChangedAt() == null || claims.getIssuedAt() == null) return false;
        long changedAt = p.getPasswordChangedAt().atZone(ZoneId.systemDefault()).toEpochSecond();
        return claims.getIssuedAt().toInstant().getEpochSecond() < changedAt;
    }
}
