package org.tumsda.tdcmis.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tumsda.tdcmis.auth.AppPrincipal;

@RestController
@Validated
@RequestMapping("/api/v1/setup")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class SetupController {
    private final SetupService setupService;

    public SetupController(SetupService setupService) {
        this.setupService = setupService;
    }

    @GetMapping("/status")
    @PreAuthorize("isAuthenticated()")
    public SetupService.SetupStatus status(@AuthenticationPrincipal AppPrincipal principal) {
        return setupService.status(principal);
    }

    @PutMapping("/profile")
    @PreAuthorize("hasAnyAuthority('users.manage', 'finance.write', 'members.write')")
    public SetupService.SetupStatus updateProfile(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody ProfilePayload payload,
            HttpServletRequest request) {
        return setupService.updateProfile(
                principal,
                new SetupService.ProfileUpdateRequest(
                        payload.churchName(),
                        payload.phone(),
                        payload.email(),
                        payload.address(),
                        payload.defaultCurrency(),
                        Boolean.TRUE.equals(payload.confirmCurrency())
                ),
                request.getRemoteAddr()
        );
    }

    @PutMapping("/currency")
    @PreAuthorize("hasAnyAuthority('users.manage', 'finance.write')")
    public SetupService.SetupStatus updateCurrency(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody CurrencyPayload payload,
            HttpServletRequest request) {
        return setupService.updateCurrency(principal, payload.currency(), request.getRemoteAddr());
    }

    public record ProfilePayload(
            @NotBlank @Size(min = 2, max = 200) String churchName,
            @Size(max = 50) String phone,
            @Email @Size(max = 255) String email,
            @Size(max = 500) String address,
            @Pattern(regexp = "^[A-Z]{3}$", message = "Currency must be a 3-letter uppercase code") String defaultCurrency,
            Boolean confirmCurrency
    ) { }

    public record CurrencyPayload(
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$", message = "Currency must be a 3-letter uppercase code") String currency
    ) { }
}
