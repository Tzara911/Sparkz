package com.sparkz.sparkz.reviews;

import java.util.UUID;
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

    @Test void eligibleParticipantRatesTheOtherAndCannotRateTwice() throws Exception {
        mvc.perform(get("/api/reviews/sessions/1").with(user(LEARNER.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(true));
        mvc.perform(post("/api/reviews/sessions/1").with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":5,\"comments\":\"Helpful\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.targetUid").value(TEACHER.toString()))
            .andExpect(jsonPath("$.reviewType").value("teacher"));
        mvc.perform(post("/api/reviews/sessions/1").with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":4}"))
            .andExpect(status().isConflict());
        mvc.perform(get("/api/reviews/sessions/1").with(user(LEARNER.toString())))
            .andExpect(jsonPath("$.eligible").value(false)).andExpect(jsonPath("$.review.score").value(5));
    }

    @Test void teacherRatingLearnerIsRecordedAsStudentRating() throws Exception {
        mvc.perform(post("/api/reviews/sessions/1").with(user(TEACHER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":3}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.targetUid").value(LEARNER.toString()))
            .andExpect(jsonPath("$.reviewType").value("student"));
    }

    @Test void nonParticipantsAndInvalidScoresAreRejected() throws Exception {
        mvc.perform(get("/api/reviews/sessions/1").with(user(OTHER.toString()))).andExpect(status().isNotFound());
        mvc.perform(post("/api/reviews/sessions/1").with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":6}"))
            .andExpect(status().isBadRequest());
        db.sql("update learning_sessions set status='canceled' where session_id=1").update();
        mvc.perform(post("/api/reviews/sessions/1").with(user(LEARNER.toString())).with(csrf())
                .contentType("application/json").content("{\"score\":4}"))
            .andExpect(status().isConflict());
    }
}
