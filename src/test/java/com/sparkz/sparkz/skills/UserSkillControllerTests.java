package com.sparkz.sparkz.skills;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.assertj.core.api.Assertions.assertThat;

import com.sparkz.sparkz.profiles.LocalLoginConfig;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confirms a user can view, add, and remove their own teach/learn skills,
 * and only their own - same self-only-by-construction pattern as
 * ProfileControllerTests. @Transactional for the same reason as there: roll
 * back writes so tests don't permanently change the shared demo data.
 */
@SpringBootTest(properties = "spring.sql.init.data-locations=classpath:db/profile-skill-data.sql")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UserSkillControllerTests {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcClient jdbcClient;

    @Test
    void returnsTheAuthenticatedUsersOwnSkills() throws Exception {
        // Seeded in db/profile-skill-data.sql: demo_learner (user 2) learns Guitar (1) and Python (3).
        mockMvc
            .perform(get("/api/profiles/me/skills").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[?(@.skillName == 'Guitar' && @.skillType == 'learn')]").exists())
            .andExpect(jsonPath("$[?(@.skillName == 'Python' && @.skillType == 'learn')]").exists());
    }

    @Test
    void addingASkillShowsUpInTheOwnersListButNotAnotherUsers() throws Exception {
        // Chess is skill id 4. Demo user 1 (the teacher) adds it as something they teach.
        mockMvc
            .perform(put("/api/profiles/me/skills/4/teach").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isNoContent());

        mockMvc
            .perform(get("/api/profiles/me/skills").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.skillName == 'Chess' && @.skillType == 'teach')]").exists());

        // Demo user 2 never asked for Chess, so it shouldn't appear for them.
        mockMvc
            .perform(get("/api/profiles/me/skills").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.skillName == 'Chess')]").doesNotExist());
    }

    @Test
    void addingTheSameSkillTwiceIsHarmless() throws Exception {
        mockMvc
            .perform(put("/api/profiles/me/skills/4/teach").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isNoContent());
        mockMvc
            .perform(put("/api/profiles/me/skills/4/teach").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isNoContent());

        mockMvc
            .perform(get("/api/profiles/me/skills").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2)); // original Guitar/teach + the new Chess/teach, not duplicated
    }

    @Test
    void rejectsAnInvalidSkillType() throws Exception {
        mockMvc
            .perform(put("/api/profiles/me/skills/4/mentor").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsASkillIdThatDoesNotExist() throws Exception {
        mockMvc
            .perform(put("/api/profiles/me/skills/999/teach").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isNotFound());
    }

    @Test
    void removingASkillTakesItOffTheOwnersList() throws Exception {
        mockMvc
            .perform(delete("/api/profiles/me/skills/1/teach").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isNoContent());

        mockMvc
            .perform(get("/api/profiles/me/skills").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void removingASkillThatIsNotThereIsStillSuccessful() throws Exception {
        mockMvc
            .perform(delete("/api/profiles/me/skills/5/learn").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isNoContent());
    }

    // ---- The account's learn / teach / both choice is enforced by the server, not just the page ----

    private void setUser1(String column, String value) {
        jdbcClient.sql("UPDATE profiles SET " + column + " = :value WHERE user_id = :id")
            .param("value", value).param("id", UUID.fromString(LocalLoginConfig.DEMO_USER_1)).update();
    }

    private ResultActions addForUser1(String skillType) throws Exception {
        return mockMvc.perform(put("/api/profiles/me/skills/4/" + skillType)
            .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()));
    }

    private ResultActions removeForUser1(String skillType) throws Exception {
        return mockMvc.perform(delete("/api/profiles/me/skills/1/" + skillType)
            .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()));
    }

    private List<String> skillsOfUser1() {
        return jdbcClient.sql("SELECT CAST(skill_id AS VARCHAR) || ':' || skill_type FROM user_skills WHERE user_id = :id ORDER BY 1")
            .param("id", UUID.fromString(LocalLoginConfig.DEMO_USER_1)).query(String.class).list();
    }

    @Test
    void aTeachOnlyAccountCanAddTeachingSkillsButNotLearningSkills() throws Exception {
        setUser1("user_type", "teacher");
        addForUser1("teach").andExpect(status().isNoContent());
        addForUser1("learn").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("teach only")));
        assertThat(skillsOfUser1()).containsExactly("1:teach", "4:teach");
    }

    @Test
    void aLearnOnlyAccountCanAddLearningSkillsButNotTeachingSkills() throws Exception {
        setUser1("user_type", "student");
        addForUser1("learn").andExpect(status().isNoContent());
        addForUser1("teach").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("learn only")));
        assertThat(skillsOfUser1()).containsExactly("1:teach", "4:learn");
    }

    @Test
    void aTeachAndLearnAccountCanAddEitherType() throws Exception {
        setUser1("user_type", "both");
        addForUser1("teach").andExpect(status().isNoContent());
        addForUser1("learn").andExpect(status().isNoContent());
        assertThat(skillsOfUser1()).containsExactly("1:teach", "4:learn", "4:teach");
    }

    @Test
    void anAccountThatHasNotChosenATypeYetCanAddEitherType() throws Exception {
        // The seeded demo users have not done onboarding, so user_type is still null.
        addForUser1("teach").andExpect(status().isNoContent());
        addForUser1("learn").andExpect(status().isNoContent());
        assertThat(skillsOfUser1()).containsExactly("1:teach", "4:learn", "4:teach");
    }

    @Test
    void anInvalidSkillTypeIsStillRejectedForEveryAccountType() throws Exception {
        for (String type : new String[] {"teacher", "student", "both"}) {
            setUser1("user_type", type);
            addForUser1("mentor").andExpect(status().isBadRequest());
        }
    }

    @Test
    void anAccountCanStillRemoveASkillOfTheOtherType() throws Exception {
        // Removing never makes the lists inconsistent, so it is allowed for any type.
        setUser1("user_type", "student");
        removeForUser1("teach").andExpect(status().isNoContent());
        assertThat(skillsOfUser1()).isEmpty();
    }

    // ---- A deactivated account cannot change its skills until it is reactivated ----

    @Test
    void aDeactivatedAccountCannotAddOrRemoveSkills() throws Exception {
        setUser1("account_status", "deactivated");
        addForUser1("teach").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("deactivated")));
        removeForUser1("teach").andExpect(status().isForbidden());
        assertThat(skillsOfUser1()).containsExactly("1:teach");
        // Viewing still works.
        mockMvc.perform(get("/api/profiles/me/skills").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void aReactivatedAccountCanChangeSkillsAgain() throws Exception {
        mockMvc.perform(put("/api/profiles/me/deactivate").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk());
        addForUser1("teach").andExpect(status().isForbidden());
        mockMvc.perform(put("/api/profiles/me/activate").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk());
        addForUser1("teach").andExpect(status().isNoContent());
        removeForUser1("teach").andExpect(status().isNoContent());
        assertThat(skillsOfUser1()).containsExactly("4:teach");
    }
}
