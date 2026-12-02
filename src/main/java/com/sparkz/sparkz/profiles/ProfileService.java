// Sparkz Group
// This file contains the basic actions for a user's own profile.

package com.sparkz.sparkz.profiles;

import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;


@Service
public class ProfileService {

    private final ProfileRepository profileRepository;

    public ProfileService(ProfileRepository profileRepository) {
        this.profileRepository = profileRepository;
    }

    public Optional<Profile> getOwnProfile(UUID userId) {
        return profileRepository.findByUserId(userId);
    }

    /**
     * Updates the editable profile fields. This never changes onboarding_completed:
     * OnboardingService (the onboarding questionnaire) is the only place that sets it.
     */
    public Optional<Profile> updateOwnProfile(UUID userId, ProfileUpdateRequest request) {
        try {
            return profileRepository.update(userId, request);
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is already taken.");
        }
    }

    public Optional<Profile> activateOwnAccount(UUID userId) {
        return profileRepository.updateAccountStatus(userId, "active");
    }

    public Optional<Profile> deactivateOwnAccount(UUID userId) {
        return profileRepository.updateAccountStatus(userId, "deactivated");
    }
}
