//Task #39
//the school is assigned from the verified email and cannot be overridden


package com.sparkz.sparkz.profiles;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "spring.sql.init.data-locations=classpath:db/profile-skill-data.sql")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SchoolAssignmentTests {

    private static final String USER = LocalLoginConfig.DEMO_USER_2;

    @Autowired MockMvc mockMvc;
    @Autowired JdbcClient jdbc;

    private void clearSchool() {
        jdbc.sql("update profiles set school_name = null where user_id = :id")
            .param("id", UUID.fromString(USER)).update();
    }

    private static RequestPostProcessor signedInAs(String email, boolean verified) {
        return jwt().jwt(j -> j.subject(USER).claim("email", email).claim("email_verified", verified));
    }

    private static String body(String schoolField) {
        return """
            {
              "username": "lee_t39",
              "email": "lee@example.com",
              "firstName": "Lee",
              "lastName": "Learner",
              %s
              "gradeYear": "12",
              "address": "1 Main St",
              "phone": "555-1234",
              "dob": "2005-05-01",
              "timeZone": "America/Chicago"
            }
            """.formatted(schoolField);
    }

    private org.springframework.test.web.servlet.ResultActions update(RequestPostProcessor login, String schoolField)
        throws Exception {
        return mockMvc.perform(put("/api/profiles/me").with(login).with(csrf())
            .contentType(MediaType.APPLICATION_JSON).content(body(schoolField)));
    }

    @Test
    void assignsTheSchoolFromAVerifiedSchoolEmail() throws Exception {
        clearSchool();
        update(signedInAs("lee@iwu.edu", true), "")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.schoolName").value("Illinois Wesleyan University"));
    }

    @Test
    void rejectsAnUnsupportedEmailDomain() throws Exception {
        clearSchool();
        update(signedInAs("lee@gmail.com", true), "").andExpect(status().isUnprocessableEntity());
    }

    @Test
    void rejectsAnEmailTheProviderHasNotVerified() throws Exception {
        clearSchool();
        update(signedInAs("lee@iwu.edu", false), "").andExpect(status().isForbidden());
    }

    @Test
    void ignoresASchoolNameTypedIntoTheRequest() throws Exception {
        clearSchool();
        update(signedInAs("lee@iwu.edu", true), "\"schoolName\": \"Hacked University\",")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.schoolName").value("Illinois Wesleyan University"));
    }

    @Test
    void anAssignedSchoolCannotBeChanged() throws Exception {
        // The demo user already has "Sparkz High"; a verified email from another school must not replace it.
        update(signedInAs("lee@ilstu.edu", true), "\"schoolName\": \"Illinois State University\",")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.schoolName").value("Sparkz High"));
    }
}