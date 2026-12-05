package com.sparkz.sparkz.reviews;

import com.sparkz.sparkz.discovery.DiscoveryService;
import com.sparkz.sparkz.matching.MatchOperations;
import com.sparkz.sparkz.matching.MatchStatus;
import com.sparkz.sparkz.sessions.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RatingWorkflowTests {
    static final UUID A = new UUID(0, 1), B = new UUID(0, 2), REVIEWER = new UUID(0, 3);
    @Autowired JdbcClient db;
    @Autowired MatchOperations matches;
    @Autowired LearningSessionService sessions;
    @Autowired ReviewService reviews;
    @Autowired RatingSummaries ratings;
    @Autowired DiscoveryService discovery;

    @BeforeEach void setUp() {
        db.sql("update profiles set user_type='both'").update();
        db.sql("insert into profiles(user_id) values (?)").param(REVIEWER).update();
    }

    void minimum(UUID teacher, double value) {
        db.sql("update profiles set min_student_rating=? where user_id=?").params(value, teacher).update();
    }

    // Historical sessions with a third party keep the tested pair free to send a new request.
    void priorReview(UUID target, boolean asTeacher, int score) {
        db.sql("insert into match_requests(sender_id, receiver_id, skill_id, status) values (?,?,1,'accepted')")
            .params(REVIEWER, target).update();
        db.sql("""
            insert into learning_sessions(match_request_id, proposed_by, teacher_id, learner_id, scheduled_start,
                scheduled_end, mode, status)
            select max(request_id), ?, ?, ?, current_timestamp - interval '2' hour,
                current_timestamp - interval '1' hour, 'online', 'accepted' from match_requests
            """).params(REVIEWER, asTeacher ? target : REVIEWER, asTeacher ? REVIEWER : target).update();
        reviews.rate(REVIEWER, db.sql("select max(session_id) from learning_sessions").query(Long.class).single(),
            score, null);
    }

    void rejectsMinimum(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode().value()).isEqualTo(422);
            assertThat(e.getReason()).contains("minimum student rating");
        });
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void skillDeterminesTeacherOnSendAndAccept(boolean teacherSends) {
        UUID sender = teacherSends ? A : B, receiver = teacherSends ? B : A;
        minimum(A, 4.5);
        priorReview(B, true, 5);
        rejectsMinimum(() -> matches.sendRequest(sender, receiver, 1)); // Unrated as a student.
        priorReview(B, false, 4);
        rejectsMinimum(() -> matches.sendRequest(sender, receiver, 1));
        priorReview(B, false, 5);
        var pending = matches.sendRequest(sender, receiver, 1);
        minimum(A, 4.6);
        rejectsMinimum(() -> matches.acceptRequest(receiver, pending.id()));
        minimum(A, 4.5);
        assertThat(matches.acceptRequest(receiver, pending.id()).status()).isEqualTo(MatchStatus.Accepted);
    }

    @Test void ambiguousRequestUsesReceiverButSessionCanReverseRoles() {
        db.sql("insert into user_skills values (?,1,'learn'), (?,1,'teach')").params(A,B).update();
        minimum(A, 5);
        minimum(B, 4);
        rejectsMinimum(() -> matches.sendRequest(A,B,1));
        priorReview(A, false, 4);
        var request = matches.sendRequest(A,B,1);
        minimum(B, 5);
        rejectsMinimum(() -> matches.acceptRequest(B,request.id()));
        minimum(B, 4);
        matches.acceptRequest(B,request.id());

        var start = OffsetDateTime.now().plusDays(1);
        var session = sessions.propose(B, new LearningSessionController.Propose(request.id(), A, start,
            start.plusHours(1), SessionMode.IN_PERSON, "Library", null, null));
        sessions.change(A, session.id(), SessionStatus.ACCEPTED);
        db.sql("""
            update learning_sessions set scheduled_start=current_timestamp - interval '2' hour,
                scheduled_end=current_timestamp - interval '1' hour where session_id=?
            """).param(session.id()).update();
        assertThat(reviews.rate(B, session.id(), 5, null).reviewType()).isEqualTo("teacher");
        assertThat(reviews.rate(A, session.id(), 2, null).reviewType()).isEqualTo("student");
        var summaries = ratings.forUsers(List.of(A,B));
        assertThat(summaries.get(A).teacher()).isEqualTo(new RatingSummaries.Rating(5.0,1));
        assertThat(summaries.get(A).student()).isEqualTo(new RatingSummaries.Rating(4.0,1));
        assertThat(summaries.get(B).student()).isEqualTo(new RatingSummaries.Rating(2.0,1));
        assertThat(summaries.get(B).teacher()).isEqualTo(new RatingSummaries.Rating(null,0));
    }

    @Test void dualRoleBrowseIncludesUnratedUntilTeacherMinimumSelected() {
        assertThat(discovery.browse(B,null,null,null,false,0,10).profiles())
            .extracting(DiscoveryService.Person::userId).containsExactly(A);
        assertThat(discovery.profile(B,A).teacherRating()).isNull();
        assertThat(discovery.profile(B,A).teacherReviewCount()).isZero();
        priorReview(A,false,5);
        assertThat(discovery.browse(B,null,null,null,4.5,false,0,10,null).profiles()).isEmpty();
        priorReview(A,true,4);
        priorReview(A,true,5);
        var person = discovery.browse(B,null,null,null,4.5,false,0,10,null).profiles().get(0);
        assertThat(person.teacherRating()).isEqualTo(4.5);
        assertThat(person.teacherReviewCount()).isEqualTo(2);
        assertThat(person.studentRating()).isEqualTo(5);
        assertThat(person.studentReviewCount()).isOne();
        assertThat(discovery.browse(B,null,null,null,4.6,false,0,10,null).profiles()).isEmpty();
    }
}
