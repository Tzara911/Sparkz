package com.sparkz.sparkz.notifications;

import jakarta.validation.constraints.Positive;
import java.security.Principal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Mailbox API. Always scoped to the verified current user; no user IDs are accepted from clients. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService service;
    public NotificationController(NotificationService service) { this.service = service; }
    public record UnreadCount(long unread) {}

    @GetMapping
    public List<Notification> mailbox(Principal principal) { return service.mailbox(user(principal)); }

    @GetMapping("/unread-count")
    public UnreadCount unreadCount(Principal principal) { return new UnreadCount(service.unreadCount(user(principal))); }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(Principal principal, @PathVariable @Positive long id) { service.markRead(user(principal), id); }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead(Principal principal) { service.markAllRead(user(principal)); }

    private UUID user(Principal principal) {
        if (principal == null || principal.getName() == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try { return UUID.fromString(principal.getName()); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid user identity"); }
    }
}
