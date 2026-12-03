package com.pafpl.qc.dto;

import com.pafpl.qc.dto.UserDtos.UserWithPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class OrgDtos {
    private OrgDtos() {}

    /** An organization with the figures the dev admin's list shows. */
    public record OrgDto(Long id, String name, boolean active, LocalDateTime createdAt, long users, long admins, long units) {}

    /** A new organization and its first admin (its generated password is shown once). */
    public record CreateOrgRequest(
            @NotBlank(message = "Name is required") @Size(min = 2, max = 100, message = "Name must be 2 to 100 characters") @Pattern(regexp = Rules.LABEL, message = "Name: " + Rules.LABEL_MSG) String name,
            @NotBlank(message = "Admin username is required")
            @Pattern(regexp = "^[a-z0-9._-]{3,50}$", message = "Username: 3 to 50 lower-case letters, digits, dot, dash or underscore") String adminUsername,
            @NotBlank(message = "Admin name is required") @Size(min = 2, max = 100, message = "Full name must be 2 to 100 characters") @Pattern(regexp = Rules.PERSON, message = "Full name: " + Rules.PERSON_MSG) String adminFullName,
            @Size(max = 50, message = "Unit name must be at most 50 characters") @Pattern(regexp = Rules.LABEL, message = "Unit name: " + Rules.LABEL_MSG) String firstUnit) {}

    public record UpdateOrgRequest(
            @NotBlank(message = "Name is required") @Size(min = 2, max = 100, message = "Name must be 2 to 100 characters") @Pattern(regexp = Rules.LABEL, message = "Name: " + Rules.LABEL_MSG) String name,
            @NotNull(message = "Active is required") Boolean active) {}

    public record CreatedOrg(OrgDto org, UserWithPassword admin) {}
}
