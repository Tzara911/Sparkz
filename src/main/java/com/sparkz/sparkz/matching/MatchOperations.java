package com.sparkz.sparkz.matching;

import com.sparkz.sparkz.notifications.NotificationService;
import com.sparkz.sparkz.reviews.RatingSummaries;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Implements the SRS MatchOperations responsibilities using verified user UUIDs.
 * Request/skill IDs disambiguate the diagram's user-based operations; returned
 * records are HTTP results, not replacements for the shared User/Profile model.
 */
@Service
public class MatchOperations {
    private final MatchStore store;
    private final NotificationService notifications;
    private final RatingSummaries ratings;
    private final Set<String> schools;

    public MatchOperations(MatchStore store, NotificationService notifications, RatingSummaries ratings,
                           @Value("${sparkz.matching.supported-schools:}") List<String> schools) {
        this.store = store;
        this.ratings = ratings;
        this.notifications = notifications;
        this.schools = new HashSet<>(schools);
    }

    @Transactional
    public MatchRequest sendRequest(UUID sender, UUID recipient, long skill) {
        if (sender.equals(recipient)) throw error(HttpStatus.BAD_REQUEST, "Cannot match with yourself");
        eligible(sender, sender, recipient, skill);
        if (store.hasActive(sender, recipient))
            throw error(HttpStatus.CONFLICT, "A pending request or accepted match already exists");
        Instant now = Instant.now();
        MatchRequest created = store.insert(sender, recipient, skill, now);
        notifications.matchRequestChanged(created); // Mailbox alert commits with the request.
        return created;
    }

    @Transactional(readOnly = true)
    public List<MatchRequest> list(UUID user, boolean incoming) { return store.list(user, incoming); }

    @Transactional
    public MatchRequest acceptRequest(UUID user, long requestId) {
        return change(user, requestId, MatchStatus.Accepted);
    }

    @Transactional
    public MatchRequest declineRequest(UUID user, long requestId) {
        return change(user, requestId, MatchStatus.Declined);
    }

    @Transactional
    public MatchRequest cancelRequest(UUID user, long requestId) {
        return change(user, requestId, MatchStatus.Canceled);
    }

    private MatchRequest change(UUID actor, long id, MatchStatus next) {
        MatchRequest request = store.find(id).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Request not found"));
        boolean participant = actor.equals(request.senderId()) || actor.equals(request.receiverId());
        if (!participant) throw error(HttpStatus.NOT_FOUND, "Request not found");
        if (next == MatchStatus.Pending) throw error(HttpStatus.BAD_REQUEST, "Cannot reset a request to pending");
        UUID authorized = next == MatchStatus.Canceled ? request.senderId() : request.receiverId();
        if (!actor.equals(authorized)) throw error(HttpStatus.FORBIDDEN, "You cannot perform this action");
        if (request.status() != MatchStatus.Pending) throw error(HttpStatus.CONFLICT, "Request is no longer pending");
        // Recheck eligibility on acceptance, since profiles/skills may have changed since sending.
        if (next == MatchStatus.Accepted) {
            if (request.senderId() == null || request.receiverId() == null)
                throw error(HttpStatus.UNPROCESSABLE_ENTITY, "Match participant is unavailable");
            eligible(actor, request.senderId(), request.receiverId(), request.skillId());
        } else {
            // Take profile locks before the request update and notification FK check, as acceptance does.
            store.lockProfiles(request.senderId(), request.receiverId());
        }
        Instant now = Instant.now();
        if (store.transition(id, next, now) != 1) throw error(HttpStatus.CONFLICT, "Request is no longer pending");
        MatchRequest changed = new MatchRequest(id, request.senderId(), request.receiverId(), request.skillId(), next, request.createdAt(), now);
        notifications.matchRequestChanged(changed);
        return changed;
    }

    /** actor is the user making this call; they get a specific message if they skipped onboarding. */
    private void eligible(UUID actor, UUID sender, UUID receiver, long skill) {
        List<MatchStore.Profile> profiles = store.lockProfiles(sender, receiver);
        if (profiles.size() != 2) throw error(HttpStatus.NOT_FOUND, "Profile not found");
        for (MatchStore.Profile profile : profiles) {
            if (profile.userId().equals(actor) && "active".equals(profile.accountStatus()) && !profile.onboarded())
                throw error(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Complete the onboarding questionnaire (Profile menu > Onboarding) before matching");
        }
        for (MatchStore.Profile profile : profiles) {
            if (!"active".equals(profile.accountStatus()) || !profile.onboarded())
                throw error(HttpStatus.UNPROCESSABLE_ENTITY, "Both accounts must be active and onboarded");
        }
        String school = profiles.get(0).school();
        if (school == null || !schools.contains(school) || !school.equals(profiles.get(1).school()))
            throw error(HttpStatus.UNPROCESSABLE_ENTITY, "Both users must attend the same supported school");
        if (store.blocked(sender, receiver)) throw error(HttpStatus.UNPROCESSABLE_ENTITY, "These users cannot match");
        UUID teacherId = store.requestTeacher(sender, receiver, skill).orElseThrow(() ->
            error(HttpStatus.UNPROCESSABLE_ENTITY, "No compatible teaching and learning skills"));
        var teacher = profiles.stream().filter(p -> p.userId().equals(teacherId)).findFirst().orElseThrow();
        if (teacher.minStudentRating() != null) {
            UUID learner = teacherId.equals(sender) ? receiver : sender;
            Double rating = ratings.forUsers(List.of(learner)).get(learner).student().average();
            if (rating == null || rating < teacher.minStudentRating())
                throw error(HttpStatus.UNPROCESSABLE_ENTITY, "The student does not meet this teacher's minimum student rating");
        }
    }

    private static ResponseStatusException error(HttpStatus status, String reason) {
        return new ResponseStatusException(status, reason);
    }
}
