package org.tumsda.tdcmis.operations;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.util.List;

@RestController
@RequestMapping("/api/v1/communications")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class CommunicationController {
    private final CommunicationService communicationService;

    public CommunicationController(CommunicationService communicationService) {
        this.communicationService = communicationService;
    }

    @GetMapping("/status")
    public CommunicationService.ChannelStatus status() {
        return communicationService.status();
    }

    @GetMapping("/logs")
    @PreAuthorize("hasAnyAuthority('ministries.read','members.read','users.manage')")
    public List<CommunicationService.CommunicationLog> logs(@AuthenticationPrincipal AppPrincipal principal) {
        return communicationService.logs(principal);
    }

    @PostMapping("/send")
    @PreAuthorize("hasAnyAuthority('ministries.write','members.write','users.manage')")
    public CommunicationService.SendResult send(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody SendPayload payload,
            HttpServletRequest request) {
        return communicationService.send(
                principal,
                new CommunicationService.SendRequest(
                        payload.channel(), payload.audience(), payload.orgUnitId(),
                        payload.subject(), payload.body(), payload.customRecipients()),
                request.getRemoteAddr());
    }

    public record SendPayload(
            @NotBlank String channel,
            String audience,
            String orgUnitId,
            @Size(max = 200) String subject,
            @NotBlank @Size(max = 4000) String body,
            List<String> customRecipients) { }
}
