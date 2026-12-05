// Sparkz Group
// This file contains the basic actions for a user's own profile.

package com.sparkz.sparkz.profiles;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;


@Service
public class ProfileService {

    private static final Set<String> USER_TYPES = Set.of("student", "teacher", "both");
    private final ProfileRepository profileRepository;
    private final Set<String> schools;

    public ProfileService(ProfileRepository profileRepository,
                          @Value("${sparkz.matching.supported-schools:}") List<String> schools) {
        this.profileRepository = profileRepository;
        this.schools = Set.copyOf(schools);
    }

    public Optional<Profile> getOwnProfile(UUID userId) {
        return profileRepository.findByUserId(userId);
    }

    /**
     * Updates the editable profile fields. This never changes onboarding_completed:
     * OnboardingService (the onboarding questionnaire) is the only place that sets it.
     * Like the questionnaire, choosing learn-only or teach-only removes the skill list that
     * no longer applies, in the same transaction as the type change.
     */
    @Transactional
    public Optional<Profile> updateOwnProfile(UUID userId, ProfileUpdateRequest request) {
        Optional<Profile> existing = profileRepository.findByUserId(userId);
        if (existing.isEmpty()) return existing;
        // A deactivated account is read-only until it is reactivated (same rule as availability).
        if (!"active".equals(existing.get().getAccountStatus())) throw inactiveAccount();
        request.setTimeZone(validTimeZone(request.getTimeZone()));
        request.setAvatarUrl(validAvatarUrl(request.getAvatarUrl()));
        // Same rules as the onboarding questionnaire, since My Profile is where answers are changed later.
        String school = request.getSchoolName();
        if (school != null && !school.isBlank() && !schools.contains(school))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose one of the supported schools");
        if (school != null && school.isBlank()) request.setSchoolName(null);
        if (request.getUserType() != null && !USER_TYPES.contains(request.getUserType()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose learn, teach, or both");
        try {
            Optional<Profile> updated = profileRepository.update(userId, request);
            if (updated.isPresent() && request.getUserType() != null)
                profileRepository.removeSkillsNotUsedBy(userId, request.getUserType());
            return updated;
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

    /** The 403 returned when a deactivated account tries to change its profile or skills. */
    public static ResponseStatusException inactiveAccount() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN,
            "Your account is deactivated. Reactivate it to make changes.");
    }

    /** Blank means "not set". Otherwise it must be a zone Java knows, e.g. America/Chicago (as in onboarding). */
    private static String validTimeZone(String value) {
        if (value == null || value.isBlank()) return null;
        String zone = value.trim();
        try {
            ZoneId.of(zone);
        } catch (DateTimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Time zone must be a valid time zone, such as America/Chicago.");
        }
        return zone;
    }

    /** Blank means "no avatar". Otherwise only absolute http(s) links, so nothing like javascript: is stored. */
    private static String validAvatarUrl(String value) {
        if (value == null || value.isBlank()) return null;
        String url = value.trim();
        try {
            URI uri = new URI(url);
            boolean web = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            if (web && uri.getHost() != null && uri.getRawUserInfo() == null) return url;
        } catch (URISyntaxException e) {
            // Falls through to the error below.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Avatar URL must be a valid http:// or https:// link.");
    }
}
