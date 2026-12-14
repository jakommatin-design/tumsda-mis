package org.tumsda.tdcmis.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/admin/users")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
@PreAuthorize("hasAuthority('users.manage')")
public class UserAdministrationController {
    private final UserAdministrationService userService;

    public UserAdministrationController(UserAdministrationService userService) {
        this.userService = userService;
    }

    @GetMapping
    public List<UserAdministrationService.UserResponse> list(@AuthenticationPrincipal AppPrincipal principal) {
        return userService.list(principal);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserAdministrationService.UserResponse create(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody CreateUserPayload payload,
            HttpServletRequest request) {
        return userService.create(principal, new UserAdministrationService.CreateUserRequest(
                payload.username(), payload.displayName(), payload.password(), payload.permissions(),
                payload.personId(), Boolean.TRUE.equals(payload.ministryScopeOnly()), payload.email()), request.getRemoteAddr());
    }

    @PutMapping("/{id}")
    public UserAdministrationService.UserResponse update(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody UpdateUserPayload payload,
            HttpServletRequest request) {
        return userService.update(principal, id, new UserAdministrationService.UpdateUserRequest(
                payload.displayName(), payload.password(), payload.permissions(), payload.active(),
                payload.personId(), Boolean.TRUE.equals(payload.ministryScopeOnly()), payload.email()), request.getRemoteAddr());
    }

    public record CreateUserPayload(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._-]{2,119}") String username,
            @NotBlank @Size(max = 200) String displayName,
            @NotBlank @Size(min = 12, max = 128) String password,
            @NotNull List<@NotBlank @Size(max = 80) String> permissions,
            @Size(max = 36) String personId,
            Boolean ministryScopeOnly,
            @jakarta.validation.constraints.Email @Size(max = 255) String email) {
    }

    public record UpdateUserPayload(
            @NotBlank @Size(max = 200) String displayName,
            @Pattern(regexp = ".{12,128}") String password,
            @NotNull List<@NotBlank @Size(max = 80) String> permissions,
            boolean active,
            @Size(max = 36) String personId,
            Boolean ministryScopeOnly,
            @jakarta.validation.constraints.Email @Size(max = 255) String email) {
    }
}