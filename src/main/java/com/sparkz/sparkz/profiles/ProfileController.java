// Sparkz Group
// This file provides web addresses for working with a user's own profile.

package com.sparkz.sparkz.profiles;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

import org.springframework.security.core.Authentication;


@RestController
public class ProfileController {

    private final ProfileService profileService;
    private final VerifiedEmailResolver verifiedEmailResolver;

    public ProfileController(ProfileService profileService, VerifiedEmailResolver verifiedEmailResolver) {
        this.profileService = profileService;
        this.verifiedEmailResolver = verifiedEmailResolver;
    }

    @GetMapping("/api/profiles/me")
    public ResponseEntity<Profile> getOwnProfile(Principal principal) {
        UUID userId = UUID.fromString(principal.getName());
        Optional<Profile> profile = profileService.getOwnProfile(userId);
        if (profile.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(profile.get());
    }

    @PutMapping("/api/profiles/me")
    public ResponseEntity<Profile> updateOwnProfile(
        Principal principal, Authentication authentication, @Valid @RequestBody ProfileUpdateRequest request) {
        UUID userId = UUID.fromString(principal.getName());
        Optional<Profile> updatedProfile = profileService.updateOwnProfile(userId, request, verifiedEmailResolver.from(authentication));
        if (updatedProfile.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(updatedProfile.get());
    }

    @PutMapping("/api/profiles/me/activate")
    public ResponseEntity<Profile> activateOwnAccount(Principal principal) {
        UUID userId = UUID.fromString(principal.getName());
        Optional<Profile> profile = profileService.activateOwnAccount(userId);
        if (profile.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(profile.get());
    }

    @PutMapping("/api/profiles/me/deactivate")
    public ResponseEntity<Profile> deactivateOwnAccount(Principal principal) {
        UUID userId = UUID.fromString(principal.getName());
        Optional<Profile> profile = profileService.deactivateOwnAccount(userId);
        if (profile.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(profile.get());
    }
}
