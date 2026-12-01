package com.sparkz.sparkz.blocked;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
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
class BlockedUserTests {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;

    @Test
    void userCanBlockListAndUnblockAnotherUser() throws Exception {
        mvc.perform(post("/api/blocked-users/" + B).with(user(A.toString())).with(csrf()))
            .andExpect(status().isNoContent());

        mvc.perform(get("/api/blocked-users").with(user(A.toString())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].userId").value(B.toString()));

        mvc.perform(get("/api/discovery/" + B).with(user(A.toString())))
            .andExpect(status().isNotFound());

        mvc.perform(delete("/api/blocked-users/" + B).with(user(A.toString())).with(csrf()))
            .andExpect(status().isNoContent());

        mvc.perform(get("/api/blocked-users").with(user(A.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void userCannotBlockThemselfOrAnotherUsersBlock() throws Exception {
        mvc.perform(post("/api/blocked-users/" + A).with(user(A.toString())).with(csrf()))
            .andExpect(status().isBadRequest());

        db.sql("insert into blocked_users(blocker_id, blocked_id) values (:b, :a)")
            .param("a", A).param("b", B).update();

        mvc.perform(delete("/api/blocked-users/" + B).with(user(A.toString())).with(csrf()))
            .andExpect(status().isNoContent());

        org.assertj.core.api.Assertions.assertThat(db.sql(
            "select count(*) from blocked_users where blocker_id=:b and blocked_id=:a")
            .param("a", A).param("b", B).query(Long.class).single()).isEqualTo(1L);
    }
}
