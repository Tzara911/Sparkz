// Sparkz Group
// This file saves the onboarding questionnaire: profile details, user type, skills and available days.

package com.sparkz.sparkz.profiles;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.sparkz.sparkz.availability.AvailabilityService;
import com.sparkz.sparkz.skills.SkillCatalog;

@Service
public class OnboardingService {

    private final JdbcClient db;
    private final ProfileRepository profiles;
    private final AvailabilityService availability;
    private final SkillCatalog skillCatalog;
    private final List<String> schools;

    public OnboardingService(JdbcClient db, ProfileRepository profiles, AvailabilityService availability,
                             SkillCatalog skillCatalog,
                             @Value("${sparkz.matching.supported-schools:}") List<String> schools) {
        this.db = db;
        this.profiles = profiles;
        this.availability = availability;
        this.skillCatalog = skillCatalog;
        this.schools = List.copyOf(schools);
    }

    /** Schools a user may choose; matching and browsing only work within these. */
    public List<String> supportedSchools() {
        return schools;
    }

    @Transactional
    public Profile complete(UUID user, OnboardingRequest request) {
        String type = request.userType();
        boolean teaches = !"student".equals(type);
        boolean learns = !"teacher".equals(type);
        // Only keep the skill lists that match the chosen type.
        Set<Long> teach = teaches ? new LinkedHashSet<>(request.teachSkillIds()) : Set.of();
        Set<Long> learn = learns ? new LinkedHashSet<>(request.learnSkillIds()) : Set.of();

        if (!schools.contains(request.schoolName()))
            throw bad("Choose one of the supported schools");
        Set<Long> all = new LinkedHashSet<>(teach);
        all.addAll(learn);
        if (!all.isEmpty()) {
            long known = db.sql("select count(*) from skills where skill_id in (:ids)").param("ids", all)
                .query(Long.class).single();
            if (known != all.size()) throw bad("One or more chosen skills do not exist");
        }
        if (request.availableDays().stream().anyMatch(d -> d < 1 || d > 7))
            throw bad("Available days must be between 1 (Monday) and 7 (Sunday)");
        String zone = blankToNull(request.timeZone());
        if (zone != null) {
            try { ZoneId.of(zone); } catch (DateTimeException e) { throw bad("Unknown time zone"); }
        }

        // Check every typed name before writing anything.
        request.newTeachSkills().forEach(SkillCatalog::displayName);
        request.newLearnSkills().forEach(SkillCatalog::displayName);
        // Typed-in skills: reuse a catalog skill with the same name (any case), otherwise add it.
        // This runs inside the transaction, so a failed save doesn't leave new skills behind.
        if (teaches) for (String name : request.newTeachSkills()) teach.add(skillCatalog.findOrCreate(name));
        if (learns) for (String name : request.newLearnSkills()) learn.add(skillCatalog.findOrCreate(name));
        if (teaches && teach.isEmpty()) throw bad("Choose at least one skill you can teach");
        if (learns && learn.isEmpty()) throw bad("Choose at least one skill you want to learn");

        // Lock the row (created by the Supabase sign-up trigger) so concurrent saves serialize.
        var row = db.sql("select account_status, onboarding_completed from profiles where user_id = :user for update")
            .param("user", user).query((rs, n) -> new Object[]{rs.getString(1), rs.getBoolean(2)}).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found"));
        if (!"active".equals(row[0])) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is inactive");
        // Onboarding is a one-time questionnaire; afterwards every answer is edited on My Profile.
        if ((Boolean) row[1])
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Onboarding is already complete. Update your answers on My Profile.");

        try {
            db.sql("""
                update profiles
                set first_name = :firstName, last_name = :lastName, username = :username,
                    school_name = :school, grade_year = :grade, bio = :bio, time_zone = :zone,
                    user_type = :type, onboarding_completed = true, updated_at = current_timestamp
                where user_id = :user
                """)
                .param("firstName", request.firstName().trim())
                .param("lastName", request.lastName().trim())
                .param("username", request.username().trim())
                .param("school", request.schoolName())
                .param("grade", request.gradeYear().trim())
                .param("bio", blankToNull(request.bio()))
                .param("zone", zone)
                .param("type", type)
                .param("user", user)
                .update();
        } catch (DuplicateKeyException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is already taken");
        }

        // The questionnaire is the source of truth for the skill lists: replace them.
        db.sql("delete from user_skills where user_id = :user").param("user", user).update();
        for (Long id : teach) insertSkill(user, id, "teach");
        for (Long id : learn) insertSkill(user, id, "learn");

        availability.replaceDays(user, request.availableDays());

        return profiles.findByUserId(user).orElseThrow();
    }

    private void insertSkill(UUID user, long skill, String type) {
        db.sql("insert into user_skills(user_id, skill_id, skill_type) values (:user, :skill, :type)")
            .param("user", user).param("skill", skill).param("type", type).update();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static ResponseStatusException bad(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
