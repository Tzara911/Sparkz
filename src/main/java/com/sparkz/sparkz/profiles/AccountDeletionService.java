// Sparkz Group
// This file deletes a user's own Sparkz account.

package com.sparkz.sparkz.profiles;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.sparkz.sparkz.matching.MatchRequest;
import com.sparkz.sparkz.matching.MatchStatus;
import com.sparkz.sparkz.matching.MatchStore;
import com.sparkz.sparkz.notifications.NotificationService;
import com.sparkz.sparkz.sessions.LearningSession;
import com.sparkz.sparkz.sessions.LearningSessionStore;
import com.sparkz.sparkz.sessions.SessionStatus;

/**
 * SRS "Delete account": after the user confirms, the profile leaves browsing and matching and the
 * account can no longer be used. Everything happens in one transaction, so a failure deletes nothing.
 *
 * <ul>
 * <li>Upcoming sessions and pending match requests are canceled, and the other person is told why,
 *     before anything is removed.</li>
 * <li>The user's own data is deleted: profile, skills, availability, blocks, their Mailbox, and the
 *     reviews they received.</li>
 * <li>Shared history stays for the other person, with this user's id set to null (shown as
 *     "Deleted User"): match requests, learning sessions, and the reviews this user gave.
 *     History both people have now deleted is removed.</li>
 * <li>The sign-in itself is removed (see {@link AuthAccounts}).</li>
 * </ul>
 */
@Service
public class AccountDeletionService {

    /** What the user types to confirm. The server checks it, so no client can skip the confirmation. */
    public static final String CONFIRMATION = "DELETE";

    private final JdbcClient db;
    private final MatchStore matches;
    private final LearningSessionStore sessions;
    private final NotificationService notifications;
    private final AuthAccounts authAccounts;

    public AccountDeletionService(JdbcClient db, MatchStore matches, LearningSessionStore sessions,
                                  NotificationService notifications, AuthAccounts authAccounts) {
        this.db = db;
        this.matches = matches;
        this.sessions = sessions;
        this.notifications = notifications;
        this.authAccounts = authAccounts;
    }

    /** Returns false if the user has no profile (already deleted, or never created). */
    @Transactional
    public boolean deleteOwnAccount(UUID user, String confirmation) {
        if (!CONFIRMATION.equals(confirmation))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Type " + CONFIRMATION + " to confirm that you want to delete your account.");
        Instant now = Instant.now();

        // Lock this profile and everyone it has an upcoming session or pending request with, in user-id
        // order, before touching sessions or requests: matching and scheduling lock in that same order,
        // so their changes wait for this one instead of deadlocking with it.
        Set<UUID> involved = new HashSet<>(counterparts(user, now));
        involved.add(user);
        if (!matches.lockProfiles(involved).contains(user)) return false;

        // 1) Cancel what is still open and tell the other person, while this user's name is still readable.
        for (LearningSession session : sessions.upcomingFor(user, now)) {
            if (sessions.transition(session.id(), session.status(), SessionStatus.CANCELED, now) == 1)
                notifications.sessionCanceledByAccountDeletion(sessions.find(session.id()).orElseThrow(), user);
        }
        for (MatchRequest request : matches.pendingFor(user)) {
            if (matches.transition(request.id(), MatchStatus.Canceled, now) == 1)
                notifications.matchRequestCanceledByAccountDeletion(request, user);
        }

        // 2) Shared history the other person already deleted their side of: nobody is left to see it.
        //    (Its reviews go with it, by reviews.session_id ON DELETE CASCADE.)
        db.sql("""
            delete from learning_sessions
            where (teacher_id = :user and learner_id is null) or (learner_id = :user and teacher_id is null)
            """).param("user", user).update();
        db.sql("""
            delete from match_requests
            where ((sender_id = :user and receiver_id is null) or (receiver_id = :user and sender_id is null))
              and not exists (select 1 from learning_sessions s where s.match_request_id = match_requests.request_id)
            """).param("user", user).update();
        // proposed_by has no foreign key, so it is cleared here; teacher, learner, sender, receiver and
        // review author become null through ON DELETE SET NULL when the profile is deleted below.
        db.sql("update learning_sessions set proposed_by = null where proposed_by = :user").param("user", user).update();

        // 3) The user's own data. Deleted explicitly, so this does not depend on each table's ON DELETE setting.
        for (String sql : new String[] {
                "delete from notifications where recipient_id = :user",
                "delete from reviews where target_uid = :user",
                "delete from user_skills where user_id = :user",
                "delete from blocked_users where blocker_id = :user or blocked_id = :user",
                "delete from profile_available_slots where user_id = :user",
                "delete from profile_available_days where user_id = :user",
                "delete from profiles where user_id = :user" }) {
            db.sql(sql).param("user", user).update();
        }

        // 4) Last, the sign-in, so the account cannot be used again.
        authAccounts.delete(user);
        return true;
    }

    /** The other people in this user's upcoming sessions and pending requests (read without locking). */
    private Set<UUID> counterparts(UUID user, Instant now) {
        Set<UUID> others = new HashSet<>();
        db.sql("""
            select case when teacher_id = :user then learner_id else teacher_id end as other
            from learning_sessions
            where (teacher_id = :user or learner_id = :user) and status in ('pending', 'accepted')
              and scheduled_start > :now
            union
            select case when sender_id = :user then receiver_id else sender_id end as other
            from match_requests where (sender_id = :user or receiver_id = :user) and status = 'pending'
            """).param("user", user).param("now", Timestamp.from(now))
            .query((rs, row) -> rs.getObject("other", UUID.class)).list()
            .forEach(other -> { if (other != null) others.add(other); });
        return others;
    }
}
