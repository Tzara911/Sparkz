package com.sparkz.sparkz.discovery;

import java.util.*;
import java.time.LocalTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DiscoveryService {
    private final JdbcClient db;
    private final Set<String> schools;
    public DiscoveryService(JdbcClient db, @Value("${sparkz.matching.supported-schools:}") List<String> schools) {
        this.db = db;
        this.schools = new HashSet<>(schools);
    }
    public record Skill(long skillId, String skillName, String skillType) {
        Skill oppositeRole() {
            return new Skill(skillId, skillName, "teach".equals(skillType) ? "learn" : "teach");
        }
    }
    public record Person(UUID userId, String username, String firstName, String schoolName,
        String bio, String avatarUrl, List<Skill> skills, List<Integer> availableDays,
        List<Skill> canLearn, List<Skill> canTeach, List<Integer> commonDays, boolean reciprocal,
        List<String> reasons, String matchStatus, Double teacherRating, Double studentRating) {}
    public record Page(List<Person> profiles, int total, int offset, int limit) {}
    private record CandidatePool(List<Person> people, List<Skill> viewerSkills) {}
    private record Profile(UUID id, String username, String firstName, String school, String bio, String avatar) {}
    private record Ratings(Double teacher, Double student) {}
    public enum SkillType { teach, learn }

    @Transactional(readOnly = true)
    public Page browse(UUID viewer, Long skillId, SkillType skillType, Integer day, boolean recommended, int offset, int limit) {
        return browse(viewer, skillId, skillType, day, null, null, recommended, offset, limit, null);
    }

    @Transactional(readOnly = true)
    public Page browse(UUID viewer, Long skillId, SkillType skillType, Integer day, boolean recommended,
                       int offset, int limit, AvailabilityWindow window) {
        return browse(viewer, skillId, skillType, day, null, null, recommended, offset, limit, window);
    }

    @Transactional(readOnly = true)
    public Page browse(UUID viewer, Long skillId, SkillType skillType, Integer day,
                       Double minTeacherRating, Double minStudentRating, boolean recommended,
                       int offset, int limit, AvailabilityWindow window) {
        CandidatePool pool = eligible(viewer);
        Comparator<Person> order = Comparator.comparing(Person::reciprocal).reversed();
        if (recommended) {
            var scores = CollaborativeRanking.scores(pool.people(), pool.viewerSkills());
            order = order.thenComparing(Comparator.comparingLong((Person p) -> scores.get(p.userId())).reversed());
        }
        var filtered = pool.people().stream()
            .filter(p -> skillId == null && skillType == null || p.skills().stream().anyMatch(s ->
                (skillId == null || skillId == s.skillId()) && (skillType == null || skillType.name().equals(s.skillType()))))
            .filter(p -> day == null || p.availableDays().contains(day))
            .filter(p -> minTeacherRating == null || p.skills().stream().anyMatch(s -> s.skillType().equals("teach"))
                && p.teacherRating() != null && p.teacherRating() >= minTeacherRating)
            .filter(p -> minStudentRating == null || p.skills().stream().anyMatch(s -> s.skillType().equals("learn"))
                && p.studentRating() != null && p.studentRating() >= minStudentRating)
            .filter(p -> !recommended || !p.canLearn().isEmpty() || !p.canTeach().isEmpty())
            .sorted(order
                .thenComparing(Comparator.comparingInt((Person p) -> p.canLearn().size() + p.canTeach().size()).reversed())
                .thenComparing(Comparator.comparingInt((Person p) -> p.commonDays().size()).reversed())
                .thenComparing(Person::userId)).toList();
        if (window != null && !filtered.isEmpty()) {
            Set<UUID> available = matchingSlots(filtered, window);
            filtered = filtered.stream().filter(p -> available.contains(p.userId())).toList();
        }
        return new Page(filtered.stream().skip(offset).limit(limit).toList(), filtered.size(), offset, limit);
    }

    private Set<UUID> matchingSlots(List<Person> candidates, AvailabilityWindow window) {
        List<UUID> ids = candidates.stream().map(Person::userId).toList();
        Map<String, List<AvailabilityWindow.LocalRange>> localRanges = new HashMap<>();
        Set<UUID> matches = new HashSet<>();
        db.sql("""
            select s.user_id, p.time_zone, s.day_of_week, s.start_time, s.end_time
            from profile_available_slots s join profiles p on p.user_id = s.user_id
            where s.user_id in (:ids)
            """).param("ids", ids).query(rs -> {
                UUID userId = rs.getObject("user_id", UUID.class);
                if (matches.contains(userId)) return;
                var ranges = localRanges.computeIfAbsent(rs.getString("time_zone"), window::inProfileZone);
                int weekday = rs.getInt("day_of_week");
                LocalTime start = rs.getObject("start_time", LocalTime.class);
                LocalTime end = rs.getObject("end_time", LocalTime.class);
                if (ranges.stream().anyMatch(range -> range.overlaps(weekday, start, end))) matches.add(userId);
            });
        return matches;
    }

    @Transactional(readOnly = true)
    public Person profile(UUID viewer, UUID target) {
        return eligible(viewer).people().stream().filter(p -> p.userId().equals(target)).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found"));
    }

    private CandidatePool eligible(UUID viewer) {
        // Browsing does not require finished onboarding (matching does), but it needs the
        // viewer's school to pick whom to show, and teacher-only accounts don't browse.
        var viewerRows = db.sql("select school_name, user_type from profiles where user_id = :user and account_status = 'active'")
            .param("user", viewer).query((rs, row) -> new String[]{rs.getString("school_name"), rs.getString("user_type")}).list();
        if (viewerRows.isEmpty())
            throw forbidden("Your account is not active", "inactive");
        if ("teacher".equals(viewerRows.get(0)[1]))
            throw forbidden("Teacher accounts receive match requests instead of browsing. Choose 'both' in onboarding to also learn.", "teacher_cannot_browse");
        if (viewerRows.get(0)[0] == null)
            throw forbidden("Complete the onboarding questionnaire to choose your school, then come back to browse.", "onboarding_required");
        if (!schools.contains(viewerRows.get(0)[0]))
            throw forbidden("Your school is not supported yet", "unsupported_school");
        String school = viewerRows.get(0)[0];
        var candidates = db.sql("""
            select p.user_id, p.username, p.first_name, p.school_name, p.bio, p.avatar_url from profiles p
            where p.user_id <> :user and p.school_name = :school
                and p.account_status = 'active' and p.onboarding_completed = true
                and not exists (select 1 from blocked_users b where
                    (b.blocker_id = :user and b.blocked_id = p.user_id)
                    or (b.blocker_id = p.user_id and b.blocked_id = :user))
            """).param("user", viewer).param("school", school).query((rs, row) -> new Profile(
                rs.getObject("user_id", UUID.class), rs.getString("username"), rs.getString("first_name"),
                rs.getString("school_name"), rs.getString("bio"), rs.getString("avatar_url"))).list();
        if (candidates.isEmpty()) return new CandidatePool(List.of(), List.of());
        List<UUID> ids = new ArrayList<>(candidates.stream().map(Profile::id).toList());
        ids.add(viewer);
        Map<UUID, List<Skill>> skills = new HashMap<>();
        db.sql("""
            select u.user_id, s.skill_id, s.skill_name, u.skill_type from user_skills u
            join skills s on s.skill_id = u.skill_id where u.user_id in (:ids) order by s.skill_id, u.skill_type
            """).param("ids", ids).query((rs, row) -> {
                skills.computeIfAbsent(rs.getObject("user_id", UUID.class), k -> new ArrayList<>())
                    .add(new Skill(rs.getLong("skill_id"), rs.getString("skill_name"), rs.getString("skill_type")));
                return 0;
            }).list();
        Map<UUID, List<Integer>> days = new HashMap<>();
        db.sql("select user_id, day_of_week from profile_available_days where user_id in (:ids) order by day_of_week")
            .param("ids", ids).query((rs, row) -> {
                days.computeIfAbsent(rs.getObject("user_id", UUID.class), k -> new ArrayList<>()).add(rs.getInt("day_of_week"));
                return 0;
            }).list();
        Map<UUID, String> statuses = new HashMap<>();
        db.sql("""
            select sender_id, receiver_id, status from match_requests where (sender_id = :user or receiver_id = :user)
                and status in ('pending', 'accepted') order by request_id
            """).param("user", viewer).query((rs, row) -> {
                UUID sender = rs.getObject("sender_id", UUID.class);
                UUID partner = sender.equals(viewer) ? rs.getObject("receiver_id", UUID.class) : sender;
                statuses.merge(partner, rs.getString("status"), (old, next) -> "accepted".equals(old) ? old : next);
                return 0;
            }).list();
        Map<UUID, Ratings> ratings = new HashMap<>();
        db.sql("""
            select target_uid, review_type, avg(score) as average_score
            from reviews where target_uid in (:ids) group by target_uid, review_type
            """).param("ids", candidates.stream().map(Profile::id).toList()).query((rs, row) -> {
                UUID id = rs.getObject("target_uid", UUID.class);
                Number average = (Number) rs.getObject("average_score");
                Ratings current = ratings.getOrDefault(id, new Ratings(null, null));
                ratings.put(id, "teacher".equals(rs.getString("review_type"))
                    ? new Ratings(average.doubleValue(), current.student())
                    : new Ratings(current.teacher(), average.doubleValue()));
                return 0;
            }).list();
        List<Skill> own = skills.getOrDefault(viewer, List.of());
        List<Person> people = candidates.stream().map(p -> {
            List<Skill> theirs = skills.getOrDefault(p.id(), List.of());
            List<Skill> learn = compatible(theirs, own, "teach", "learn");
            List<Skill> teach = compatible(theirs, own, "learn", "teach");
            List<Integer> available = days.getOrDefault(p.id(), List.of());
            List<Integer> common = available.stream().filter(days.getOrDefault(viewer, List.of())::contains).toList();
            boolean reciprocal = !learn.isEmpty() && !teach.isEmpty();
            List<String> reasons = new ArrayList<>();
            if (reciprocal) reasons.add("You can teach each other");
            for (Skill s : learn) reasons.add("You can learn " + s.skillName());
            for (Skill s : teach) reasons.add("You can teach " + s.skillName());
            if (!common.isEmpty()) reasons.add("Shared available days: " + common.stream().map(d -> java.time.DayOfWeek.of(d).getDisplayName(
                java.time.format.TextStyle.FULL, Locale.ENGLISH)).collect(java.util.stream.Collectors.joining(", ")));
            return new Person(p.id(), p.username(), p.firstName(), p.school(), p.bio(), p.avatar(), theirs,
                available, learn, teach, common, reciprocal, reasons, statuses.get(p.id()),
                ratings.getOrDefault(p.id(), new Ratings(null, null)).teacher(),
                ratings.getOrDefault(p.id(), new Ratings(null, null)).student());
        }).toList();
        return new CandidatePool(people, own);
    }

    /** 403 whose problem body carries a machine-readable "code" the page can react to. */
    private static ResponseStatusException forbidden(String detail, String code) {
        var error = new ResponseStatusException(HttpStatus.FORBIDDEN, detail);
        error.getBody().setProperty("code", code);
        return error;
    }

    private List<Skill> compatible(List<Skill> theirs, List<Skill> own, String theirType, String ownType) {
        return theirs.stream().filter(s -> s.skillType().equals(theirType) && own.stream().anyMatch(o ->
            o.skillId() == s.skillId() && o.skillType().equals(ownType))).toList();
    }
}
