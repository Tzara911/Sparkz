package com.sparkz.sparkz.reviews;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ReviewTests {
    static final UUID TEACHER = new UUID(0, 1), LEARNER = new UUID(0, 2), OTHER = new UUID(0, 3);
    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;
    long sessionId;

    @BeforeEach void completedSession() {
        db.sql("insert into match_requests(sender_id, receiver_id, skill_id, status) values (:a,:b,1,'accepted')")
            .param("a", TEACHER).param("b", LEARNER).update();
        long matchId = db.sql("select max(request_id) from match_requests").query(Long.class).single();
        db.sql("""
            insert into learning_sessions(match_request_id, proposed_by, teacher_id, learner_id,
                scheduled_start, scheduled_end, mode, status)
            values (:match, :teacher, :teacher, :learner,
                current_timestamp - interval '3' hour, current_timestamp - interval '2' hour,
                'online', 'accepted')
            """).param("match", matchId).param("teacher", TEACHER).param("learner", LEARNER).update();
        sessionId = db.sql("select max(session_id) from learning_sessions").query(Long.class).single();
    }

    @Test void eligibleParticipantRatesTheOtherAndCannotRateTwice() throws Exception {
        mvc.perform(get(path()).with(user(LEARNER.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(true));
        mvc.perform(post(path()).with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":5,\"comments\":\"Helpful\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.targetUid").value(TEACHER.toString()))
            .andExpect(jsonPath("$.reviewType").value("teacher"));
        mvc.perform(post(path()).with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":4}"))
            .andExpect(status().isConflict());
        mvc.perform(get(path()).with(user(LEARNER.toString())))
            .andExpect(jsonPath("$.eligible").value(false)).andExpect(jsonPath("$.review.score").value(5));
    }

    @Test void teacherRatingLearnerIsRecordedAsStudentRating() throws Exception {
        mvc.perform(post(path()).with(user(TEACHER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":3}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.targetUid").value(LEARNER.toString()))
            .andExpect(jsonPath("$.reviewType").value("student"));
    }

    @Test void nonParticipantsAndInvalidScoresAreRejected() throws Exception {
        mvc.perform(get(path()).with(user(OTHER.toString()))).andExpect(status().isNotFound());
        mvc.perform(post(path()).with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":6}"))
            .andExpect(status().isBadRequest());
        db.sql("update learning_sessions set status='canceled' where session_id=:id").param("id", sessionId).update();
        mvc.perform(post(path()).with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":4}"))
            .andExpect(status().isConflict());
    }

    private String path() { return "/api/reviews/sessions/" + sessionId; }
}
