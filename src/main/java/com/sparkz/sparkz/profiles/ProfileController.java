// Sparkz Group
// This file provides web addresses for working with a user's own profile.

package com.sparkz.sparkz.profiles;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;


@RestController
public class ProfileController {

    private final ProfileService profileService;
    private final ObjectProvider<LocalAuthProfileProvisioner> localAuthProfileProvisioner;

    public ProfileController(ProfileService profileService,
                             ObjectProvider<LocalAuthProfileProvisioner> localAuthProfileProvisioner) {
        this.profileService = profileService;
        this.localAuthProfileProvisioner = localAuthProfileProvisioner;
    }

    @GetMapping("/api/profiles/me")
    public ResponseEntity<Profile> getOwnProfile(Principal principal) {
        UUID userId = UUID.fromString(principal.getName());
        Optional<Profile> profile = profileService.getOwnProfile(userId);
        if (profile.isEmpty() && principal instanceof JwtAuthenticationToken jwt) {
            String email = jwt.getToken().getClaimAsString("email");
            localAuthProfileProvisioner.ifAvailable(provisioner -> provisioner.ensureProfile(userId, email));
            profile = profileService.getOwnProfile(userId);
        }
        if (profile.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(profile.get());
    }

    @PutMapping("/api/profiles/me")
    public ResponseEntity<Profile> updateOwnProfile(
        Principal principal, @Valid @RequestBody ProfileUpdateRequest request) {
        UUID userId = UUID.fromString(principal.getName());
        Optional<Profile> updatedProfile = profileService.updateOwnProfile(userId, request);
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
