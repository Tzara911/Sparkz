package com.sparkz.sparkz.skills;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class PopularSkillTests {
    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;

    @Test void bothRankingsRequireLogin() throws Exception {
        for (String type : new String[]{"teach", "learn"}) {
            mvc.perform(get("/api/skills/popular/" + type)).andExpect(status().isUnauthorized());
        }
    }

    @Test void ranksEachRoleAcrossActiveProfilesAndLimitsTiesToTen() throws Exception {
        db.sql("delete from user_skills").update();
        UUID first = new UUID(0, 1), second = new UUID(0, 2), inactive = new UUID(0, 3);
        db.sql("update profiles set school_name = 'Another school' where user_id = ?").param(second).update();
        db.sql("insert into profiles(user_id, account_status) values (?, 'deactivated')").param(inactive).update();
        // Reverse the names relative to their IDs so the tie-break at tenth place is observable.
        for (int i = 0; i < 11; i++) {
            long id = 100 + i;
            db.sql("insert into skills(skill_id, skill_name) values (?, ?)").param(id)
                .param("Skill " + (char) ('K' - i)).update();
            db.sql("insert into user_skills values (?, ?, 'teach')").param(first).param(id).update();
        }
        db.sql("insert into user_skills values (?, 100, 'teach'), (?, 100, 'teach'), (?, 110, 'learn')")
            .param(second).param(inactive).param(first).update();

        mvc.perform(get("/api/skills/popular/teach").with(user(first.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(10))
            .andExpect(jsonPath("$[0].skillName").value("Skill K")).andExpect(jsonPath("$[0].userCount").value(2))
            .andExpect(jsonPath("$[1].skillName").value("Skill A")).andExpect(jsonPath("$[1].userCount").value(1))
            .andExpect(jsonPath("$[9].skillName").value("Skill I"));
        mvc.perform(get("/api/skills/popular/learn").with(user(first.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].skillName").value("Skill A")).andExpect(jsonPath("$[0].userCount").value(1));

        db.sql("delete from user_skills where skill_type = 'learn'").update();
        mvc.perform(get("/api/skills/popular/learn").with(user(first.toString())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }
}
