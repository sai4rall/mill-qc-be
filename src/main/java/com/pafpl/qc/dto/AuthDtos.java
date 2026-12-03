package com.pafpl.qc.dto;

import com.pafpl.qc.domain.Enums.Role;
import com.pafpl.qc.entity.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    private AuthDtos() {}

    public record LoginRequest(@NotBlank(message = "Username is required") @Size(max = 50, message = "Username must be at most 50 characters") String username,
                               @NotBlank(message = "Password is required") @Size(max = 72, message = "Password must be at most 72 characters") String password) {}

    /** The signed-in user; orgId / orgName are null for a dev admin, who chooses an organization in the app. */
    /** {@code screens}: the screens this user may open (see ScreenAccessService). */
    /** {@code idleMinutes}: the app signs out after this long without activity; {@code mustChangePassword}: choose a password first. */
    public record UserInfo(Long id, String username, String fullName, Role role, String theme, String language, Long orgId, String orgName,
                           java.util.Set<com.pafpl.qc.domain.Screen> screens, boolean mustChangePassword, long idleMinutes) {
        public static UserInfo from(User u, String orgName, java.util.Set<com.pafpl.qc.domain.Screen> screens, long idleMinutes) {
            return new UserInfo(u.getId(), u.getUsername(), u.getFullName(), u.getRole(), u.getTheme(), u.getLanguage(), u.getOrgId(), orgName,
                    screens, u.isMustChangePassword(), idleMinutes);
        }
    }

    public record LoginResponse(String token, UserInfo user) {}

    /** The look and language a user last chose; either may be omitted to leave it unchanged. */
    public record PreferencesRequest(@Pattern(regexp = "harvest|control-room", message = "Unknown theme") String theme,
                                     @Pattern(regexp = "en|te|hi", message = "Unknown language") String language) {}

    public record ChangePasswordRequest(
            @NotBlank(message = "Current password is required") String currentPassword,
            @NotBlank(message = "New password is required")
            @Size(min = 8, max = 72, message = "New password must be 8 to 72 characters")
            @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).+$", message = "New password needs at least one letter and one number")
            String newPassword) {}
}
