//Task 39: Confirms the domain list in application-test.properties is actually read by Spring

package com.sparkz.sparkz.profiles;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class SchoolDomainConfigTests {

    @Autowired
    SchoolEmailVerifier verifier;

    @Test
    void configuredDemoDomainMapsToTheDemoSchool() {
        assertThat(verifier.schoolFor("anyone@demo.edu", true)).isEqualTo("Demo University");
        assertThat(verifier.schoolFor("anyone@ilstu.edu", true)).isEqualTo("Illinois State University");
        assertThat(verifier.schoolFor("anyone@iwu.edu", true)).isEqualTo("Illinois Wesleyan University");
    }
}