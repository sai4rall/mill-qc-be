package com.pafpl.qc.dto;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

public final class UserDtos {
    private UserDtos() {}

    /**
     * {@code unitId} null: the whole organization. Otherwise one unit and, in it, every line ({@code allLines}) or only
     * {@code lineIds} (rice mills and dryer lines).
     */
    public record UserDto(Long id, String username, String fullName, Role role, boolean active, LocalDateTime createdAt,
                          Long unitId, boolean allLines, List<Long> lineIds) {
        public static UserDto from(User u) {
            return new UserDto(u.getId(), u.getUsername(), u.getFullName(), u.getRole(), u.isActive(), u.getCreatedAt(),
                    u.getUnitId(), u.isAllLines(), u.getLineIds().stream().sorted().toList());
        }
    }

    /** Where a QC supervisor, viewer or sample collector works: one unit, all of it or some of its lines. */
    public interface Assignment {
        Long unitId();
        Boolean allLines();
        List<Long> lineIds();
    }

    public record CreateUserRequest(
            @NotBlank(message = "Username is required")
            @Pattern(regexp = "^[a-z0-9._-]{3,50}$", message = "Username: 3 to 50 lower-case letters, digits, dot, dash or underscore") String username,
            @NotBlank(message = "Full name is required") @Size(min = 2, max = 100, message = "Full name must be 2 to 100 characters") @Pattern(regexp = Rules.PERSON, message = "Full name: " + Rules.PERSON_MSG) String fullName,
            @NotNull(message = "Role is required") Role role,
            Long unitId, Boolean allLines,
            @Size(max = 100, message = "Too many lines") List<@NotNull Long> lineIds) implements Assignment {
        /** An account without a unit (an admin). */
        public CreateUserRequest(String username, String fullName, Role role) { this(username, fullName, role, null, null, null); }
    }

    public record UpdateUserRequest(
            @NotBlank(message = "Full name is required") @Size(min = 2, max = 100, message = "Full name must be 2 to 100 characters") @Pattern(regexp = Rules.PERSON, message = "Full name: " + Rules.PERSON_MSG) String fullName,
            @NotNull(message = "Role is required") Role role,
            @NotNull(message = "Active is required") Boolean active,
            Long unitId, Boolean allLines,
            @Size(max = 100, message = "Too many lines") List<@NotNull Long> lineIds) implements Assignment {}

    /** A new or reset account: the generated password is shown once and stored only as a hash. */
    public record UserWithPassword(UserDto user, String generatedPassword) {}
}
