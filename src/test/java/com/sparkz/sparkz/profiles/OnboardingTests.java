package com.sparkz.sparkz.profiles;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class OnboardingTests {
    static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    @Autowired JdbcClient db;
    @Autowired MockMvc mvc;

    @BeforeEach void freshUser() {
        // Seed rows use explicit ids; move the identity past them so newly added skills don't collide.
        db.sql("alter table skills alter column skill_id restart with 1000").update();
        // A starts like a brand-new sign-up: a bare profile row, nothing filled in.
        db.sql("delete from user_skills where user_id = :a").param("a", A).update();
        db.sql("update profiles set onboarding_completed = false, school_name = null, user_type = null where user_id = :a")
            .param("a", A).update();
        db.sql("insert into skills(skill_id, skill_name) values (30, 'Guitar'), (31, 'Spanish')").update();
    }

    String body(String type, String teach, String learn) {
        return """
            {"firstName":"Alex","lastName":"Smith","username":"alex_s","schoolName":"Demo University",
             "gradeYear":"Sophomore","userType":"%s","bio":"Hi!","timeZone":"America/Chicago",
             "availableDays":[1,3,3],"teachSkillIds":%s,"learnSkillIds":%s}
            """.formatted(type, teach, learn);
    }

    ResultActions submit(UUID user, String json) throws Exception {
        return mvc.perform(put("/api/profiles/me/onboarding").with(user(user.toString())).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test void savesEverythingAndMarksOnboardingComplete() throws Exception {
        submit(A, body("both", "[30]", "[31, 1]"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.onboardingCompleted").value(true))
            .andExpect(jsonPath("$.userType").value("both"))
            .andExpect(jsonPath("$.schoolName").value("Demo University"))
            .andExpect(jsonPath("$.gradeYear").value("Sophomore"));
        assertThat(db.sql("select cast(skill_id as varchar) || ':' || skill_type from user_skills where user_id = :a order by 1")
            .param("a", A).query(String.class).list()).containsExactly("1:learn", "30:teach", "31:learn");
        assertThat(db.sql("select day_of_week from profile_available_days where user_id = :a order by 1")
            .param("a", A).query(Integer.class).list()).containsExactly(1, 3);
    }

    @Test void keepsOnlyTheSkillListsForTheChosenType() throws Exception {
        submit(A, body("student", "[30]", "[1]")).andExpect(status().isOk())
            .andExpect(jsonPath("$.userType").value("student"));
        assertThat(db.sql("select cast(skill_id as varchar) || ':' || skill_type from user_skills where user_id = :a")
            .param("a", A).query(String.class).list()).containsExactly("1:learn");
    }

    /** Onboarding is one time only; afterwards answers are changed on My Profile. */
    @Test void secondSubmissionIsRefusedAndChangesNothing() throws Exception {
        submit(A, body("both", "[30]", "[31]")).andExpect(status().isOk());
        submit(A, body("student", "[]", "[1]").replace("alex_s", "someone_else")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("My Profile")));
        mvc.perform(get("/api/profiles/me").with(user(A.toString())))
            .andExpect(jsonPath("$.userType").value("both")).andExpect(jsonPath("$.username").value("alex_s"));
        assertThat(db.sql("select cast(skill_id as varchar) || ':' || skill_type from user_skills where user_id = :a order by 1")
            .param("a", A).query(String.class).list()).containsExactly("30:teach", "31:learn");
    }

    @Test void validatesAnswers() throws Exception {
        submit(A, body("mentor", "[30]", "[31]")).andExpect(status().isBadRequest());
        submit(A, body("teacher", "[]", "[]")).andExpect(status().isBadRequest());
        submit(A, body("student", "[]", "[]")).andExpect(status().isBadRequest());
        submit(A, body("both", "[30]", "[999]")).andExpect(status().isBadRequest());
        submit(A, body("both", "[30]", "[31]").replace("Demo University", "Elsewhere")).andExpect(status().isBadRequest());
        submit(A, body("both", "[30]", "[31]").replace("\"availableDays\":[1,3,3]", "\"availableDays\":[]")).andExpect(status().isBadRequest());
        submit(A, body("both", "[30]", "[31]").replace("[1,3,3]", "[8]")).andExpect(status().isBadRequest());
        submit(A, body("both", "[30]", "[31]").replace("America/Chicago", "Mars/Base")).andExpect(status().isBadRequest());
        assertThat(db.sql("select onboarding_completed from profiles where user_id = :a").param("a", A)
            .query(Boolean.class).single()).isFalse();
    }

    String withNewSkills(String type, String teachIds, String newTeach, String learnIds, String newLearn) {
        return body(type, teachIds, learnIds).replace("\"learnSkillIds\":",
            "\"newTeachSkills\":" + newTeach + ",\"newLearnSkills\":" + newLearn + ",\"learnSkillIds\":");
    }

    List<String> skillsOf(UUID user, String type) {
        return db.sql("""
            select s.skill_name from user_skills u join skills s on s.skill_id = u.skill_id
            where u.user_id = :u and u.skill_type = :t order by s.skill_name
            """).param("u", user).param("t", type).query(String.class).list();
    }

    @Test void typedSkillsReuseExistingOnesIgnoringCaseAndAddNewOnesCapitalized() throws Exception {
        long before = db.sql("select count(*) from skills").query(Long.class).single();
        submit(A, withNewSkills("both", "[]", "[\"  GUITAR \", \"machine   learning\"]", "[]", "[\"spanish\", \"UI/UX design\"]"))
            .andExpect(status().isOk());
        assertThat(skillsOf(A, "teach")).containsExactly("Guitar", "Machine Learning");
        assertThat(skillsOf(A, "learn")).containsExactly("Spanish", "UI/UX Design");
        // Only the two genuinely new skills were added to the catalog.
        assertThat(db.sql("select count(*) from skills").query(Long.class).single()).isEqualTo(before + 2);
        // A second user typing the same new skill in a different case gets the same row.
        // B starts out onboarded in the seed data, and onboarding is one time only, so reset B first.
        db.sql("update profiles set onboarding_completed = false where user_id = :b").param("b", B).update();
        submit(B, withNewSkills("student", "[]", "[]", "[]", "[\"MACHINE LEARNING\"]").replace("alex_s", "sam_b"))
            .andExpect(status().isOk());
        assertThat(skillsOf(B, "learn")).containsExactly("Machine Learning");
        assertThat(db.sql("select count(*) from skills").query(Long.class).single()).isEqualTo(before + 2);
    }

    @Test void rejectsBadTypedSkillNamesWithoutAddingAnything() throws Exception {
        long before = db.sql("select count(*) from skills").query(Long.class).single();
        submit(A, withNewSkills("both", "[30]", "[\"Cooking\"]", "[]", "[\"<script>\"]")).andExpect(status().isBadRequest());
        submit(A, withNewSkills("both", "[30]", "[]", "[]", "[\"" + "x".repeat(51) + "\"]")).andExpect(status().isBadRequest());
        submit(A, withNewSkills("both", "[30]", "[]", "[]", "[\"   \"]")).andExpect(status().isBadRequest());
        assertThat(db.sql("select count(*) from skills").query(Long.class).single()).isEqualTo(before);
    }

    @Test void displayNameCapitalizesEachWordAndKeepsAcronyms() {
        assertThat(com.sparkz.sparkz.skills.SkillCatalog.displayName("  intro to   SQL ")).isEqualTo("Intro To SQL");
        assertThat(com.sparkz.sparkz.skills.SkillCatalog.displayName("c++")).isEqualTo("C++");
        assertThat(com.sparkz.sparkz.skills.SkillCatalog.displayName("rock & roll")).isEqualTo("Rock & Roll");
    }

    @Test void takenUsernameIsAConflict() throws Exception {
        db.sql("update profiles set username = 'alex_s' where user_id = :b").param("b", B).update();
        submit(A, body("both", "[30]", "[31]")).andExpect(status().isConflict());
    }

    @Test void optionsListSupportedSchoolsAndTypes() throws Exception {
        mvc.perform(get("/api/profiles/me/onboarding/options").with(user(A.toString())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.schools[0]").value("Demo University"))
            .andExpect(jsonPath("$.userTypes.length()").value(3));
    }

    @Test void matchingIsBlockedUntilOnboardingIsDone() throws Exception {
        mvc.perform(post("/api/match-requests").with(user(A.toString())).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"receiverId\":\"" + B + "\",\"skillId\":1}"))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("onboarding")));
    }
}
