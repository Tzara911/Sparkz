// Sparkz Group
// This file contains the basic actions for a user's own profile.

package com.sparkz.sparkz.profiles;

import java.util.Optional;
import java.util.UUID;

import com.sparkz.sparkz.profiles.SchoolVerificationException.Reason;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;


@Service
public class ProfileService {

    private final ProfileRepository profileRepository;
    private final SchoolEmailVerifier schoolEmailVerifier;

    public ProfileService(ProfileRepository profileRepository, SchoolEmailVerifier schoolEmailVerifier) {
        this.profileRepository = profileRepository;
        this.schoolEmailVerifier = schoolEmailVerifier;
    }

    public Optional<Profile> getOwnProfile(UUID userId) {
        return profileRepository.findByUserId(userId);
    }

        public Optional<Profile> updateOwnProfile(
        UUID userId, ProfileUpdateRequest request, Optional<VerifiedEmail> signInEmail) {
        assignVerifiedSchoolIfNeeded(userId, signInEmail);

        Optional<Profile> updatedProfile;
        try {
            updatedProfile = profileRepository.update(userId, request);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is already taken.");
        }
        if (updatedProfile.isEmpty()) {
            return updatedProfile;
        }

        Profile profile = updatedProfile.get();
        if (!profile.isOnboardingCompleted() && hasRequiredOnboardingFields(profile)) {
            return profileRepository.completeOnboarding(userId);
        }
        return updatedProfile;
    }

    /*
     Only runs while the profile has no school. After that the school is locked, so later profile edits never re-run or fail the check.
     */
    private void assignVerifiedSchoolIfNeeded(UUID userId, Optional<VerifiedEmail> signInEmail) {
        if (signInEmail.isEmpty()) {
            return;
        }
        Optional<Profile> existing = profileRepository.findByUserId(userId);
        if (existing.isEmpty() || isFilled(existing.get().getSchoolName())) {
            return;
        }
        VerifiedEmail email = signInEmail.get();
        try {
            String school = schoolEmailVerifier.schoolFor(email.address(), email.verified());
            profileRepository.assignSchoolIfUnset(userId, school);
        } catch (SchoolVerificationException e) {
            throw new ResponseStatusException(statusFor(e.getReason()), e.getMessage());
        }
    }

    private HttpStatus statusFor(Reason reason) {
        return switch (reason) {
            case EMAIL_NOT_VERIFIED -> HttpStatus.FORBIDDEN;
            case INVALID_EMAIL, UNSUPPORTED_DOMAIN -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
    }

    /**
     * Onboarding is considered complete once these fields are filled in.
     * This only ever turns onboarding_completed on - it is a one-time
     * event, not something later edits can turn back off.
     */
    private boolean hasRequiredOnboardingFields(Profile profile) {
        return isFilled(profile.getUsername())
            && isFilled(profile.getEmail())
            && isFilled(profile.getFirstName())
            && isFilled(profile.getLastName())
            && isFilled(profile.getSchoolName())
            && isFilled(profile.getGradeYear())
            && isFilled(profile.getAddress())
            && isFilled(profile.getPhone());
    }

    private boolean isFilled(String value) {
        return value != null && !value.isBlank();
    }

    public Optional<Profile> activateOwnAccount(UUID userId) {
        return profileRepository.updateAccountStatus(userId, "active");
    }

    public Optional<Profile> deactivateOwnAccount(UUID userId) {
        return profileRepository.updateAccountStatus(userId, "deactivated");
    }
}
