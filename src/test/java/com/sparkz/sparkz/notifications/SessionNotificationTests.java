package com.sparkz.sparkz.notifications;

import com.jayway.jsonpath.JsonPath;
import com.sparkz.sparkz.matching.MatchOperations;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Mailbox alerts for learning session proposals and responses. A teaches Java to B. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SessionNotificationTests {
    static final UUID A = new UUID(0, 1), B = new UUID(0, 2);
    static final OffsetDateTime START = OffsetDateTime.now(ZoneOffset.UTC).plusDays(2).truncatedTo(ChronoUnit.SECONDS);
    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;
    @Autowired MatchOperations matches;
    @Autowired NotificationService notifications;
    long matchId;

    @BeforeEach void acceptedMatch() {
        db.sql("update profiles set username = 'Alex' where user_id = :a").param("a", A).update();
        db.sql("update profiles set username = 'Sam' where user_id = :b").param("b", B).update();
        var match = matches.sendRequest(A, B, 1);
        matches.acceptRequest(B, match.id());
        matchId = match.id();
        db.sql("update notifications set is_read = true").update(); // Start each test with an empty inbox.
    }

    @Test void proposingPutsAnUnreadSessionAlertInTheOtherPersonsMailbox() throws Exception {
        long session = propose(A);
        assertThat(notifications.unreadCount(B)).isEqualTo(1);
        assertThat(notifications.unreadCount(A)).isZero();
        mvc.perform(get("/api/notifications").with(user(B.toString())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].notifEventType").value("session_received"))
            .andExpect(jsonPath("$[0].message").value("Alex proposed a learning session for Java."))
            .andExpect(jsonPath("$[0].learningSessionId").value(session))
            .andExpect(jsonPath("$[0].matchRequestId").doesNotExist())
            .andExpect(jsonPath("$[0].status").value("Pending"))
            .andExpect(jsonPath("$[0].direction").value("incoming"))
            .andExpect(jsonPath("$[0].canRespond").value(true))
            .andExpect(jsonPath("$[0].sessionStart").value(START.toInstant().toString()));
    }

    @Test void theLearnerCanProposeToo() throws Exception {
        propose(B);
        assertThat(notifications.mailbox(A).get(0).message()).isEqualTo("Sam proposed a learning session for Java.");
        assertThat(notifications.mailbox(A).get(0).canRespond()).isTrue();
    }

    @Test void acceptingNotifiesTheProposerAndClearsTheResponderAlert() throws Exception {
        long session = propose(A);
        change(B, session, "accepted").andExpect(status().isOk());
        assertThat(notifications.unreadCount(B)).isZero();
        Notification alert = notifications.mailbox(A).get(0);
        assertThat(alert.notifEventType()).isEqualTo("session_accepted");
        assertThat(alert.message()).isEqualTo("Sam accepted your learning session for Java.");
        assertThat(alert.direction()).isEqualTo("outgoing");
        assertThat(alert.status()).isEqualTo("Accepted");
        assertThat(alert.canRespond()).isFalse();
    }

    @Test void decliningNotifiesTheProposer() throws Exception {
        long session = propose(A);
        change(B, session, "declined").andExpect(status().isOk());
        assertThat(notifications.mailbox(A).get(0).message()).isEqualTo("Sam declined your learning session for Java.");
        assertThat(notifications.unreadCount(B)).isZero();
    }

    @Test void cancelingNotifiesTheOtherPersonEitherWay() throws Exception {
        long pending = propose(A);
        change(A, pending, "canceled").andExpect(status().isOk());
        assertThat(notifications.unreadCount(B)).isEqualTo(1); // Their invitation alert is read; the cancel is new.
        assertThat(notifications.mailbox(B).get(0).message()).isEqualTo("Alex canceled the learning session for Java.");

        long accepted = propose(A);
        change(B, accepted, "accepted").andExpect(status().isOk());
        db.sql("update notifications set is_read = true where recipient_id = :a").param("a", A).update();
        change(B, accepted, "canceled").andExpect(status().isOk());
        assertThat(notifications.mailbox(A).get(0).notifEventType()).isEqualTo("session_canceled");
        assertThat(notifications.mailbox(A).get(0).message()).isEqualTo("Sam canceled the learning session for Java.");
    }

    @Test void rejectedChangesCreateNoAlerts() throws Exception {
        long session = propose(A);
        long before = count();
        change(A, session, "accepted").andExpect(status().isForbidden()); // Proposers cannot accept their own.
        change(B, session, "pending").andExpect(status().isBadRequest());
        assertThat(count()).isEqualTo(before);
    }

    /** valid_notification_reference: session alerts must leave match_request_id empty. */
    @Test void sessionAlertsOnlyReferenceTheSession() throws Exception {
        long session = propose(A);
        change(B, session, "declined").andExpect(status().isOk());
        assertThat(db.sql("""
            select count(*) from notifications
            where event_type like 'session_%' and (match_request_id is not null or learning_session_id <> :id)
            """).param("id", session).query(Long.class).single()).isZero();
    }

    private long count() { return db.sql("select count(*) from notifications").query(Long.class).single(); }

    private long propose(UUID actor) throws Exception {
        String body = "{\"matchRequestId\":" + matchId + ",\"teacherId\":\"" + A + "\",\"scheduledStart\":\"" + START
            + "\",\"scheduledEnd\":\"" + START.plusHours(1) + "\",\"mode\":\"online\",\"meetingUrl\":\"https://meet.example.test/sparkz\"}";
        String json = mvc.perform(post("/api/learning-sessions").with(user(actor.toString())).with(csrf())
                .contentType("application/json").content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.<Number>read(json, "$.id").longValue();
    }

    private ResultActions change(UUID actor, long id, String state) throws Exception {
        return mvc.perform(patch("/api/learning-sessions/" + id).with(user(actor.toString())).with(csrf())
            .contentType("application/json").content("{\"status\":\"" + state + "\"}"));
    }
}
