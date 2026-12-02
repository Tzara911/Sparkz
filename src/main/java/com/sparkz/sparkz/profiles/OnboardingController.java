// Sparkz Group
// This file provides web addresses for the onboarding questionnaire.

package com.sparkz.sparkz.profiles;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
public class OnboardingController {

    private final OnboardingService onboarding;

    public OnboardingController(OnboardingService onboarding) {
        this.onboarding = onboarding;
    }

    /** Choices the questionnaire offers. Skills come from GET /api/skills. */
    @GetMapping("/api/profiles/me/onboarding/options")
    public Map<String, List<String>> options() {
        return Map.of("schools", onboarding.supportedSchools(),
                      "userTypes", List.of("student", "teacher", "both"));
    }

    /** Saves the whole questionnaire and marks onboarding as completed. One time only: 409 afterwards. */
    @PutMapping("/api/profiles/me/onboarding")
    public Profile complete(Principal principal, @Valid @RequestBody OnboardingRequest request) {
        return onboarding.complete(UUID.fromString(principal.getName()), request);
    }
}
