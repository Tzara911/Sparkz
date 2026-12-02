package com.sparkz.sparkz.notifications;

import java.time.Instant;

/**
 * One Mailbox entry for the current user (SRS Notification class).
 * The diagram's {@code recipients: List<User>} is stored as one row per recipient,
 * so a single entry always belongs to exactly one user.
 *
 * Responding to a request happens on the Match requests page; the Mailbox only points there.
 *
 * @param requestStatus    live status of the linked match request (Pending/Accepted/...), or null
 * @param requestDirection "incoming" if the reader received the request, "outgoing" if they sent it, or null;
 *                         picks the Match requests tab the Mailbox links to
 * @param canRespond       true when the reader is the request's receiver and it is still pending
 */
public record Notification(long notificationId, String notifEventType, String message, boolean read,
                           Instant timeSent, Long matchRequestId, String requestStatus,
                           String requestDirection, boolean canRespond) {}
