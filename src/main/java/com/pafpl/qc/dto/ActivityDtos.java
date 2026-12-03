package com.pafpl.qc.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.pafpl.qc.domain.Enums.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class ActivityDtos {
    private ActivityDtos() {}

    /** One line of the log as the dev admin sees it. {@code canRollBack}: the change is still in effect and is the newest one on its record. */
    public record ActivityDto(Long id, LocalDateTime at, String actor, String actorRole, Long orgId, String orgName, String action,
                              String targetType, Long targetId, String summary, String ip, LocalDateTime rolledBackAt, String rolledBackBy,
                              Long rollbackOf, boolean canRollBack, String whyNot) {}

    /** The record before and after (password hashes removed). */
    public record ActivityDetail(ActivityDto entry, JsonNode before, JsonNode after) {}

    /** Any account of any organization, or platform staff (dev admins and support users, who have no organization). */
    public record PlatformUserDto(Long id, String username, String fullName, Role role, boolean active, Long orgId, String orgName,
                                  LocalDateTime createdAt) {}

    public record CreateStaffRequest(
            @NotBlank(message = "Username is required")
            @Pattern(regexp = "^[a-z0-9._-]{3,50}$", message = "Username: 3 to 50 lower-case letters, digits, dot, dash or underscore") String username,
            @NotBlank(message = "Full name is required") @Size(min = 2, max = 100, message = "Full name must be 2 to 100 characters") @Pattern(regexp = Rules.PERSON, message = "Full name: " + Rules.PERSON_MSG) String fullName,
            @NotNull(message = "Role is required") Role role) {}

    public record ActiveRequest(@NotNull(message = "Active is required") Boolean active) {}
}
