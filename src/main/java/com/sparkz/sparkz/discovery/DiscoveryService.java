package com.sparkz.sparkz.discovery;

import com.sparkz.sparkz.matching.*;
import com.sparkz.sparkz.reviews.RatingSummaries;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.util.*;

@Service
public class DiscoveryService {
    private final JdbcClient db;
    private final Set<String> schools;
    private final RatingSummaries ratings;
    private final HybridRanking engine;
    private final MatchStore requests;

    public DiscoveryService(
            JdbcClient db,
            RatingSummaries ratings,
            HybridRanking engine,
            MatchStore requests,
            @Value("${sparkz.matching.supported-schools:}") List<String> schools) {
        this.db = db;
        this.engine = engine;
        this.requests = requests;
        this.ratings = ratings;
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
        List<String> reasons, String matchStatus, Double teacherRating, Double studentRating,
        long teacherReviewCount, long studentReviewCount) {}
    public record Page(List<Person> profiles, int total, int offset, int limit, Map<UUID,String> explanations, LocalDate rankingDate) {}
    private record CandidatePool(List<Person> people, List<Skill> viewerSkills, Set<UUID> belowMinimum) {}
    private record Profile(UUID id, String username, String firstName, String school, String bio, String avatar, Double minimum) {}
    public enum SkillType { teach, learn }

    @Transactional(readOnly = true)
    public Page browse(UUID viewer, Long skillId, SkillType skillType, Integer day, boolean recommended, int offset, int limit) {
        return browse(viewer, skillId, skillType, day, null, recommended, offset, limit, null);
    }

    @Transactional(readOnly = true)
    public Page browse(
            UUID viewer,
            Long skillId,
            SkillType skillType,
            Integer day,
            boolean recommended,
            int offset,
            int limit,
            AvailabilityWindow window) {
        return browse(viewer, skillId, skillType, day, null, recommended, offset, limit, window);
    }

    @Transactional(readOnly = true)
    public Page browse(
            UUID viewer,
            Long skillId,
            SkillType skillType,
            Integer day,
            Double minTeacherRating,
            boolean recommended,
            int offset,
            int limit,
            AvailabilityWindow window) {
        return browse(
                viewer,
                skillId,
                skillType,
                day,
                minTeacherRating,
                recommended,
                offset,
                limit,
                window,
                LocalDate.now(ZoneOffset.UTC));
    }

    @Transactional(readOnly = true)
    public Page browse(
            UUID viewer,
            Long skillId,
            SkillType skillType,
            Integer day,
            Double minTeacherRating,
            boolean recommended,
            int offset,
            int limit,
            AvailabilityWindow window,
            LocalDate date) {
        CandidatePool pool = eligible(viewer, null, false);
        Comparator<Person> order =
                Comparator.comparing(Person::reciprocal)
                        .reversed()
                        .thenComparing(
                                Comparator.comparingInt(
                                                (Person p) ->
                                                        p.canLearn().size() + p.canTeach().size())
                                        .reversed())
                        .thenComparing(
                                Comparator.comparingInt((Person p) -> p.commonDays().size())
                                        .reversed())
                        .thenComparing(Person::userId);
        var filtered =
                pool.people().stream()
                        .filter(
                                p ->
                                        p.skills().stream()
                                                .anyMatch(s -> s.skillType().equals("teach")))
                        .filter(
                                p ->
                                        skillId == null && skillType == null
                                                || p.skills().stream()
                                                        .anyMatch(
                                                                s ->
                                                                        (skillId == null
                                                                                        || skillId
                                                                                                == s
                                                                                                        .skillId())
                                                                                && (skillType
                                                                                                == null
                                                                                        || skillType
                                                                                                .name()
                                                                                                .equals(
                                                                                                        s
                                                                                                                .skillType()))))
                        .filter(p -> day == null || p.availableDays().contains(day))
                        .filter(
                                p ->
                                        minTeacherRating == null
                                                || p.teacherRating() != null
                                                        && p.teacherRating() >= minTeacherRating)
                        .filter(p -> !recommended || !pool.belowMinimum().contains(p.userId()))
                        .filter(
                                p ->
                                        !recommended
                                                || (skillId == null
                                                        ? !p.canLearn().isEmpty()
                                                        : p.skills().stream()
                                                                .anyMatch(
                                                                        k ->
                                                                                k.skillId()
                                                                                                == skillId
                                                                                        && k.skillType()
                                                                                                .equals(
                                                                                                        "teach"))))
                        .toList();
        if (window != null && !filtered.isEmpty()) {
            Set<UUID> available = matchingSlots(filtered, window);
            filtered = filtered.stream().filter(p -> available.contains(p.userId())).toList();
        }
        Map<UUID, String> reasons = new HashMap<>();
        if (recommended) {
            var votes = votes(pool, "learn", "teach");
            var goals = skills(pool.viewerSkills(), "learn");
            boolean addFirst = skillId != null && goals.add(skillId);
            var minutes =
                    WeeklyOverlap.minutes(
                            db, viewer, filtered.stream().map(Person::userId).toList(), date);
            Map<UUID, Double> totals = new HashMap<>();
            for (var person : filtered) {
                long matched =
                        person.skills().stream()
                                .filter(
                                        k ->
                                                k.skillType().equals("teach")
                                                        && goals.contains(k.skillId()))
                                .count();
                UUID id = person.userId();
                var score =
                        engine.score(
                                engine.student,
                                matched,
                                goals.size(),
                                person.teacherRating(),
                                person.teacherReviewCount(),
                                minutes.get(id),
                                votes.get(id));
                totals.put(id, score.total());
                reasons.put(
                        id,
                        "Teaches "
                                + matched
                                + " of "
                                + goals.size()
                                + " learning goals. "
                                + availability(score, date)
                                + (score.collaborative() > 0
                                        ? " Similar peers support this teacher."
                                        : "")
                                + (person.teacherRating() != null
                                        ? String.format(
                                                Locale.ROOT,
                                                " Teacher rating %.2f (%d reviews).",
                                                person.teacherRating(),
                                                person.teacherReviewCount())
                                        : "")
                                + (addFirst
                                        ? " Add the selected skill to your learning profile before"
                                              + " requesting it."
                                        : ""));
            }
            order =
                    Comparator.<Person>comparingDouble(p -> totals.get(p.userId()))
                            .reversed()
                            .thenComparing(Person::userId);
        }
        var page = filtered.stream().sorted(order).skip(offset).limit(limit).toList();
        reasons.keySet()
                .retainAll(
                        page.stream()
                                .map(Person::userId)
                                .collect(java.util.stream.Collectors.toSet()));
        return new Page(page, filtered.size(), offset, limit, reasons, date);
    }

    private static Set<Long> skills(List<Skill> list, String role) {
        Set<Long> ids = new HashSet<>();
        for (var skill : list) if (skill.skillType().equals(role)) ids.add(skill.skillId());
        return ids;
    }

    private static Map<UUID, Double> votes(
            CandidatePool pool, String peerRole, String candidateRole) {
        Map<UUID, Set<Long>> peers = new HashMap<>(), partners = new HashMap<>();
        for (var p : pool.people()) {
            peers.put(p.userId(), skills(p.skills(), peerRole));
            partners.put(p.userId(), skills(p.skills(), candidateRole));
        }
        return CollaborativeRanking.scores(skills(pool.viewerSkills(), peerRole), peers, partners);
    }

    private static String availability(HybridRanking.Score score, LocalDate date) {
        return score.minutes() == null
                ? "Availability unknown."
                : String.format(
                        Locale.ROOT,
                        "%.1f overlapping minutes, %s through %s UTC.",
                        score.minutes(),
                        date,
                        date.plusDays(6));
    }

    private record TeacherPreference(Double minimum) {}

    public enum RequestSort {
        best,
        rating,
        availability,
        recent
    }

    public record Partner(
            String username,
            String firstName,
            String schoolName,
            Double studentRating,
            long studentReviewCount, List<Skill> canLearn, List<Skill> canTeach) {}

    public record RankedRequest(
            MatchRequest request, Partner partner, String explanation, HybridRanking.Score score) {}

    @Transactional(readOnly = true)
    public List<RankedRequest> incoming(
            UUID viewer, RequestSort sort, LocalDate date, int offset, int limit) {
        var rows = requests.list(viewer, true);
        var settings =
                db.sql(
                                "select min_student_rating from profiles where user_id=:viewer and"
                                    + " account_status='active' and onboarding_completed=true and"
                                    + " school_name in (:schools)")
                        .param("viewer", viewer)
                        .param("schools", schools.isEmpty() ? Set.of("") : schools)
                        .query((rs, n) -> new TeacherPreference(rs.getObject(1, Double.class)))
                        .optional();
        var pool =
                settings.isPresent()
                        ? eligible(viewer, null, true)
                        : new CandidatePool(List.of(), List.of(), Set.of());
        var teachers = skills(pool.viewerSkills(), "teach");
        var learners = skills(pool.viewerSkills(), "learn");
        var people = new HashMap<UUID, Person>();
        pool.people().forEach(p -> people.put(p.userId(), p));
        var votes = votes(pool, "teach", "learn");
        var minutes =
                WeeklyOverlap.minutes(
                        db,
                        viewer,
                        rows.stream()
                                .map(MatchRequest::senderId)
                                .filter(people::containsKey)
                                .distinct()
                                .toList(),
                        date);
        var result = new ArrayList<RankedRequest>();
        Double minimum = settings.map(TeacherPreference::minimum).orElse(null);
        for (var row : rows) {
            var p = people.get(row.senderId());
            HybridRanking.Score score = null;
            String reason = "";
            if (row.status() == MatchStatus.Pending) {
                reason = "Currently ineligible";
                if (p != null) {
                    var goals = skills(p.skills(), "learn");
                    if (teachers.contains(row.skillId()) && goals.remove(row.skillId())) {
                        if (minimum == null
                                || p.studentRating() != null && p.studentRating() >= minimum) {
                            long extra = goals.stream().filter(teachers::contains).count();
                            score =
                                    engine.score(
                                            engine.teacher,
                                            extra,
                                            goals.size(),
                                            p.studentRating(),
                                            p.studentReviewCount(),
                                            minutes.get(p.userId()),
                                            votes.get(p.userId()));
                            reason =
                                    extra
                                            + " additional compatible skills. "
                                            + availability(score, date)
                                            + (p.studentRating() == null
                                                    ? " Unrated as a student."
                                                    : String.format(
                                                            Locale.ROOT,
                                                            " Student rating %.2f (%d reviews).",
                                                            p.studentRating(),
                                                            p.studentReviewCount()));
                        }
                    } else if (learners.contains(row.skillId())
                            && skills(p.skills(), "teach").contains(row.skillId()))
                        reason = "Incoming as learner";
                }
            }
            result.add(
                    new RankedRequest(
                            row,
                            p == null
                                    ? null
                                    : new Partner(
                                            p.username(),
                                            p.firstName(),
                                            p.schoolName(),
                                            p.studentRating(),
                                            p.studentReviewCount(),p.canLearn(),p.canTeach()),
                            reason,
                            score));
        }
        if (sort != RequestSort.recent) {
            Comparator<Double> descending = Comparator.nullsLast(Comparator.reverseOrder());
            result.sort(
                    Comparator.comparing((RankedRequest r) -> r.score() == null)
                            .thenComparing(
                                    r ->
                                            r.score() == null
                                                    ? null
                                                    : switch (sort) {
                                                        case best, recent -> r.score().total();
                                                        case availability -> r.score().minutes();
                                                        case rating -> r.partner().studentRating();
                                                    },
                                    descending)
                            .thenComparing(
                                    Comparator.comparingLong(
                                                    (RankedRequest r) ->
                                                            sort == RequestSort.rating
                                                                            && r.score() != null
                                                                    ? r.partner()
                                                                            .studentReviewCount()
                                                                    : 0)
                                            .reversed()));
        }
        return result.stream().skip(offset).limit(limit).toList();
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
        return eligible(viewer,target,false).people().stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found"));
    }

    private CandidatePool eligible(UUID viewer, UUID target, boolean incoming) {
        // Browsing does not require finished onboarding (matching does), but it needs the
        // viewer's school to pick whom to show, and teacher-only accounts don't browse.
        var viewerRows = db.sql("select school_name, user_type from profiles where user_id = :user and account_status = 'active'")
            .param("user", viewer).query((rs, row) -> new String[]{rs.getString("school_name"), rs.getString("user_type")}).list();
        if (viewerRows.isEmpty())
            throw forbidden("Your account is not active", "inactive");
        if (!incoming && "teacher".equals(viewerRows.get(0)[1]))
            throw forbidden("Teacher accounts receive match requests instead of browsing. Choose 'both' in onboarding to also learn.", "teacher_cannot_browse");
        if (viewerRows.get(0)[0] == null)
            throw forbidden("Complete the onboarding questionnaire to choose your school, then come back to browse.", "onboarding_required");
        if (!schools.contains(viewerRows.get(0)[0]))
            throw forbidden("Your school is not supported yet", "unsupported_school");
        String school = viewerRows.get(0)[0];
        String candidateSql = """
            select p.user_id, p.username, p.first_name, p.school_name, p.bio, p.avatar_url, p.min_student_rating from profiles p
            where p.user_id <> :user and p.school_name = :school
                and p.account_status = 'active' and p.onboarding_completed = true
                and not exists (select 1 from blocked_users b where
                    (b.blocker_id = :user and b.blocked_id = p.user_id)
                    or (b.blocker_id = p.user_id and b.blocked_id = :user))
            """ + (target == null ? "" : " and p.user_id = :target");
        var query = db.sql(candidateSql).param("user", viewer).param("school", school);
        if (target != null) query = query.param("target", target);
        var candidates = query.query((rs, row) -> new Profile(
                rs.getObject("user_id", UUID.class), rs.getString("username"), rs.getString("first_name"),
                rs.getString("school_name"), rs.getString("bio"), rs.getString("avatar_url"), rs.getObject("min_student_rating", Double.class))).list();
        if (candidates.isEmpty()) return new CandidatePool(List.of(), List.of(), Set.of());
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
        var summaries = ratings.forUsers(ids);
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
            var summary = summaries.get(p.id());
            return new Person(p.id(), p.username(), p.firstName(), p.school(), p.bio(), p.avatar(), theirs,
                available, learn, teach, common, reciprocal, reasons, statuses.get(p.id()),
                summary.teacher().average(), summary.student().average(), summary.teacher().count(), summary.student().count());
        }).toList();
        Double rawStudent = summaries.get(viewer).student().average();
        Set<UUID> belowMinimum = new HashSet<>();
        for (var candidate : candidates) {
            if (candidate.minimum() != null && (rawStudent == null || rawStudent < candidate.minimum()))
                belowMinimum.add(candidate.id());
        }
        return new CandidatePool(people, own, belowMinimum);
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
