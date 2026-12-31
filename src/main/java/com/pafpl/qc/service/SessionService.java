package com.pafpl.qc.service;

import com.pafpl.qc.entity.User;
import com.pafpl.qc.entity.UserSession;
import com.pafpl.qc.exception.ResourceNotFoundException;
import com.pafpl.qc.repository.UserRepository;
import com.pafpl.qc.repository.UserSessionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Server-side sessions. Each sign-in opens one session (the token's id, "jti"); an account may have several sessions at
 * once (one per browser or device). A session ends when the user signs out, after {@code app.session.idle-minutes} without activity, when the
 * password changes, or when an administrator switches the account off or resets its password. Every end is logged.
 */
@Service
public class SessionService {

    public static final String LOGOUT = "LOGOUT";
    public static final String TIMEOUT = "TIMEOUT";
    public static final String PASSWORD = "PASSWORD";
    public static final String REVOKED = "REVOKED";

    /** Activity is written to the session at most this often (every request would be a write otherwise). */
    private static final Duration TOUCH_EVERY = Duration.ofSeconds(15);

    private final UserSessionRepository sessions;
    private final UserRepository users;
    private final ActivityLog activity;
    private final long idleMinutes;

    public SessionService(UserSessionRepository sessions, UserRepository users, ActivityLog activity,
                          @Value("${app.session.idle-minutes:5}") long idleMinutes) {
        if (idleMinutes < 1) throw new IllegalStateException("app.session.idle-minutes must be at least 1");
        this.sessions = sessions;
        this.users = users;
        this.activity = activity;
        this.idleMinutes = idleMinutes;
    }

    public long idleMinutes() {
        return idleMinutes;
    }

    /**
     * Opens the session of a sign-in that has already proved the password. An account may have several sessions at once
     * (other browsers or devices keep theirs); sessions of the account left idle past the time-out are closed first.
     */
    @Transactional
    public void open(Long userId, String jti, String ip) {
        User user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        LocalDateTime now = LocalDateTime.now();
        for (UserSession s : sessions.findByUserIdAndEndedAtIsNull(userId)) {
            if (idle(s, now)) end(s, TIMEOUT, user, now);
        }
        UserSession s = new UserSession();
        s.setUserId(userId);
        s.setJti(jti);
        s.setStartedAt(now);
        s.setLastSeenAt(now);
        s.setIp(ip);
        sessions.save(s);
    }

    /**
     * Checks the session of a request's token. Returns null when it may go on, otherwise the reason it may not (401).
     * {@code background}: an automatic refresh made by the app, which does not count as the user being active.
     */
    @Transactional
    public String check(String jti, boolean background) {
        if (jti == null) return "Invalid session. Please sign in again.";
        UserSession s = sessions.findByJti(jti).orElse(null);
        if (s == null) return "Invalid session. Please sign in again.";
        if (s.getEndedAt() != null) return endedMessage(s.getEndReason());
        LocalDateTime now = LocalDateTime.now();
        if (idle(s, now)) {
            end(s, TIMEOUT, users.findById(s.getUserId()).orElse(null), now);
            return endedMessage(TIMEOUT);
        }
        if (!background && s.getLastSeenAt().isBefore(now.minus(TOUCH_EVERY))) s.setLastSeenAt(now);
        return null;
    }

    /** Signing out: ends this token's session. */
    @Transactional
    public void logout(String jti) {
        sessions.findByJti(jti).filter(s -> s.getEndedAt() == null)
                .ifPresent(s -> end(s, LOGOUT, users.findById(s.getUserId()).orElse(null), LocalDateTime.now()));
    }

    /** Ends every open session of the account (password changed or reset, account switched off …). */
    @Transactional
    public void endAll(Long userId, String reason) {
        User user = users.findById(userId).orElse(null);
        LocalDateTime now = LocalDateTime.now();
        sessions.findByUserIdAndEndedAtIsNull(userId).forEach(s -> end(s, reason, user, now));
    }

    /** Ends one token's session if it is still open (its token has just been refused for another reason). */
    @Transactional
    public void endQuietly(String jti, String reason) {
        if (jti == null) return;
        sessions.findByJti(jti).filter(s -> s.getEndedAt() == null)
                .ifPresent(s -> end(s, reason, users.findById(s.getUserId()).orElse(null), LocalDateTime.now()));
    }

    /** Closes sessions left idle (a closed browser never signs out), so the time-out shows in the log when it happens. */
    @Scheduled(fixedDelayString = "${app.session.sweep-ms:60000}", initialDelay = 60_000)
    @Transactional
    public void sweep() {
        // Not a request: each run gets its own trace id for its log lines (url.path stays empty).
        org.slf4j.MDC.put(com.pafpl.qc.monitoring.TraceIdFilter.TRACE_ID, java.util.UUID.randomUUID().toString());
        org.slf4j.MDC.put("event.action", "session-sweep");
        try {
            LocalDateTime now = LocalDateTime.now();
            sessions.findIdle(now.minusMinutes(idleMinutes)).forEach(s -> end(s, TIMEOUT, users.findById(s.getUserId()).orElse(null), now));
        } finally {
            org.slf4j.MDC.clear();
        }
    }

    private boolean idle(UserSession s, LocalDateTime now) {
        return s.getLastSeenAt().isBefore(now.minusMinutes(idleMinutes));
    }

    private void end(UserSession s, String reason, User user, LocalDateTime now) {
        // Conditional update: when the minute sweep and a request close the same session at once, only one logs it.
        if (sessions.close(s.getId(), now, reason) != 1) return; // someone else closed it first (and logged it)
        s.setEndedAt(now);
        s.setEndReason(reason);
        // A password change or reset is logged as such; its sessions ending is not logged again.
        if (user == null || PASSWORD.equals(reason)) return;
        String action = switch (reason) {
            case LOGOUT -> "LOGOUT";
            case TIMEOUT -> "AUTO_LOGOUT";
            default -> "SESSION_END";
        };
        String summary = switch (reason) {
            case LOGOUT -> "Signed out";
            case TIMEOUT -> "Signed out automatically after " + idleMinutes + " min without activity";
            case PASSWORD -> "Session ended: password changed";
            default -> "Session ended: account switched off or password reset";
        };
        activity.session(user, action, summary, s.getIp());
    }

    static String endedMessage(String reason) {
        if (reason == null) return "Invalid session. Please sign in again.";
        return switch (reason) {
            case LOGOUT -> "You have signed out. Please sign in again.";
            case TIMEOUT -> "You were signed out because the app was not used for a while. Please sign in again.";
            case PASSWORD -> "Your password was changed. Please sign in again.";
            default -> "Your session was ended by an administrator. Please sign in again.";
        };
    }
}
