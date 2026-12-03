package com.pafpl.qc.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pafpl.qc.entity.ActivityEntry;
import com.pafpl.qc.repository.ActivityRepository;
import com.pafpl.qc.security.UserPrincipal;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.function.Supplier;

/**
 * Writes the activity log. Every service that changes data calls {@link #record}; the dev admin reads the log and can
 * roll changes back. A report being typed is saved every few seconds, so one person's saves of one report within
 * {@link #MERGE_WINDOW} become a single entry (keeping the "before" of the first save).
 */
@Component
public class ActivityLog {

    public static final Duration MERGE_WINDOW = Duration.ofMinutes(15);

    /** Set while a rollback restores a record, so the restore is logged once (as the rollback), not as an ordinary change. */
    private static final ThreadLocal<Boolean> QUIET = new ThreadLocal<>();

    private final ActivityRepository repo;
    private final ObjectMapper json;

    public ActivityLog(ActivityRepository repo, ObjectMapper json) {
        this.repo = repo;
        this.json = json;
    }

    public static <T> T quietly(Supplier<T> work) {
        Boolean previous = QUIET.get();
        QUIET.set(true);
        try {
            return work.get();
        } finally {
            if (previous == null) QUIET.remove(); else QUIET.set(previous);
        }
    }

    /** Records a change made by the signed-in user. {@code before} / {@code after} are snapshots (null = did not exist). */
    public void record(String action, String targetType, Long targetId, Long orgId, String summary, Object before, Object after) {
        if (Boolean.TRUE.equals(QUIET.get())) return;
        UserPrincipal who = current();
        if (who == null) return; // start-up seeding
        if ("SAVE".equals(action) && merge(who, targetType, targetId, summary, after)) return;
        ActivityEntry e = entry(who, action, targetType, targetId, orgId, summary);
        e.setBeforeJson(write(before));
        e.setAfterJson(write(after));
        repo.save(e);
    }

    /** A successful sign-in (shown in the log; nothing to roll back). */
    public void login(UserPrincipal who, String ip) {
        ActivityEntry e = entry(who, "LOGIN", "SESSION", who.getId(), who.getOrgId(), "Signed in");
        e.setIp(ip);
        repo.save(e);
    }

    /** The end of a session (signed out, timed out, ended by an administrator), recorded as done by its owner. */
    public void session(com.pafpl.qc.entity.User user, String action, String summary, String sessionIp) {
        ActivityEntry e = new ActivityEntry();
        e.setAt(LocalDateTime.now());
        e.setActorId(user.getId());
        e.setActorUsername(user.getUsername());
        e.setActorRole(user.getRole().name());
        e.setOrgId(user.getOrgId());
        e.setAction(action);
        e.setTargetType("SESSION");
        e.setTargetId(user.getId());
        e.setSummary(summary);
        String now = ip();
        e.setIp(now != null ? now : sessionIp);
        repo.save(e);
    }

    /** Records a rollback, marks the original as rolled back. */
    public ActivityEntry rollback(ActivityEntry original, String summary, Object restored, Object replaced) {
        UserPrincipal who = current();
        ActivityEntry e = entry(who, "ROLLBACK", original.getTargetType(), original.getTargetId(), original.getOrgId(), summary);
        e.setBeforeJson(write(replaced));
        e.setAfterJson(write(restored));
        e.setRollbackOf(original.getId());
        original.setRolledBackAt(e.getAt());
        original.setRolledBackBy(e.getActorUsername());
        return repo.save(e);
    }

    private boolean merge(UserPrincipal who, String targetType, Long targetId, String summary, Object after) {
        if (targetId == null) return false;
        ActivityEntry last = repo.findFirstByTargetTypeAndTargetIdOrderByAtDescIdDesc(targetType, targetId).orElse(null);
        if (last == null || !"SAVE".equals(last.getAction()) || last.getRolledBackAt() != null || !who.getUsername().equals(last.getActorUsername())) return false;
        if (last.getAt().isBefore(LocalDateTime.now().minus(MERGE_WINDOW))) return false;
        last.setAt(LocalDateTime.now());
        last.setSummary(summary);
        last.setAfterJson(write(after));
        return true;
    }

    private ActivityEntry entry(UserPrincipal who, String action, String targetType, Long targetId, Long orgId, String summary) {
        ActivityEntry e = new ActivityEntry();
        e.setAt(LocalDateTime.now());
        e.setActorId(who.getId());
        e.setActorUsername(who.getUsername());
        e.setActorRole(who.getRole().name());
        e.setOrgId(orgId);
        e.setAction(action);
        e.setTargetType(targetType);
        e.setTargetId(targetId);
        e.setSummary(summary);
        e.setIp(ip());
        return e;
    }

    public <T> T read(String text, Class<T> type) {
        if (text == null) return null;
        try {
            return json.readValue(text, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Activity snapshot cannot be read", e);
        }
    }

    private String write(Object value) {
        if (value == null) return null;
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Activity snapshot cannot be written", e);
        }
    }

    static UserPrincipal current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserPrincipal p ? p : null;
    }

    private static String ip() {
        String ip = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a ? a.getRequest().getRemoteAddr() : null;
        return "0:0:0:0:0:0:0:1".equals(ip) ? "::1" : ip;
    }

    /** Whether {@code entry} is the newest change still in effect on its record (only then can it be rolled back). */
    public boolean isLatest(ActivityEntry entry) {
        if (entry.getTargetId() == null) return false;
        return repo.effective(entry.getTargetType(), entry.getTargetId(), PageRequest.of(0, 1)).stream().findFirst()
                .map(a -> a.getId().equals(entry.getId())).orElse(false);
    }
}
