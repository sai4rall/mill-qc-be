package com.pafpl.qc.dto;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.domain.Screen;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class AccessDtos {
    private AccessDtos() {}

    public record ScreenInfo(Screen key, String label, Set<Role> roles) {}

    /** A switch; {@code enabled} null in a request clears it (back to "follow the role" / "on"). */
    public record RuleDto(String subject, Screen screen, boolean enabled, String updatedBy, LocalDateTime updatedAt) {}

    public record RuleRequest(@NotNull(message = "Screen is required") Screen screen, Boolean enabled) {}

    /** The screens list, every role's switches, and every user's own switches (by user id). */
    public record AccessOverview(List<ScreenInfo> screens, Map<Role, Map<Screen, Boolean>> roles, Map<Long, Map<Screen, Boolean>> users) {}

    /** What one user ends up with: per screen on/off, and where that comes from (ROLE_DEFAULT, ROLE_RULE, USER_RULE, NOT_FOR_ROLE). */
    public record EffectiveAccess(Long userId, Role role, Map<Screen, Boolean> screens, Map<Screen, String> source) {}

    /** Snapshot for the activity log (null enabled: no switch). */
    public record RuleSnap(String subject, Screen screen, Boolean enabled) {}
}
