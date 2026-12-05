package com.sparkz.sparkz.profiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confirms GET/PUT /api/profiles/me only ever reads or writes the logged-in
 * user's own profile. Whoever is authenticated determines whose row is
 * affected - there's no parameter to target someone else's profile.
 *
 * @Transactional here means every test's database writes are rolled back
 * when the test method ends. That matters because the H2 database stays
 * open for the whole test run (DB_CLOSE_DELAY=-1 in the test datasource URL),
 * so without a rollback, the update test could permanently change the demo
 * data and break other tests depending on test execution order.
 */
@SpringBootTest(properties = "spring.sql.init.data-locations=classpath:db/profile-skill-data.sql")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProfileControllerTests {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    org.springframework.jdbc.core.simple.JdbcClient jdbcClient;

    @Test
    void returnsTheAuthenticatedUsersOwnProfile() throws Exception {
        mockMvc
            .perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.userId").value(LocalLoginConfig.DEMO_USER_1))
            .andExpect(jsonPath("$.username").value("demo_teacher"))
            .andExpect(jsonPath("$.accountStatus").value("active"));
    }

    @Test
    void differentUsersGetDifferentProfiles() throws Exception {
        mockMvc
            .perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.userId").value(LocalLoginConfig.DEMO_USER_2))
            .andExpect(jsonPath("$.username").value("demo_learner"));
    }

    @Test
    void updatesAndReturnsTheAuthenticatedUsersOwnProfile() throws Exception {
        String updatedProfileJson =
            """
            {
              "username": "lee_updated",
              "email": "lee.updated@example.com",
              "firstName": "Lee",
              "lastName": "Learner",
              "schoolName": "Demo University",
              "gradeYear": "12",
              "address": "123 Main St",
              "phone": "555-1234",
              "dob": "2008-05-01",
              "timeZone": "America/Chicago",
              "bio": "I love Python.",
              "avatarUrl": "https://example.com/avatar.png"
            }
            """;

        mockMvc
            .perform(
                put("/api/profiles/me")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(updatedProfileJson))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("lee_updated"))
            .andExpect(jsonPath("$.bio").value("I love Python."));

        // Fetching again proves the change was actually saved, not just echoed back.
        mockMvc
            .perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("lee_updated"));
    }

    @Test
    void updatingOwnProfileDoesNotAffectOtherUsers() throws Exception {
        String updatedProfileJson =
            """
            {
              "username": "teacher_updated",
              "email": "dana.updated@example.com",
              "firstName": "Dana",
              "lastName": "Teacher",
              "schoolName": "Demo University",
              "gradeYear": "12",
              "timeZone": "America/Chicago"
            }
            """;

        mockMvc
            .perform(
                put("/api/profiles/me")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(updatedProfileJson))
            .andExpect(status().isOk());

        mockMvc
            .perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("demo_learner"));
    }

    @Test
    void rejectsUpdateWithBlankUsername() throws Exception {
        String invalidProfileJson =
            """
            {
              "username": "",
              "email": "demo1@example.com"
            }
            """;

        mockMvc
            .perform(
                put("/api/profiles/me")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(invalidProfileJson))
            .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsUpdateWithAUsernameAlreadyTakenByAnotherUser() throws Exception {
        String takenUsernameJson =
            """
            {
              "username": "demo_teacher",
              "email": "lee.updated@example.com"
            }
            """;

        mockMvc
            .perform(
                put("/api/profiles/me")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(takenUsernameJson))
            .andExpect(status().isConflict());
    }

    @Test
    void deactivatesTheAuthenticatedUsersOwnAccount() throws Exception {
        mockMvc
            .perform(
                put("/api/profiles/me/deactivate")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountStatus").value("deactivated"));

        mockMvc
            .perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountStatus").value("deactivated"));
    }

    @Test
    void deactivatingIsIdempotent() throws Exception {
        mockMvc
            .perform(
                put("/api/profiles/me/deactivate")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk());

        mockMvc
            .perform(
                put("/api/profiles/me/deactivate")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountStatus").value("deactivated"));
    }

    @Test
    void reactivatesADeactivatedAccount() throws Exception {
        mockMvc
            .perform(
                put("/api/profiles/me/deactivate")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk());

        mockMvc
            .perform(
                put("/api/profiles/me/activate")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountStatus").value("active"));
    }

    @Test
    void deactivatingOwnAccountDoesNotAffectOtherUsers() throws Exception {
        mockMvc
            .perform(
                put("/api/profiles/me/deactivate")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo")).with(csrf()))
            .andExpect(status().isOk());

        mockMvc
            .perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.accountStatus").value("active"));
    }

    /** Onboarding is only completed by the questionnaire (OnboardingService), never by profile edits. */
    @Test
    void editingTheProfileNeverCompletesOnboarding() throws Exception {
        jdbcClient.sql("UPDATE profiles SET onboarding_completed = false WHERE user_id = :id")
            .param("id", java.util.UUID.fromString(LocalLoginConfig.DEMO_USER_2)).update();
        String everyFieldFilledJson =
            """
            {
              "username": "lee_updated",
              "email": "lee.updated@example.com",
              "firstName": "Lee",
              "lastName": "Learner",
              "schoolName": "Demo University",
              "gradeYear": "12",
              "address": "123 Main St",
              "phone": "555-1234",
              "dob": "2008-05-01",
              "timeZone": "America/Chicago",
              "bio": "I love Python.",
              "avatarUrl": "https://example.com/avatar.png"
            }
            """;

        mockMvc
            .perform(
                put("/api/profiles/me")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(everyFieldFilledJson))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.onboardingCompleted").value(false));
    }

    @Test
    void editingTheProfileDoesNotUndoCompletedOnboarding() throws Exception {
        jdbcClient.sql("UPDATE profiles SET onboarding_completed = true WHERE user_id = :id")
            .param("id", java.util.UUID.fromString(LocalLoginConfig.DEMO_USER_2)).update();
        String sparseProfileJson =
            """
            {
              "username": "lee_updated",
              "email": "lee.updated@example.com"
            }
            """;

        mockMvc
            .perform(
                put("/api/profiles/me")
                    .with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(sparseProfileJson))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.onboardingCompleted").value(true));
    }

    // My Profile is where onboarding answers are changed after the one-time questionnaire.

    private org.springframework.test.web.servlet.ResultActions saveProfile(String extraJson) throws Exception {
        return mockMvc.perform(put("/api/profiles/me")
            .with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"lee_updated\",\"email\":\"lee.updated@example.com\"" + extraJson + "}"));
    }

    @Test
    void changesLearnTeachOrBoth() throws Exception {
        saveProfile(",\"userType\":\"both\"").andExpect(status().isOk()).andExpect(jsonPath("$.userType").value("both"));
        saveProfile(",\"userType\":\"teacher\"").andExpect(status().isOk()).andExpect(jsonPath("$.userType").value("teacher"));
        // Leaving it out keeps the current choice, so older clients can't wipe it.
        saveProfile("").andExpect(status().isOk()).andExpect(jsonPath("$.userType").value("teacher"));
    }

    private java.util.List<String> skillsOfUser2() {
        return jdbcClient.sql("SELECT CAST(skill_id AS VARCHAR) || ':' || skill_type FROM user_skills WHERE user_id = :id ORDER BY 1")
            .param("id", java.util.UUID.fromString(LocalLoginConfig.DEMO_USER_2)).query(String.class).list();
    }

    @Test
    void narrowingLearnTeachRemovesTheSkillsThatNoLongerApply() throws Exception {
        // User 2 learns Guitar (1) and Python (3); give them teaching skills too.
        jdbcClient.sql("INSERT INTO user_skills(user_id, skill_id, skill_type) VALUES (:id, 2, 'teach'), (:id, 4, 'teach')")
            .param("id", java.util.UUID.fromString(LocalLoginConfig.DEMO_USER_2)).update();
        saveProfile(",\"userType\":\"both\"").andExpect(status().isOk());
        assertThat(skillsOfUser2()).containsExactly("1:learn", "2:teach", "3:learn", "4:teach");

        saveProfile(",\"userType\":\"teacher\"").andExpect(status().isOk());
        assertThat(skillsOfUser2()).containsExactly("2:teach", "4:teach");

        saveProfile(",\"userType\":\"student\"").andExpect(status().isOk());
        assertThat(skillsOfUser2()).isEmpty();
    }

    @Test
    void savingWithoutAChoiceOrWithAFailureKeepsSkills() throws Exception {
        saveProfile("").andExpect(status().isOk());
        assertThat(skillsOfUser2()).containsExactly("1:learn", "3:learn");
        // A rejected save (unsupported school) must not remove skills either.
        saveProfile(",\"userType\":\"teacher\",\"schoolName\":\"Elsewhere High\"").andExpect(status().isBadRequest());
        assertThat(skillsOfUser2()).containsExactly("1:learn", "3:learn");
    }

    @Test
    void rejectsAnUnknownLearnTeachChoice() throws Exception {
        saveProfile(",\"userType\":\"mentor\"").andExpect(status().isBadRequest());
    }

    @Test
    void schoolMustBeASupportedSchool() throws Exception {
        saveProfile(",\"schoolName\":\"Elsewhere High\"").andExpect(status().isBadRequest());
        saveProfile(",\"schoolName\":\"Demo University\"").andExpect(status().isOk())
            .andExpect(jsonPath("$.schoolName").value("Demo University"));
    }

    // ---- Same field rules as onboarding, enforced by the server with a readable message ----

    private org.springframework.test.web.servlet.ResultActions saveUser2(String json) throws Exception {
        return mockMvc.perform(put("/api/profiles/me")
            .with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String withUsername(String username) {
        return "{\"username\":\"" + username + "\",\"email\":\"lee@example.com\"}";
    }

    private void rejected(String extraJson, String message) throws Exception {
        saveProfile(extraJson).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString(message)));
    }

    @Test
    void usernameMustBe3To30LettersNumbersUnderscoresOrPeriods() throws Exception {
        for (String bad : new String[] {"ab", "a".repeat(31), "has space", "dash-name", "émile", "semi;colon"}) {
            saveUser2(withUsername(bad)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Username")));
        }
        for (String good : new String[] {"abc", "a".repeat(30), "lee_learner", "lee.2026", "Lee_L.99"}) {
            saveUser2(withUsername(good)).andExpect(status().isOk()).andExpect(jsonPath("$.username").value(good));
        }
    }

    @Test
    void anInvalidUsernameExplainsTheRuleAndReportsTheField() throws Exception {
        saveUser2(withUsername("no spaces!")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value("Username may only contain letters, numbers, '_' and '.'."))
            .andExpect(jsonPath("$.errors.username").exists());
    }

    @Test
    void namesAreLimitedTo100Characters() throws Exception {
        rejected(",\"firstName\":\"" + "x".repeat(101) + "\"", "First name must be 100 characters or fewer.");
        rejected(",\"lastName\":\"" + "x".repeat(101) + "\"", "Last name must be 100 characters or fewer.");
        saveProfile(",\"firstName\":\"" + "x".repeat(100) + "\",\"lastName\":\"" + "y".repeat(100) + "\"")
            .andExpect(status().isOk());
    }

    @Test
    void bioIsLimitedTo500Characters() throws Exception {
        rejected(",\"bio\":\"" + "b".repeat(501) + "\"", "Bio must be 500 characters or fewer.");
        saveProfile(",\"bio\":\"" + "b".repeat(500) + "\"").andExpect(status().isOk());
    }

    @Test
    void gradeYearIsLimitedTo50CharactersLikeOnboarding() throws Exception {
        rejected(",\"gradeYear\":\"" + "g".repeat(51) + "\"", "Grade / year must be 50 characters or fewer.");
        saveProfile(",\"gradeYear\":\"" + "g".repeat(50) + "\"").andExpect(status().isOk());
    }

    @Test
    void timeZoneMustBeARealTimeZone() throws Exception {
        rejected(",\"timeZone\":\"Mars/Olympus_Mons\"", "Time zone must be a valid time zone");
        rejected(",\"timeZone\":\"not a zone\"", "Time zone must be a valid time zone");
        saveProfile(",\"timeZone\":\"America/New_York\"").andExpect(status().isOk())
            .andExpect(jsonPath("$.timeZone").value("America/New_York"));
        // Blank clears it, as the page sends null for an empty box.
        saveProfile(",\"timeZone\":\"  \"").andExpect(status().isOk())
            .andExpect(jsonPath("$.timeZone").doesNotExist());
    }

    @Test
    void avatarUrlMustBeAnHttpOrHttpsLink() throws Exception {
        for (String bad : new String[] {"javascript:alert(1)", "ftp://example.com/a.png", "not a url",
            "/relative/path.png", "https://user:pass@example.com/a.png", "data:image/png;base64,AAAA"}) {
            rejected(",\"avatarUrl\":\"" + bad + "\"", "Avatar URL must be a valid http:// or https:// link.");
        }
        saveProfile(",\"avatarUrl\":\"https://example.com/me.png\"").andExpect(status().isOk())
            .andExpect(jsonPath("$.avatarUrl").value("https://example.com/me.png"));
        saveProfile(",\"avatarUrl\":\"http://example.com/me.png\"").andExpect(status().isOk());
        saveProfile(",\"avatarUrl\":\"\"").andExpect(status().isOk()).andExpect(jsonPath("$.avatarUrl").doesNotExist());
    }

    @Test
    void aRejectedSaveChangesNothing() throws Exception {
        rejected(",\"firstName\":\"Changed\",\"timeZone\":\"Nowhere/Zone\"", "Time zone");
        mockMvc.perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(jsonPath("$.username").value("demo_learner"))
            .andExpect(jsonPath("$.firstName").value("Lee"));
    }

    // ---- A deactivated account is read-only until it is reactivated ----

    @Test
    void aDeactivatedAccountCannotUpdateItsProfile() throws Exception {
        mockMvc.perform(put("/api/profiles/me/deactivate").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf()))
            .andExpect(status().isOk());
        saveProfile(",\"firstName\":\"Changed\"").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("deactivated")));
        mockMvc.perform(get("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.firstName").value("Lee"))
            .andExpect(jsonPath("$.accountStatus").value("deactivated"));
    }

    @Test
    void aReactivatedAccountCanUpdateItsProfileAgain() throws Exception {
        mockMvc.perform(put("/api/profiles/me/deactivate").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf()))
            .andExpect(status().isOk());
        mockMvc.perform(put("/api/profiles/me/activate").with(httpBasic(LocalLoginConfig.DEMO_USER_2, "local-demo")).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.accountStatus").value("active"));
        saveProfile(",\"firstName\":\"Changed\"").andExpect(status().isOk())
            .andExpect(jsonPath("$.firstName").value("Changed"));
    }

    @Test void fractionalMinimumSurvivesOmissionAndCanBeExplicitlyCleared() throws Exception {
        var update = put("/api/profiles/me").with(httpBasic(LocalLoginConfig.DEMO_USER_1, "local-demo"))
            .with(csrf()).contentType(MediaType.APPLICATION_JSON);
        String fields = "{\"username\":\"alex\",\"email\":\"alex@example.org\",\"bio\":\"Updated\"";
        mockMvc.perform(update.content(fields + ",\"minStudentRating\":4.5}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.minStudentRating").value(4.5));
        mockMvc.perform(update.content(fields + "}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.minStudentRating").value(4.5));
        mockMvc.perform(update.content(fields + ",\"minStudentRating\":5.1}")).andExpect(status().isBadRequest());
        mockMvc.perform(update.content(fields + ",\"minStudentRating\":null}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.minStudentRating").isEmpty());
    }
}
