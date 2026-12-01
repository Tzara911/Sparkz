//Task 39
//reads the signed-in user's email & verified flag from their login token

package com.sparkz.sparkz.profiles;

import java.util.Map;
import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class VerifiedEmailResolver {

    //empty when request has no token
    public Optional<VerifiedEmail> from(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            return Optional.empty();
        }
        String email = jwt.getClaimAsString("email");
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new VerifiedEmail(email, isVerified(jwt)));
    }

    // adjust based on google login after decoding a real token  
    // Supabase tokens carry the flag in user_metadata.email_verified.
    private boolean isVerified(Jwt jwt) {
        if (Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))) {
            return true;
        }
        Object metadata = jwt.getClaim("user_metadata");
        return metadata instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("email_verified"));
    }
}