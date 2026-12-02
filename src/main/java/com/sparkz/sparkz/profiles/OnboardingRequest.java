// Sparkz Group
// This file lists the answers a user gives in the onboarding questionnaire.

package com.sparkz.sparkz.profiles;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Everything the onboarding questionnaire collects, saved in one request.
 * Skill lists hold skill ids from the catalog (GET /api/skills); available days are 1 (Monday) to 7 (Sunday).
 */
public record OnboardingRequest(
    @NotBlank @Size(max = 100) String firstName,
    @NotBlank @Size(max = 100) String lastName,
    @NotBlank @Size(min = 3, max = 30)
    @Pattern(regexp = "[A-Za-z0-9_.]+", message = "may only contain letters, numbers, '_' and '.'")
    String username,
    @NotBlank String schoolName,
    @NotBlank @Size(max = 50) String gradeYear,
    @NotBlank @Pattern(regexp = "teacher|student|both", message = "must be teacher, student or both") String userType,
    @Size(max = 500) String bio,
    @Size(max = 64) String timeZone,
    @NotEmpty List<@NotNull Integer> availableDays,
    List<@NotNull Long> teachSkillIds,
    List<@NotNull Long> learnSkillIds,
    // Skills typed in by the user that weren't in the catalog; added (or matched case-insensitively) on save.
    @Size(max = 20) List<@NotBlank String> newTeachSkills,
    @Size(max = 20) List<@NotBlank String> newLearnSkills) {

    public List<Long> teachSkillIds() { return teachSkillIds == null ? List.of() : teachSkillIds; }
    public List<Long> learnSkillIds() { return learnSkillIds == null ? List.of() : learnSkillIds; }
    public List<String> newTeachSkills() { return newTeachSkills == null ? List.of() : newTeachSkills; }
    public List<String> newLearnSkills() { return newLearnSkills == null ? List.of() : newLearnSkills; }
}
