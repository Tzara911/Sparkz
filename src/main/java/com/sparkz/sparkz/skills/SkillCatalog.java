// Sparkz Group
// This file finds a skill by name (ignoring case) or adds it to the catalog if it is new.

package com.sparkz.sparkz.skills;

import java.util.Objects;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SkillCatalog {

    public static final int MAX_NAME_LENGTH = 50;
    // Letters (any language), digits, spaces and a few symbols seen in skill names: C++, C#, UI/UX, Rock & Roll, Node.js
    private static final Pattern ALLOWED = Pattern.compile("[\\p{L}\\p{N} +#&./'()-]+");

    private final JdbcClient db;

    public SkillCatalog(JdbcClient db) {
        this.db = db;
    }

    /**
     * Returns the id of the skill with this name, matched case-insensitively and ignoring extra spaces.
     * If none exists, adds it with a tidy display name (see {@link #displayName}) and returns the new id.
     */
    @Transactional
    public long findOrCreate(String rawName) {
        String name = displayName(rawName);
        Long existing = find(name);
        if (existing != null) return existing;
        try {
            GeneratedKeyHolder keys = new GeneratedKeyHolder();
            db.sql("insert into skills(skill_name) values (:name)").param("name", name).update(keys, "skill_id");
            return Objects.requireNonNull(keys.getKey()).longValue();
        } catch (DuplicateKeyException raced) {
            // Someone added the same skill at the same moment (needs the optional unique index).
            Long again = find(name);
            if (again == null) throw raced;
            return again;
        }
    }

    private Long find(String name) {
        return db.sql("""
                select skill_id from skills where lower(trim(skill_name)) = lower(:name)
                order by skill_id fetch first 1 rows only
                """)
            .param("name", name).query(Long.class).optional().orElse(null);
    }

    /**
     * Normalizes what a user typed into the name stored for a new skill: trims, collapses spaces,
     * and capitalizes the first letter of each word ("machine   learning" -> "Machine Learning").
     * The rest of each word is kept as typed, so acronyms like "SQL" or "UI/UX" stay intact.
     */
    public static String displayName(String raw) {
        String name = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) throw bad("Skill names cannot be empty");
        if (name.length() > MAX_NAME_LENGTH) throw bad("Skill names must be " + MAX_NAME_LENGTH + " characters or fewer");
        if (!ALLOWED.matcher(name).matches()) throw bad("Skill names may only use letters, numbers, spaces and + # & . / ' ( ) -");
        StringBuilder out = new StringBuilder(name.length());
        boolean startOfWord = true;
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            out.appendCodePoint(startOfWord ? Character.toTitleCase(cp) : cp);
            startOfWord = cp == ' ';
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    private static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
