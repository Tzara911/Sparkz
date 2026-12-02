package com.sparkz.sparkz.notifications;

import java.time.Instant;

/**
 * One Mailbox entry for the current user (SRS Notification class).
 * The diagram's {@code recipients: List<User>} is stored as one row per recipient,
 * so a single entry always belongs to exactly one user. Each entry is about either a
 * match request or a learning session; the Mailbox only points to the page where the
 * user responds (Match requests or Sessions).
 *
 * @param status       live status of the linked request/session (Pending, Accepted, Declined, Canceled), or null
 * @param direction    "incoming" if the reader received the request/proposal, "outgoing" if they sent it, or null;
 *                     picks the tab the Mailbox links to
 * @param canRespond   true while the reader still needs to accept or decline it
 * @param sessionStart scheduled start of the linked learning session, or null
 */
public record Notification(long notificationId, String notifEventType, String message, boolean read,
                           Instant timeSent, Long matchRequestId, Long learningSessionId,
                           String status, String direction, boolean canRespond, Instant sessionStart) {}
