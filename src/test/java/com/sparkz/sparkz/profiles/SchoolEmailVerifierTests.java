//Task #39: valid, invalid, and unsupported school email domains


package com.sparkz.sparkz.profiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sparkz.sparkz.profiles.SchoolVerificationException.Reason;

class SchoolEmailVerifierTests {

    private final SchoolEmailVerifier verifier = new SchoolEmailVerifier(Map.of(
        "ilstu.edu", "Illinois State University",
        "iwu.edu", "Illinois Wesleyan University"));

    private Reason reasonFor(String email, boolean emailVerified) {
        return org.junit.jupiter.api.Assertions
            .assertThrows(SchoolVerificationException.class, () -> verifier.schoolFor(email, emailVerified))
            .getReason();
    }

    //valid

    @Test
    void assignsTheSchoolForASupportedDomain() {
        assertThat(verifier.schoolFor("student@ilstu.edu", true)).isEqualTo("Illinois State University");
        assertThat(verifier.schoolFor("student@iwu.edu", true)).isEqualTo("Illinois Wesleyan University");
    }

    @Test
    void ignoresCaseAndSurroundingWhitespace() {
        assertThat(verifier.schoolFor("  Student@ILSTU.EDU  ", true)).isEqualTo("Illinois State University");
    }

    @Test
    void acceptsARealSubdomain() {
        assertThat(verifier.schoolFor("student@cs.ilstu.edu", true)).isEqualTo("Illinois State University");
    }

    @Test
    void mostSpecificDomainWinsWhenSeveralMatch() {
        SchoolEmailVerifier nested = new SchoolEmailVerifier(Map.of(
            "example.edu", "Main Campus",
            "med.example.edu", "Medical School"));
        assertThat(nested.schoolFor("a@med.example.edu", true)).isEqualTo("Medical School");
        assertThat(nested.schoolFor("a@example.edu", true)).isEqualTo("Main Campus");
    }

    //unverified
    @Test
    void rejectsAnEmailTheSignInProviderHasNotVerified() {
        assertThat(reasonFor("student@ilstu.edu", false)).isEqualTo(Reason.EMAIL_NOT_VERIFIED);
    }

    //invalid
    @Test
    void rejectsNull() {
        assertThat(reasonFor(null, true)).isEqualTo(Reason.INVALID_EMAIL);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "ilstu.edu", "@ilstu.edu", "student@", "a@b@ilstu.edu",
        "stu dent@ilstu.edu", "student@ilstu..edu", "student@.ilstu.edu", "student@ilstu.edu.",
        "student@localhost"})
    void rejectsMalformedAddresses(String email) {
        assertThat(reasonFor(email, true)).isEqualTo(Reason.INVALID_EMAIL);
    }

    //unsupported

    @ParameterizedTest
    @ValueSource(strings = {"student@gmail.com", "student@school.org", "student@illinois.edu"})
    void rejectsUnsupportedDomains(String email) {
        assertThat(reasonFor(email, true)).isEqualTo(Reason.UNSUPPORTED_DOMAIN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"student@notilstu.edu", "student@ilstu.edu.evil.com", "student@ilstu.education",
        "student@evililstu.edu", "ilstu.edu@gmail.com"})
    void rejectsLookalikeDomains(String email) {
        assertThat(reasonFor(email, true)).isEqualTo(Reason.UNSUPPORTED_DOMAIN);
    }

    @Test
    void rejectsEverythingWhenNoDomainsAreConfigured() {
        SchoolEmailVerifier empty = new SchoolEmailVerifier(Map.of());
        assertThatThrownBy(() -> empty.schoolFor("student@ilstu.edu", true))
            .isInstanceOf(SchoolVerificationException.class);
    }
}