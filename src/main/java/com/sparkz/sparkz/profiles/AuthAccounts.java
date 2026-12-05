// Sparkz Group
// This file removes a user's sign-in, so a deleted account can never be used again.

package com.sparkz.sparkz.profiles;

import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The sign-in side of an account, kept separately from the profile. */
public interface AuthAccounts {

    /** Removes the sign-in. Runs in the caller's transaction, so it commits or rolls back with the rest. */
    void delete(UUID userId);

    /**
     * Supabase keeps sign-ins in auth.users. Deleting the row also removes its sessions and refresh tokens,
     * so the user is signed out everywhere; an access token already issued stops working when it expires,
     * and until then every request finds no profile. The backend's database role (postgres) may delete here.
     */
    @Component
    @Profile("!local & !test")
    class Supabase implements AuthAccounts {
        private final JdbcClient db;
        Supabase(JdbcClient db) { this.db = db; }

        @Override
        public void delete(UUID userId) {
            db.sql("delete from auth.users where id = :id").param("id", userId).update();
        }
    }

    /** The local demo and tests sign in with fixed demo users, not Supabase, so there is nothing to remove. */
    @Component
    @Profile("local | test")
    class Local implements AuthAccounts {
        @Override
        public void delete(UUID userId) { }
    }
}
