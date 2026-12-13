package org.tumsda.tdcmis.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/engagement")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class EngagementController {
    private final EngagementService engagementService;

    public EngagementController(EngagementService engagementService) {
        this.engagementService = engagementService;
    }

    @GetMapping("/dashboard")
    @PreAuthorize("isAuthenticated()")
    public EngagementService.DashboardResponse dashboard(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) EngagementService.DashboardRole role,
            Authentication authentication) {
        return engagementService.dashboard(principal, role, authoritiesOf(authentication));
    }

    @GetMapping("/notifications")
    @PreAuthorize("isAuthenticated()")
    public List<EngagementService.NotificationItem> notifications(
            @AuthenticationPrincipal AppPrincipal principal,
            Authentication authentication) {
        return engagementService.notifications(principal, authoritiesOf(authentication));
    }

    private Set<String> authoritiesOf(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }
}
