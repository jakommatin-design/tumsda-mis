package org.tumsda.tdcmis.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/status")
    public AuthService.AuthStatus status() {
        return authService.status();
    }

    @PostMapping("/bootstrap")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthService.AuthResponse bootstrap(@Valid @RequestBody BootstrapPayload payload) {
        return authService.bootstrap(new AuthService.BootstrapRequest(
                payload.setupToken(), payload.churchCode(), payload.churchName(),
                payload.username(), payload.displayName(), payload.password()));
    }

    @PostMapping("/login")
    public AuthService.AuthResponse login(@Valid @RequestBody LoginPayload payload, HttpServletRequest request) {
        return authService.login(new AuthService.LoginRequest(payload.username(), payload.password()), request.getRemoteAddr());
    }

    @PostMapping("/refresh")
    public AuthService.AuthResponse refresh(@Valid @RequestBody RefreshPayload payload) {
        return authService.refresh(payload.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
            @RequestHeader("Authorization") String authorization,
            @AuthenticationPrincipal AppPrincipal principal) {
        authService.logout(principal, authorization.substring("Bearer ".length()));
    }

    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AuthService.AvatarResponse uploadAvatar(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam("file") MultipartFile file) {
        return authService.uploadAvatar(principal, file);
    }

    @DeleteMapping("/me/avatar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeAvatar(@AuthenticationPrincipal AppPrincipal principal) {
        authService.removeAvatar(principal);
    }

    @PostMapping("/forgot-password")
    public AuthService.PasswordResetStatus forgotPassword(@Valid @RequestBody ForgotPasswordPayload payload) {
        return authService.requestPasswordReset(payload.identifier());
    }

    @PostMapping("/reset-password")
    public AuthService.PasswordResetStatus resetPassword(@Valid @RequestBody ResetPasswordPayload payload) {
        return authService.confirmPasswordReset(payload.identifier(), payload.code(), payload.newPassword());
    }

    public record ForgotPasswordPayload(@NotBlank @Size(max = 255) String identifier) { }
    public record ResetPasswordPayload(
            @NotBlank @Size(max = 255) String identifier,
            @NotBlank @Size(min = 4, max = 32) String code,
            @NotBlank @Size(min = 12, max = 128) String newPassword) { }

    public record BootstrapPayload(
            @NotBlank @Size(min = 32, max = 256) String setupToken,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{2,40}") String churchCode,
            @NotBlank @Size(max = 200) String churchName,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{2,119}") String username,
            @NotBlank @Size(max = 200) String displayName,
            @NotBlank @Size(min = 12, max = 128) String password) {
    }

    public record LoginPayload(
            @NotBlank @Size(max = 120) String username,
            @NotBlank @Size(max = 128) String password) {
    }

    public record RefreshPayload(
            @NotBlank @Size(min = 32, max = 256) String refreshToken) {
    }
}