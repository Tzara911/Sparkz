// Sparkz Group
// This file provides web addresses for working with a user's own profile.

package com.sparkz.sparkz.profiles;

import java.security.Principal;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;


@RestController
public class ProfileController {

    private final ProfileService profileService;
    private final ObjectProvider<LocalAuthProfileProvisioner> localAuthProfileProvisioner;

    private final AccountDeletionService accountDeletion;

    public ProfileController(ProfileService profileService,
                             ObjectProvider<LocalAuthProfileProvisioner> localAuthProfileProvisioner,
                             AccountDeletionService accountDeletion) {
        this.profileService = profileService;
        this.localAuthProfileProvisioner = localAuthProfileProvisioner;
        this.accountDeletion = accountDeletion;
    }

    /**
     * Permanently deletes the signed-in user's account. The user must confirm by sending
     * ?confirmation=DELETE; anything else is a 400 and nothing changes. 204 when deleted, 404 if there
     * is no profile to delete.
     */
    @DeleteMapping("/api/profiles/me")
    public ResponseEntity<Void> deleteOwnAccount(Principal principal,
            @RequestParam(required = false) String confirmation) {
        UUID userId = UUID.fromString(principal.getName());
        return accountDeletion.deleteOwnAccount(userId, confirmation)
            ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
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
