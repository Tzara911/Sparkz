package com.sparkz.sparkz.notifications;

import com.sparkz.sparkz.matching.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:notifications;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationTests {
    static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    @Autowired MatchOperations matches;
    @Autowired NotificationService notifications;
    @Autowired JdbcClient db;
    @Autowired MockMvc mvc;

    @BeforeEach
    void reset() {
        db.sql("delete from notifications").update();
        db.sql("delete from reviews").update();
        db.sql("delete from learning_sessions").update();
        db.sql("delete from match_requests").update();
        db.sql("update profiles set username = 'Alex' where user_id = :a").param("a", A).update();
        db.sql("update profiles set username = 'Sam' where user_id = :b").param("b", B).update();
    }

    @Test void sendingARequestPutsAnUnreadAlertInTheReceiversMailbox() throws Exception {
        MatchRequest request = matches.sendRequest(A, B, 1);
        assertThat(notifications.unreadCount(B)).isEqualTo(1);
        assertThat(notifications.unreadCount(A)).isZero();
        mvc.perform(get("/api/notifications/unread-count").with(user(B.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(1));
        mvc.perform(get("/api/notifications").with(user(B.toString())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].message").value("Alex sent you a match request for Java."))
            .andExpect(jsonPath("$[0].notifEventType").value("match_received"))
            .andExpect(jsonPath("$[0].read").value(false))
            .andExpect(jsonPath("$[0].matchRequestId").value(request.id()))
            .andExpect(jsonPath("$[0].status").value("Pending"))
            .andExpect(jsonPath("$[0].direction").value("incoming"))
            .andExpect(jsonPath("$[0].canRespond").value(true));
        mvc.perform(get("/api/notifications").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void acceptingNotifiesTheSenderAndClearsTheReceiversAlert() throws Exception {
        MatchRequest request = matches.sendRequest(A, B, 1);
        matches.acceptRequest(B, request.id());
        assertThat(notifications.unreadCount(B)).isZero();
        assertThat(notifications.unreadCount(A)).isEqualTo(1);
        mvc.perform(get("/api/notifications").with(user(A.toString())))
            .andExpect(jsonPath("$[0].message").value("Sam accepted your match request for Java."))
            .andExpect(jsonPath("$[0].status").value("Accepted"))
            .andExpect(jsonPath("$[0].direction").value("outgoing"))
            .andExpect(jsonPath("$[0].canRespond").value(false));
        mvc.perform(get("/api/notifications").with(user(B.toString())))
            .andExpect(jsonPath("$[0].read").value(true)).andExpect(jsonPath("$[0].canRespond").value(false));
    }

    @Test void decliningAndCancelingAlsoNotify() {
        MatchRequest first = matches.sendRequest(A, B, 1);
        matches.declineRequest(B, first.id());
        assertThat(notifications.mailbox(A).get(0).message()).isEqualTo("Sam declined your match request for Java.");

        MatchRequest second = matches.sendRequest(A, B, 1);
        matches.cancelRequest(A, second.id());
        assertThat(notifications.unreadCount(B)).isEqualTo(1);
        assertThat(notifications.mailbox(B).get(0).message()).isEqualTo("Alex canceled their match request for Java.");
    }

    /** The live Supabase table only accepts these event types (valid_notification_event). */
    @Test void storesTheEventTypesSupabaseAccepts() {
        MatchRequest first = matches.sendRequest(A, B, 1);
        matches.acceptRequest(B, first.id());
        db.sql("update match_requests set status = 'canceled' where request_id = :id").param("id", first.id()).update();
        MatchRequest second = matches.sendRequest(B, A, 1);
        matches.declineRequest(A, second.id());
        MatchRequest third = matches.sendRequest(A, B, 1);
        matches.cancelRequest(A, third.id());
        assertThat(db.sql("select distinct event_type from notifications order by event_type").query(String.class).list())
            .containsExactly("match_accepted", "match_canceled", "match_declined", "match_received");
    }

    @Test void failedMatchActionsCreateNoAlerts() {
        assertThatThrownBy(() -> matches.sendRequest(A, A, 1)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> matches.sendRequest(A, B, 999)).isInstanceOf(RuntimeException.class);
        assertThat(db.sql("select count(*) from notifications").query(Long.class).single()).isZero();
    }

    @Test void usersCanOnlyMarkTheirOwnAlertsRead() throws Exception {
        matches.sendRequest(A, B, 1);
        long id = notifications.mailbox(B).get(0).notificationId();
        mvc.perform(post("/api/notifications/" + id + "/read").with(user(A.toString())).with(csrf()))
            .andExpect(status().isNotFound());
        assertThat(notifications.unreadCount(B)).isEqualTo(1);
        mvc.perform(post("/api/notifications/" + id + "/read").with(user(B.toString())).with(csrf()))
            .andExpect(status().isNoContent());
        assertThat(notifications.unreadCount(B)).isZero();
        mvc.perform(post("/api/notifications/" + id + "/read").with(user(B.toString())).with(csrf()))
            .andExpect(status().isNoContent()); // Marking twice is harmless.
    }

    @Test void markAllReadOnlyAffectsTheCurrentUser() throws Exception {
        MatchRequest request = matches.sendRequest(A, B, 1);
        matches.cancelRequest(A, request.id());
        matches.sendRequest(B, A, 1);
        assertThat(notifications.unreadCount(B)).isEqualTo(1);
        assertThat(notifications.unreadCount(A)).isEqualTo(1);
        mvc.perform(post("/api/notifications/read-all").with(user(B.toString())).with(csrf()))
            .andExpect(status().isNoContent());
        assertThat(notifications.unreadCount(B)).isZero();
        assertThat(notifications.unreadCount(A)).isEqualTo(1);
    }

    /** Guards LocalMatchSecurity's permit list: the Mailbox page loads like every other page in local mode. */
    @Test void mailboxPageIsPublicInLocalMode() throws Exception {
        for (String path : java.util.List.of("/mailbox.html", "/mailbox.js", "/mailbox.css"))
            mvc.perform(get(path)).andExpect(status().isOk());
    }

    @Test void requiresAuthenticationAndCsrf() throws Exception {
        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notifications/unread-count")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/notifications/read-all").with(user(B.toString()))).andExpect(status().isForbidden());
    }
}
