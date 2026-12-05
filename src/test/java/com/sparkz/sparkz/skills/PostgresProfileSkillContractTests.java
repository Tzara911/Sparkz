package com.sparkz.sparkz.skills;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * Opt-in real PostgreSQL checks for the profile skill APIs, so the SQL is not only tested on H2
 * (H2 accepted the old MERGE ... KEY statement that failed on Supabase). Enabled and configured
 * exactly like PostgresMatchContractTests, so both classes share one Spring context and one run of
 * db/postgres-match-schema.sql. Use an empty, disposable loopback database:
 *
 * SPARKZ_POSTGRES_TEST_URL=jdbc:postgresql://127.0.0.1:55432/sparkz_test
 * SPARKZ_POSTGRES_TEST_PASSWORD=... bash mvnw -Dtest='Postgres*ContractTests' test
 *
 * Every test is rolled back, so nothing here changes the rows the matching tests rely on.
 */
@EnabledIfEnvironmentVariable(named = "SPARKZ_POSTGRES_TEST_URL",
    matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/sparkz_test")
@SpringBootTest(properties = {
    "spring.datasource.url=${SPARKZ_POSTGRES_TEST_URL}",
    "spring.datasource.username=${SPARKZ_POSTGRES_TEST_USERNAME:postgres}",
    "spring.datasource.password=${SPARKZ_POSTGRES_TEST_PASSWORD}",
    "spring.datasource.driver-class-name=org.postgresql.Driver",
    "spring.sql.init.schema-locations=classpath:db/postgres-match-schema.sql",
    "spring.sql.init.data-locations=",
    "spring.jpa.hibernate.ddl-auto=none"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class PostgresProfileSkillContractTests {
    // Seeded by db/postgres-match-schema.sql: two onboarded profiles and the skill "Java".
    private static final UUID A = new UUID(0, 1);
    private static final String LOGIN = A.toString(), PASSWORD = "local-demo";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient db;
    @Autowired UserSkillRepository repository;

    private long java;

    @BeforeEach void startFromNoSkills() {
        db.sql("delete from user_skills where user_id = :a").param("a", A).update();
        db.sql("update profiles set user_type = null, account_status = 'active' where user_id = :a").param("a", A).update();
        java = db.sql("select skill_id from skills where skill_name = 'Java'").query(Long.class).single();
    }

    private ResultActions add(long skill, String type) throws Exception {
        return mvc.perform(put("/api/profiles/me/skills/{id}/{type}", skill, type).with(httpBasic(LOGIN, PASSWORD)).with(csrf()));
    }

    private ResultActions remove(long skill, String type) throws Exception {
        return mvc.perform(delete("/api/profiles/me/skills/{id}/{type}", skill, type).with(httpBasic(LOGIN, PASSWORD)).with(csrf()));
    }

    private List<String> storedRows() {
        return db.sql("select skill_id || ':' || skill_type from user_skills where user_id = :a order by 1")
            .param("a", A).query(String.class).list();
    }

    @Test void addingASkillSavesItInUserSkillsAndReadsItBack() throws Exception {
        add(java, "teach").andExpect(status().isNoContent());
        assertThat(storedRows()).containsExactly(java + ":teach");
        mvc.perform(get("/api/profiles/me/skills").with(httpBasic(LOGIN, PASSWORD)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].skillId").value(java))
            .andExpect(jsonPath("$[0].skillName").value("Java"))
            .andExpect(jsonPath("$[0].skillType").value("teach"));
    }

    @Test void addingTheSameSkillTwiceKeepsOneRowOnPostgres() throws Exception {
        add(java, "learn").andExpect(status().isNoContent());
        add(java, "learn").andExpect(status().isNoContent());
        repository.add(A, java, "learn"); // ON CONFLICT DO NOTHING: no duplicate-key error.
        assertThat(storedRows()).containsExactly(java + ":learn");
    }

    @Test void teachAndLearnOfOneSkillAreSeparateRows() throws Exception {
        add(java, "teach").andExpect(status().isNoContent());
        add(java, "learn").andExpect(status().isNoContent());
        assertThat(storedRows()).containsExactly(java + ":learn", java + ":teach");
        remove(java, "teach").andExpect(status().isNoContent());
        assertThat(storedRows()).containsExactly(java + ":learn");
    }

    @Test void removingDeletesTheRowAndRemovingAgainIsHarmless() throws Exception {
        add(java, "teach").andExpect(status().isNoContent());
        remove(java, "teach").andExpect(status().isNoContent());
        remove(java, "teach").andExpect(status().isNoContent());
        assertThat(storedRows()).isEmpty();
    }

    @Test void userTypeAndAccountStatusRulesHoldOnPostgres() throws Exception {
        db.sql("update profiles set user_type = 'teacher' where user_id = :a").param("a", A).update();
        add(java, "learn").andExpect(status().isBadRequest());
        add(java, "teach").andExpect(status().isNoContent());
        db.sql("update profiles set account_status = 'deactivated' where user_id = :a").param("a", A).update();
        remove(java, "teach").andExpect(status().isForbidden());
        assertThat(storedRows()).containsExactly(java + ":teach");
    }

    @Test void validatedProfileFieldsRoundTripOnPostgres() throws Exception {
        mvc.perform(put("/api/profiles/me").with(httpBasic(LOGIN, PASSWORD)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"alex.pg\",\"email\":\"alex@example.com\",\"timeZone\":\"America/Chicago\","
                    + "\"avatarUrl\":\"https://example.com/alex.png\",\"dob\":\"2005-04-01\"}"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/profiles/me").with(httpBasic(LOGIN, PASSWORD)))
            .andExpect(jsonPath("$.username").value("alex.pg"))
            .andExpect(jsonPath("$.timeZone").value("America/Chicago"))
            .andExpect(jsonPath("$.avatarUrl").value("https://example.com/alex.png"))
            .andExpect(jsonPath("$.dob").value("2005-04-01"));
    }
}
