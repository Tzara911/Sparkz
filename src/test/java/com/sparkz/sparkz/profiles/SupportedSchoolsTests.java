package com.sparkz.sparkz.profiles;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.assertThat;

/** The production default list (application.properties) splits into exact school names. */
@SpringBootTest(properties = "sparkz.matching.supported-schools=Illinois State University,Illinois Wesleyan University")
@ActiveProfiles("test")
class SupportedSchoolsTests {
    @Autowired OnboardingService onboarding;

    @Test void bothIllinoisSchoolsAreOffered() {
        assertThat(onboarding.supportedSchools())
            .containsExactly("Illinois State University", "Illinois Wesleyan University");
    }
}
