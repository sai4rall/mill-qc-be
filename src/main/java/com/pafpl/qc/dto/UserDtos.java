package com.pafpl.qc.dto;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class UserDtos {
    private UserDtos() {}

    public record UserDto(Long id, String username, String fullName, Role role, boolean active, LocalDateTime createdAt) {
        public static UserDto from(User u) {
            return new UserDto(u.getId(), u.getUsername(), u.getFullName(), u.getRole(), u.isActive(), u.getCreatedAt());
        }
    }

    public record CreateUserRequest(
            @NotBlank(message = "Username is required")
            @Pattern(regexp = "^[a-z0-9._-]{3,50}$", message = "Username: 3 to 50 lower-case letters, digits, dot, dash or underscore") String username,
            @NotBlank(message = "Full name is required") @Size(min = 2, max = 100, message = "Full name must be 2 to 100 characters") @Pattern(regexp = Rules.PERSON, message = "Full name: " + Rules.PERSON_MSG) String fullName,
            @NotNull(message = "Role is required") Role role) {}

    public record UpdateUserRequest(
            @NotBlank(message = "Full name is required") @Size(min = 2, max = 100, message = "Full name must be 2 to 100 characters") @Pattern(regexp = Rules.PERSON, message = "Full name: " + Rules.PERSON_MSG) String fullName,
            @NotNull(message = "Role is required") Role role,
            @NotNull(message = "Active is required") Boolean active) {}

    /** A new or reset account: the generated password is shown once and stored only as a hash. */
    public record UserWithPassword(UserDto user, String generatedPassword) {}
}
