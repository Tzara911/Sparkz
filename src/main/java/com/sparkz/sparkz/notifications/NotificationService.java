package com.sparkz.sparkz.notifications;

import com.sparkz.sparkz.matching.MatchRequest;
import com.sparkz.sparkz.matching.MatchStatus;
import com.sparkz.sparkz.sessions.LearningSession;
import com.sparkz.sparkz.sessions.SessionStatus;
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
 * Match-request and learning-session events produce notifications; users cannot send custom messages.
 */
@Service
public class NotificationService {
    private static final int MAILBOX_LIMIT = 100;
    private final NotificationStore store;

    public NotificationService(NotificationStore store) { this.store = store; }

    /** event_type values allowed by the Supabase valid_notification_event check constraint. */
    static String matchEventType(MatchStatus status) {
        return switch (status) {
            case Pending -> "match_received";
            case Accepted -> "match_accepted";
            case Declined -> "match_declined";
            case Canceled -> "match_canceled";
        };
    }

    /** Session event types use the stored status: session_received/accepted/declined/canceled. */
    static String sessionEventType(LearningSession session) {
        return switch (session.status()) {
            case PENDING -> "session_received";
            case ACCEPTED -> "session_accepted";
            case DECLINED -> "session_declined";
            case CANCELED -> "session_canceled";
        };
    }

    /**
     * SRS sendNotification. The diagram passes a notificationID; here the database assigns it,
     * and eventKey identifies the event instead, so one event can never be delivered twice.
     * Exactly one of matchRequestId / learningSessionId is given.
     * Joins the caller's transaction, so the alert and the change it reports commit together.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean sendNotification(UUID user, String notifEventType, Long matchRequestId, Long learningSessionId,
                                    String message, UUID eventKey) {
        return store.insert(user, notifEventType, message, matchRequestId, learningSessionId, eventKey, Instant.now()) == 1;
    }

    /** Delivers the Mailbox alert for a match request that was just created or changed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void matchRequestChanged(MatchRequest request) {
        String skill = store.skillName(request.skillId()).orElse("a skill");
        String sender = name(request.senderId()), receiver = name(request.receiverId());
        UUID key = eventKey("match_request", request.id(), request.status().databaseValue());
        String type = matchEventType(request.status());
        switch (request.status()) {
            case Pending -> sendNotification(request.receiverId(), type, request.id(), null,
                sender + " sent you a match request for " + skill + ".", key);
            case Accepted, Declined -> {
                // The receiver acted on it, so their "new request" alert no longer needs attention.
                store.markRequestRead(request.receiverId(), request.id());
                sendNotification(request.senderId(), type, request.id(), null, receiver + " "
                    + request.status().databaseValue() + " your match request for " + skill + ".", key);
            }
            case Canceled -> {
                store.markRequestRead(request.receiverId(), request.id());
                sendNotification(request.receiverId(), type, request.id(), null,
                    sender + " canceled their match request for " + skill + ".", key);
            }
        }
    }

    /**
     * Delivers the Mailbox alert for a learning session that was just proposed or changed.
     * The alert always goes to the participant who did not act; the session's date and time
     * are shown live by the Mailbox, in the reader's own time zone.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void learningSessionChanged(LearningSession session, UUID actor) {
        UUID other = actor.equals(session.teacherId()) ? session.learnerId() : session.teacherId();
        String who = name(actor), skill = store.sessionSkillName(session.id()).orElse("a skill");
        UUID key = eventKey("learning_session", session.id(), session.status().value());
        String type = sessionEventType(session);
        String message = switch (session.status()) {
            case PENDING -> who + " proposed a learning session for " + skill + ".";
            case ACCEPTED, DECLINED -> who + " " + session.status().value() + " your learning session for " + skill + ".";
            case CANCELED -> who + " canceled the learning session for " + skill + ".";
        };
        // The actor has dealt with this session, so their own unread alerts about it are done.
        if (session.status() != SessionStatus.PENDING) store.markSessionRead(actor, session.id());
        // A canceled session needs nothing more from the other person either: only the cancel alert stays unread.
        if (session.status() == SessionStatus.CANCELED) store.markSessionRead(other, session.id());
        sendNotification(other, type, null, session.id(), message, key);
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

    private static UUID eventKey(String subject, long id, String status) {
        return UUID.nameUUIDFromBytes((subject + ":" + id + ":" + status).getBytes(StandardCharsets.UTF_8));
    }
}
