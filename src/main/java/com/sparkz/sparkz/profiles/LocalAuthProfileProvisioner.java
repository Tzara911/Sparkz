package com.sparkz.sparkz.profiles;

import java.sql.Types;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;

/** Creates a local H2 profile for a verified Supabase identity on first sign-in. */
@Service
@Profile("local")
public class LocalAuthProfileProvisioner {
    private final ProfileRepository profiles;
    private final JdbcClient db;

    public LocalAuthProfileProvisioner(ProfileRepository profiles, JdbcClient db) {
        this.profiles = profiles;
        this.db = db;
    }

    public void ensureProfile(UUID userId, String email) {
        if (profiles.findByUserId(userId).isPresent()) return;
        try {
            db.sql("insert into profiles(user_id, email) values (:userId, :email)")
                .param("userId", userId)
                .param("email", email, Types.VARCHAR)
                .update();
        } catch (DuplicateKeyException ignored) {
            // A concurrent first sign-in may have inserted the same profile already.
        }
    }
}
