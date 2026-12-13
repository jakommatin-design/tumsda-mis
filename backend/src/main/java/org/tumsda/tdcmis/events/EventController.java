package org.tumsda.tdcmis.events;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@Validated
@RequestMapping("/api/v1/events")
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class EventController {
    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('events.read')")
    public EventService.EventPage search(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) EventStatus status,
            @RequestParam(required = false) LocalDateTime afterStartsAt,
            @RequestParam(required = false) @Positive Long afterSequenceId,
            @RequestParam(defaultValue = "50") int limit) {
        validateDates(from, to);
        if ((afterStartsAt == null) != (afterSequenceId == null)) {
            throw new ResponseStatusException(BAD_REQUEST, "Both event cursor values must be provided together");
        }
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Limit must be between 1 and 100");
        }
        return eventService.search(principal, from, to, status, afterStartsAt, afterSequenceId, limit);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('events.write')")
    public EventService.EventRecord create(
            @AuthenticationPrincipal AppPrincipal principal,
            @Valid @RequestBody EventPayload payload,
            HttpServletRequest request) {
        validateEventTimes(payload.startsAt(), payload.endsAt());
        return eventService.create(principal, payload.toRequest(), request.getRemoteAddr());
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('events.write')")
    public EventService.EventRecord update(
            @AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id,
            @Valid @RequestBody EventPayload payload,
            HttpServletRequest request) {
        validateEventTimes(payload.startsAt(), payload.endsAt());
        return eventService.update(principal, id, payload.toRequest(), request.getRemoteAddr());
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('events.write')")
    public EventService.EventRecord cancel(@AuthenticationPrincipal AppPrincipal principal,
            @PathVariable String id, HttpServletRequest request) {
        return eventService.cancel(principal, id, request.getRemoteAddr());
    }

    private void validateDates(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(BAD_REQUEST, "The start date must not be after the end date");
        }
    }

    private void validateEventTimes(LocalDateTime startsAt, LocalDateTime endsAt) {
        if (endsAt != null && endsAt.isBefore(startsAt)) {
            throw new ResponseStatusException(BAD_REQUEST, "The event end must not be before its start");
        }
    }

    public record EventPayload(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description,
            @Size(max = 100) String category,
            @NotNull LocalDateTime startsAt,
            LocalDateTime endsAt,
            @Size(max = 200) String venue,
            EventStatus status,
            @Size(max = 36) String ministryId) {
        private EventService.EventRequest toRequest() {
            return new EventService.EventRequest(title, description, category, startsAt, endsAt, venue, status, ministryId);
        }
    }
}