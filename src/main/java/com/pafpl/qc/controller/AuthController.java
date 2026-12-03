package com.pafpl.qc.controller;

import com.pafpl.qc.dto.AuthDtos.*;
import com.pafpl.qc.security.UserPrincipal;
import com.pafpl.qc.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Sign in", description = "Sign in, the signed-in user's profile, look and language, and password.")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/login")
    @Operation(summary = "Sign in", description = "Returns a JWT (send it as `Authorization: Bearer <token>`). Repeated failures lock the account for a while (429).")
    public LoginResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return auth.login(request, http.getRemoteAddr());
    }

    @PostMapping("/logout")
    @Operation(summary = "Sign out", description = "Ends the session on the server: the token stops working everywhere.")
    public ResponseEntity<Void> logout(HttpServletRequest http) {
        auth.logout((String) http.getAttribute(com.pafpl.qc.security.JwtAuthFilter.SESSION_ATTR));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @Operation(summary = "The signed-in user")
    public UserInfo me(@AuthenticationPrincipal UserPrincipal principal) {
        return auth.me(principal.getId());
    }

    @PutMapping("/preferences")
    @Operation(summary = "Remember the chosen look (harvest / control-room) and language (en / te / hi)")
    public UserInfo preferences(@Valid @RequestBody PreferencesRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return auth.savePreferences(principal.getId(), request);
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change own password", description = "Returns a new token; tokens issued earlier stop working.")
    public LoginResponse changePassword(@Valid @RequestBody ChangePasswordRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return auth.changePassword(principal.getId(), request);
    }
}
