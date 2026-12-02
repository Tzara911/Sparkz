package com.sparkz.sparkz.notifications;

import com.sparkz.sparkz.matching.MatchRequest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Implements the SRS Notification responsibilities behind the Mailbox.
 * Only match-request events produce notifications for now; users cannot send custom messages.
 */
@Service
public class NotificationService {
    /** Stored event_type values in the Supabase notifications table. */
    public static final String MATCH_EVENT = "match";
    private static final int MAILBOX_LIMIT = 100;
    private final NotificationStore store;

    public NotificationService(NotificationStore store) { this.store = store; }

    /**
     * SRS sendNotification. The diagram passes a notificationID; here the database assigns it,
     * and eventKey identifies the event instead, so one event can never be delivered twice.
     * Joins the caller's transaction, so the alert and the request change commit together.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean sendNotification(UUID user, String notifEventType, long matchRequestId, String message, UUID eventKey) {
        return store.insert(user, notifEventType, message, matchRequestId, eventKey, Instant.now()) == 1;
    }

    /** Delivers the Mailbox alert for a match request that was just created or changed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void matchRequestChanged(MatchRequest request) {
        String skill = store.skillName(request.skillId()).orElse("a skill");
        String sender = name(request.senderId()), receiver = name(request.receiverId());
        UUID key = UUID.nameUUIDFromBytes(("match_request:" + request.id() + ":" + request.status().databaseValue())
            .getBytes(StandardCharsets.UTF_8));
        switch (request.status()) {
            case Pending -> sendNotification(request.receiverId(), MATCH_EVENT, request.id(),
                sender + " sent you a match request for " + skill + ".", key);
            case Accepted, Declined -> {
                // The receiver acted on it, so their "new request" alert no longer needs attention.
                store.markRequestRead(request.receiverId(), request.id());
                sendNotification(request.senderId(), MATCH_EVENT, request.id(), receiver + " "
                    + request.status().databaseValue() + " your match request for " + skill + ".", key);
            }
            case Canceled -> {
                store.markRequestRead(request.receiverId(), request.id());
                sendNotification(request.receiverId(), MATCH_EVENT, request.id(),
                    sender + " canceled their match request for " + skill + ".", key);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<Notification> mailbox(UUID user) { return store.list(user, MAILBOX_LIMIT); }

    @Transactional(readOnly = true)
    public long unreadCount(UUID user) { return store.unreadCount(user); }

    @Transactional
    public void markRead(UUID user, long notificationId) {
        if (!store.exists(user, notificationId))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found");
        store.markRead(user, notificationId);
    }

    @Transactional
    public void markAllRead(UUID user) { store.markAllRead(user); }

    private String name(UUID user) {
        return store.displayName(user).filter(name -> !name.isBlank()).orElse("A Sparkz member");
    }
}
